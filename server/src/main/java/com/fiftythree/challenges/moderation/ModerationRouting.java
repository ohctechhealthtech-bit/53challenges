package com.fiftythree.challenges.moderation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.host.HostAccessService;
import com.fiftythree.challenges.signoff.HostSignoffEntity;
import com.fiftythree.challenges.signoff.HostSignoffRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.user.UserEntity;
import com.fiftythree.challenges.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
 * <p>Entries live in this site's own entry table; decisions are applied by
 * {@link com.fiftythree.challenges.catalog.AdminEntryActions}.
 */
@Service
public class ModerationRouting {

  private static final Logger log = LoggerFactory.getLogger(ModerationRouting.class);

  public static final String ADMIN_MANAGED = "admin_managed";
  public static final String HOST_MANAGED = "host_managed";

  private static final Set<String> ADMIN_ROLES = Set.of("admin", "creator");
  private static final Duration TYPE_TTL = Duration.ofMinutes(10);
  private static final Duration QUEUE_TTL = Duration.ofMinutes(2);

  private final UserRepository users;
  private final HostAccessService hostAccess;
  private final HostSignoffRepository signoffs;
  private final Clock clock = Clock.systemUTC();

  private record Cached<T>(T value, Instant at) {}

  private final Map<String, Cached<String>> types = new ConcurrentHashMap<>();
  private volatile Cached<Delegate> queueCache;

  private final ObjectMapper mapper = new ObjectMapper();
  private EntryQueryRepository localEntries;
  private ChallengeCatalog catalog;

  @Autowired(required = false)
  public void setLocal(EntryQueryRepository localEntries, ChallengeCatalog catalog) {
    this.localEntries = localEntries;
    this.catalog = catalog;
  }

  public ModerationRouting(UserRepository users,
      HostAccessService hostAccess, HostSignoffRepository signoffs) {
    this.users = users;
    this.hostAccess = hostAccess;
    this.signoffs = signoffs;
  }

  /**
   * The pending review queue. The name is historical: entries used to live on
   * the main 53 site and were read through one of its admins (a "delegate").
   * They are this site's own now (migration/REMOVE-BASE44.md, Phase 2), so
   * {@code email} is simply the first admin of this site.
   */
  public record Delegate(String email, JsonNode queue) {
    public JsonNode entries() {
      return queue.path("entries");
    }
  }

  /** Every pending entry, newest last. Never null. */
  public Delegate delegate(boolean fresh) {
    Cached<Delegate> c = queueCache;
    if (!fresh && c != null && c.at().plus(QUEUE_TTL).isAfter(clock.instant())) {
      return c.value();
    }
    ObjectNode queue = mapper.createObjectNode();
    ArrayNode list = queue.putArray("entries");
    if (localEntries != null) {
      for (EntryEntity e : localEntries.findByStatus("pending")) {
        list.add(queueRow(e));
      }
    }
    queue.put("is_admin", true);
    String email = adminUsers().stream().findFirst().map(UserEntity::getEmail).orElse("");
    Delegate d = new Delegate(email, queue);
    queueCache = new Cached<>(d, clock.instant());
    return d;
  }

  /** Forget the cached queue, after a decision changes it. */
  public void invalidate() {
    queueCache = null;
  }

  /** An entry as the review screens read it (reviewers only: includes the email). */
  private ObjectNode queueRow(EntryEntity e) {
    ObjectNode n = mapper.createObjectNode();
    n.put("id", e.getId());
    n.put("challenge_id", nz(e.getChallengeId()));
    String title = nz(e.getChallengeTitle());
    if (title.isEmpty() && catalog != null) {
      title = catalog.get(nz(e.getChallengeId())).map(c -> c.path("title").asText("")).orElse("");
    }
    n.put("challenge_title", title);
    n.put("title", nz(e.getTitle()));
    n.put("description", nz(e.getDescription()));
    n.put("creator_name", nz(e.getCreatorName()));
    n.put("creator_email", nz(e.getCreatorEmail()));
    n.put("category", nz(e.getCategory()));
    n.put("division", nz(e.getDivision()));
    n.put("division_name", nz(e.getDivision()));
    n.put("state", nz(e.getState()));
    n.put("media_type", com.fiftythree.challenges.entry.EntryMediaType.of(e.getWorkType(), e.getWorkLink()));
    n.put("work_link", nz(e.getWorkLink()));
    n.put("work_url", nz(e.getWorkLink()));
    n.put("external_link", nz(e.getWorkLink()));
    n.put("work_text", nz(e.getWorkText()));
    n.put("status", "pending");
    n.put("guardian_approval_status", nz(e.getGuardianApprovalStatus()));
    java.time.Instant at = e.getSubmittedAt() != null ? e.getSubmittedAt() : e.getCreatedDate();
    n.put("submitted_at", at == null ? "" : at.toString());
    return n;
  }

  private static String nz(String s) {
    return s == null ? "" : s;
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
    String type = catalog != null && catalog.get(challengeId)
        .map(ch -> HOST_MANAGED.equals(ch.path("content_type").asText("")))
        .orElse(false) ? HOST_MANAGED : ADMIN_MANAGED;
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

  public static String norm(String v) {
    return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
  }
}
