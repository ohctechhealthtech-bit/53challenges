package com.fiftythree.challenges.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.moderation.ModerationRouting;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.upstream.ChallengeApiClient.UpstreamResponse;
import com.fiftythree.challenges.support.ApiErrors;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Java replacement for {@code moderateSubmission}: the review queue for
 * participant submissions, which live on the main 53 Challenges site.
 *
 * <p>Who reviews what is decided here (see {@link ModerationRouting}):
 * <ul>
 *   <li>an entry on an <b>admin-managed</b> challenge: any admin of this app;
 *   <li>an entry on a <b>host-managed</b> challenge: that challenge's host
 *       only, from their host dashboard. It never appears in the admin queue.
 * </ul>
 * The main site trusts only its own admins, so allowed decisions are carried
 * out through an account it accepts as admin. That delegation acts with admin
 * authority on someone else's behalf, which is why the permission check here
 * always runs first. Admins of this app used to be refused outright
 * ("MODERATION_REFUSED") unless the main site also knew them as admin.
 */
@RestController
public class ModerateSubmissionController {

  private static final Logger log = LoggerFactory.getLogger(ModerateSubmissionController.class);

  private final ModerationRouting routing;
  private final ChallengeApiClient upstream;
  private final CallerResolver caller;
  private final com.fiftythree.challenges.sponsor.SponsorPipeline sponsors;

  public ModerateSubmissionController(
      ModerationRouting routing,
      ChallengeApiClient upstream,
      CallerResolver caller,
      com.fiftythree.challenges.sponsor.SponsorPipeline sponsors) {
    this.sponsors = sponsors;
    this.routing = routing;
    this.upstream = upstream;
    this.caller = caller;
  }

  @PostMapping("/api/apps/{appId}/functions/moderateSubmission")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;

    // Identity comes from the session, never from the body.
    String sessionToken = str(request.get("session_token"));
    String actingEmail = nz(caller.email(sessionToken));
    if (actingEmail.isEmpty()) {
      return ResponseEntity.status(401).body(Map.of("error", "Please sign in"));
    }
    boolean isAdmin = caller.isAdmin(sessionToken);

    String action = str(request.get("action"));
    Map<String, Object> payload = new LinkedHashMap<>(request);
    payload.put("acting_email", actingEmail);
    payload.remove("session_token");

    try {
      return switch (action) {
        case "queue" -> queue(actingEmail, isAdmin, str(request.get("challenge_id")));
        case "decide" -> decide(payload, actingEmail, isAdmin);
        case "pending_count" -> pendingCount(actingEmail, isAdmin);
        default -> passThrough(payload);
      };
    } catch (Exception e) {
      log.error("moderateSubmission action '{}' failed", action, e);
      return ApiErrors.internal(e);
    }
  }

  /** The entries this person should review: admins see admin-managed ones, a host sees their own. */
  private ResponseEntity<?> queue(String actingEmail, boolean isAdmin, String challengeId) {
    ModerationRouting.Delegate d = routing.delegate(false);
    if (d == null) {
      return ResponseEntity.status(503).body(Map.of("error",
          "The review queue is unavailable: no admin of this site is also an admin on the main 53 site."));
    }
    List<Map<String, Object>> entries = new ArrayList<>();
    boolean hostItems = false;
    for (JsonNode e : routing.pendingFor(actingEmail, isAdmin, d)) {
      if (!challengeId.isEmpty() && !challengeId.equals(e.path("challenge_id").asText(""))) {
        continue;
      }
      hostItems |= !routing.route(e).forAdmins();
      entries.add(toMap(e));
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("entries", entries);
    out.put("is_admin", isAdmin);
    out.put("is_host", hostItems);
    out.put("reviewer_email", actingEmail);
    return ResponseEntity.ok(out);
  }

  private ResponseEntity<?> decide(Map<String, Object> payload, String actingEmail, boolean isAdmin) {
    ModerationRouting.Delegate d = routing.delegate(true);
    if (d == null) {
      return ResponseEntity.status(503).body(Map.of("error",
          "Decisions are unavailable: no admin of this site is also an admin on the main 53 site."));
    }
    String entryId = str(payload.get("entry_id"));
    JsonNode entry = null;
    for (JsonNode e : d.entries()) {
      if (entryId.equals(e.path("id").asText(""))) {
        entry = e;
        break;
      }
    }
    if (entry == null) {
      return ResponseEntity.status(404).body(Map.of("error", "This entry is no longer waiting for review."));
    }

    ModerationRouting.Route route = routing.route(entry);
    boolean allowed = route.forAdmins()
        ? isAdmin
        : ModerationRouting.norm(actingEmail).equals(route.hostEmail());
    if (!allowed) {
      String why = route.forAdmins()
          ? "Only an admin can review entries on this challenge."
          : "This challenge is host-managed. Its host reviews entries from their host dashboard.";
      return ResponseEntity.status(403).body(Map.of("error", why));
    }

    Map<String, Object> viaDelegate = new LinkedHashMap<>(payload);
    viaDelegate.put("acting_email", d.email());
    // Who actually decided, for the record, since the main site sees the delegate.
    viaDelegate.put("decided_by", actingEmail);
    UpstreamResponse result = routing.ask(viaDelegate);
    routing.invalidate();
    log.info("Entry {} decided ({}) by {} via {}", entryId, str(payload.get("decision")), actingEmail, d.email());
    return ResponseEntity.status(result.status() / 100 == 2 ? 200 : result.status()).body(result.body());
  }

  /** For the bell: how many entries wait on this person, and where to review them. */
  private ResponseEntity<?> pendingCount(String actingEmail, boolean isAdmin) {
    ModerationRouting.Delegate d = routing.delegate(false);
    if (d == null) {
      return ResponseEntity.ok(Map.of("count", 0));
    }
    int sponsorApps = isAdmin ? sponsors.pendingCount() : 0;
    int asAdmin = 0;
    int asHost = 0;
    String me = ModerationRouting.norm(actingEmail);
    for (JsonNode e : d.entries()) {
      ModerationRouting.Route r = routing.route(e);
      if (r.forAdmins()) {
        if (isAdmin) {
          asAdmin++;
        }
      } else if (me.equals(r.hostEmail())) {
        asHost++;
      }
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("count", asAdmin + asHost + sponsorApps);
    out.put("admin_count", asAdmin);
    out.put("host_count", asHost);
    out.put("sponsor_count", sponsorApps);
    out.put("link", asHost > 0 && asAdmin == 0 ? "/host-dashboard" : "/dashboard?tab=approvals");
    return ResponseEntity.ok(out);
  }

  private ResponseEntity<?> passThrough(Map<String, Object> payload) {
    UpstreamResponse res = routing.ask(payload);
    return ResponseEntity.status(res.status() / 100 == 2 ? 200 : res.status()).body(res.body());
  }



  private static Map<String, Object> toMap(JsonNode node) {
    Map<String, Object> out = new LinkedHashMap<>();
    node.fields().forEachRemaining(f -> {
      JsonNode v = f.getValue();
      if (v.isNull()) {
        out.put(f.getKey(), null);
      } else if (v.isNumber()) {
        out.put(f.getKey(), v.numberValue());
      } else if (v.isBoolean()) {
        out.put(f.getKey(), v.booleanValue());
      } else if (v.isTextual()) {
        out.put(f.getKey(), v.textValue());
      } else {
        out.put(f.getKey(), v);
      }
    });
    return out;
  }


  private static String nz(String v) {
    return v == null ? "" : v;
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
