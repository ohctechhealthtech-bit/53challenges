package com.fiftythree.challenges.vote;

import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.support.ApiErrors;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code detectVoteFraud}: the admin side of vote integrity (admins only).
 *
 * <pre>
 *   (no action) / scan  {challenge_id?}            run the automatic checks
 *   exclude             {vote_id, reason}          an admin takes a vote out
 *   restore             {vote_id, reason}          an admin puts a vote back
 *   confirm             {vote_id}                  an admin agrees with an automatic exclusion
 * </pre>
 *
 * The rules and the audit trail live in {@link VoteIntegrityService}; the
 * actor is always the signed-in admin, never a name sent by the browser.
 */
@RestController
public class VoteFraudController {

  private static final Logger log = LoggerFactory.getLogger(VoteFraudController.class);

  private final VoteIntegrityService integrity;
  private final CallerResolver caller;

  public VoteFraudController(VoteIntegrityService integrity, CallerResolver caller) {
    this.integrity = integrity;
    this.caller = caller;
  }

  @PostMapping("/api/apps/{appId}/functions/detectVoteFraud")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String token = str(request.get("session_token"));
    if (!caller.isAdmin(token)) {
      return ResponseEntity.status(403).body(Map.of("error", "Forbidden"));
    }
    String actor = caller.email(token);
    String action = str(request.get("action"));
    String challengeId = str(request.get("challenge_id"));
    try {
      switch (action) {
        case "", "scan" -> {
          VoteIntegrityService.ScanResult r = integrity.scan(challengeId);
          return ResponseEntity.ok(Map.of(
              "success", true,
              "scanned", r.scanned(),
              "flagged", r.flagged(),
              "byReason", Map.of("duplicate_account", r.duplicates(), "vote_spike", r.spikes())));
        }
        case "exclude" -> {
          integrity.exclude(str(request.get("vote_id")), str(request.get("reason")), actor);
          return ResponseEntity.ok(Map.of("success", true));
        }
        case "restore" -> {
          integrity.restore(str(request.get("vote_id")), str(request.get("reason")), actor);
          return ResponseEntity.ok(Map.of("success", true));
        }
        case "confirm" -> {
          integrity.confirm(str(request.get("vote_id")), actor);
          return ResponseEntity.ok(Map.of("success", true));
        }
        default -> {
          return ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
        }
      }
    } catch (IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    } catch (Exception e) {
      log.error("detectVoteFraud {} failed for challenge {}", action, challengeId, e);
      return ApiErrors.internal(e);
    }
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
