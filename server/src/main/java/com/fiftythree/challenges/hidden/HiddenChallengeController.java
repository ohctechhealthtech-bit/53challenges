package com.fiftythree.challenges.hidden;

import com.fiftythree.challenges.security.CallerResolver;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin: challenges hidden on this site.
 *
 * <pre>
 *   list                              -> {hidden}
 *   hide {challenge_id, title, reason} -> {ok}
 *   restore {challenge_id}             -> {ok}
 * </pre>
 */
@RestController
public class HiddenChallengeController {

  private static final Logger log = LoggerFactory.getLogger(HiddenChallengeController.class);

  private final HiddenChallenges hidden;
  private final HiddenChallengeRepository repo;
  private final CallerResolver caller;

  public HiddenChallengeController(HiddenChallenges hidden, HiddenChallengeRepository repo, CallerResolver caller) {
    this.hidden = hidden;
    this.repo = repo;
    this.caller = caller;
  }

  @PostMapping("/api/apps/{appId}/functions/hiddenChallenges")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> req = body == null ? Map.of() : body;
    String token = str(req.get("session_token"));
    if (!caller.isAdmin(token)) {
      return ResponseEntity.status(403).body(Map.of("error", "Admin access required"));
    }
    String id = str(req.get("challenge_id"));
    try {
      return switch (str(req.get("action"))) {
        case "list" -> ResponseEntity.ok(Map.of("hidden", repo.findAllByOrderByCreatedDateDesc()));
        case "hide" -> {
          if (id.isEmpty() || id.length() > 64) yield ResponseEntity.badRequest().body(Map.of("error", "challenge_id required"));
          hidden.hide(id, str(req.get("title")), str(req.get("reason")), caller.email(token));
          yield ResponseEntity.ok(Map.of("ok", true));
        }
        case "restore" -> {
          if (id.isEmpty()) yield ResponseEntity.badRequest().body(Map.of("error", "challenge_id required"));
          hidden.restore(id);
          yield ResponseEntity.ok(Map.of("ok", true));
        }
        default -> ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      };
    } catch (Exception e) {
      log.error("hiddenChallenges failed", e);
      return ResponseEntity.status(500).body(Map.of("error", "Something went wrong. Please try again."));
    }
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
