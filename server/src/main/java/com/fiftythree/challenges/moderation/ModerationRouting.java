package com.fiftythree.challenges.moderation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.host.HostAccessService;
import com.fiftythree.challenges.signoff.HostSignoffEntity;
import com.fiftythree.challenges.signoff.HostSignoffRepository;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.upstream.ChallengeApiClient.UpstreamResponse;
import com.fiftythree.challenges.user.UserEntity;
import com.fiftythree.challenges.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Who reviews a participant's entry.
 *
 * <ul>
 *   <li>On an <b>admin-managed</b> challenge, any admin of this app.
 *   <li>On a <b>host-managed</b> challenge, that challenge's host only. Its
 *       entries do not appear in the admin queue.
 * </ul>
 *
 * <p>Entries and decisions live on the main 53 site, which only trusts its own
 * admins. So the queue is read, and decisions are made, through an account of
 * this app that the main site also treats as an admin (a "delegate"). Every
 * permission check is made here first; the delegate only carries out a
 * decision this app has already allowed.
 */
@Service
public class ModerationRouting {

  private static final Logger log = LoggerFactory.getLogger(ModerationRouting.class);

  public static final String ADMIN_MANAGED = "admin_managed";
  public static final String HOST_MANAGED = "host_managed";

  private static final Set<String> ADMIN_ROLES = Set.of("admin", "creator");
  /** How many of this app's admins to try when looking for one the main site trusts. */
  private static final int DELEGATE_CANDIDATES = 5;
  private static final Duration TYPE_TTL = Duration.ofMinutes(10);
  private static final Duration QUEUE_TTL = Duration.ofMinutes(2);

  private final ChallengeApiClient upstream;
  private final UserRepository users;
  private final HostAccessService hostAccess;
  private final HostSignoffRepository signoffs;
  private final Clock clock = Clock.systemUTC();

  private record Cached<T>(T value, Instant at) {}

  private final Map<String, Cached<String>> types = new ConcurrentHashMap<>();
  private volatile Cached<Delegate> queueCache;

  public ModerationRouting(ChallengeApiClient upstream, UserRepository users,
      HostAccessService hostAccess, HostSignoffRepository signoffs) {
    this.upstream = upstream;
    this.users = users;
    this.hostAccess = hostAccess;
    this.signoffs = signoffs;
  }

  /** An account the main site treats as admin, with the full pending queue it sees. */
  public record Delegate(String email, JsonNode queue) {
    public JsonNode entries() {
      return queue.path("entries");
    }
  }

  /** The full queue, read through a trusted account. Null when no such account exists. */
  public Delegate delegate(boolean fresh) {
    Cached<Delegate> c = queueCache;
    if (!fresh && c != null && c.at().plus(QUEUE_TTL).isAfter(clock.instant())) {
      return c.value();
    }
    for (UserEntity admin : adminUsers().stream().limit(DELEGATE_CANDIDATES).toList()) {
      try {
        UpstreamResponse res = ask(Map.of("action", "queue", "acting_email", admin.getEmail()));
        if (res.body().path("is_admin").asBoolean(false)) {
          Delegate d = new Delegate(admin.getEmail(), res.body());
          queueCache = new Cached<>(d, clock.instant());
          return d;
        }
      } catch (Exception e) {
        log.debug("Delegate candidate {} rejected by the main site: {}", admin.getEmail(), e.toString());
      }
    }
    log.warn("No admin of this app is an admin on the main site; the moderation queue cannot be read");
    return null;
  }

  /** Forget the cached queue, after a decision changes it. */
  public void invalidate() {
    queueCache = null;
  }

  /** Whether a challenge is admin- or host-managed. Unknown is treated as admin-managed. */
  public String contentType(String challengeId) {
    if (challengeId == null || challengeId.isBlank()) {
      return ADMIN_MANAGED;
    }
    Cached<String> c = types.get(challengeId);
    if (c != null && c.at().plus(TYPE_TTL).isAfter(clock.instant())) {
      return c.value();
    }
    String type = ADMIN_MANAGED;
    try {
      Map<String, Object> params = new HashMap<>();
      params.put("id", challengeId);
      String actor = adminUsers().stream().findFirst().map(UserEntity::getEmail).orElse("");
      params.put("actingEmail", actor);
      params.put("acting_email", actor);
      JsonNode body = upstream.postTo(upstream.sibling("adminChallengeApi"),
          Map.of("action", "challenges.get", "params", params)).body();
      JsonNode data = body.path("data");
      String found = firstText(data.path("challenge").path("content_type"), data.path("content_type"));
      if (HOST_MANAGED.equals(found)) {
        type = HOST_MANAGED;
      }
    } catch (Exception e) {
      log.warn("Could not read content type of challenge {}: {}", challengeId, e.toString());
    }
    types.put(challengeId, new Cached<>(type, clock.instant()));
    return type;
  }

  /** The host of a host-managed challenge, or null when no host is on record. */
  public String hostOf(String challengeId, String title) {
    if (challengeId != null && !challengeId.isBlank()) {
      String fromSignoff = signoffs.findByChallengeId(challengeId)
          .map(HostSignoffEntity::getHostEmail).orElse(null);
      if (fromSignoff != null && !fromSignoff.isBlank()) {
        return fromSignoff;
      }
    }
    return hostAccess.hostManagedOwners().ownerOf(challengeId, title);
  }

  /** Who reviews this entry. */
  public Route route(JsonNode entry) {
    String cid = entry.path("challenge_id").asText("");
    String title = entry.path("challenge_title").asText("");
    if (HOST_MANAGED.equals(contentType(cid))) {
      String host = hostOf(cid, title);
      // A host-managed challenge with no host on record has nobody else to
      // review it; it falls back to the admins rather than waiting forever.
      if (host != null && !host.isBlank()) {
        return new Route(HOST_MANAGED, norm(host));
      }
    }
    return new Route(ADMIN_MANAGED, null);
  }

  /** ADMIN_MANAGED with no host, or HOST_MANAGED with that host's email. */
  public record Route(String reviewer, String hostEmail) {
    public boolean forAdmins() {
      return ADMIN_MANAGED.equals(reviewer);
    }
  }

  /** The entries a given person should review, out of the full queue. */
  public List<JsonNode> pendingFor(String email, boolean isAdmin, Delegate d) {
    List<JsonNode> out = new ArrayList<>();
    if (d == null) {
      return out;
    }
    String me = norm(email);
    for (JsonNode e : d.entries()) {
      Route r = route(e);
      if (r.forAdmins() ? isAdmin : me.equals(r.hostEmail())) {
        out.add(e);
      }
    }
    return out;
  }

  public boolean isAdmin(String email) {
    String me = norm(email);
    return !me.isEmpty() && adminUsers().stream().anyMatch(u -> me.equals(norm(u.getEmail())));
  }

  /** This app's admins, for reminders and as delegate candidates. */
  public List<UserEntity> adminUsers() {
    List<UserEntity> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (UserEntity u : users.findAll()) {
      String email = norm(u.getEmail());
      if (ADMIN_ROLES.contains(u.getRole()) && !email.isEmpty() && seen.add(email)) {
        out.add(u);
        if (out.size() >= 50) {
          break;
        }
      }
    }
    return out;
  }

  public UpstreamResponse ask(Map<String, Object> payload) {
    return upstream.postTo(upstream.sibling("moderateSubmission"), payload);
  }

  private static String firstText(JsonNode... nodes) {
    for (JsonNode n : nodes) {
      if (n != null && n.isValueNode() && !n.asText("").isBlank()) {
        return n.asText().trim();
      }
    }
    return "";
  }

  public static String norm(String v) {
    return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
  }
}
