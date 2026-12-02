package com.fiftythree.challenges.signoff;

import com.fiftythree.challenges.security.CallerResolver;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The host's side of going live.
 *
 * <pre>
 *   list     -> {challenges}   this host's challenges awaiting or given sign-off
 *   sign_off -> {signoff}      confirms the checklist and makes the challenge live
 * </pre>
 *
 * The caller is always the signed-in account; a host can only see and sign
 * off challenges registered to their own email.
 */
@RestController
public class HostSignoffController {

  private static final Logger log = LoggerFactory.getLogger(HostSignoffController.class);

  private final HostSignoffService signoffs;
  private final CallerResolver caller;

  public HostSignoffController(HostSignoffService signoffs, CallerResolver caller) {
    this.signoffs = signoffs;
    this.caller = caller;
  }

  @PostMapping("/api/apps/{appId}/functions/hostSignoff")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String email = caller.email(str(request.get("session_token")));
    if (email == null) {
      return ResponseEntity.status(401).body(Map.of("error", "Please sign in."));
    }
    try {
      return switch (str(request.get("action"))) {
        case "list" -> ResponseEntity.ok(Map.of("challenges", signoffs.forHost(email)));
        case "sign_off" -> {
          HostSignoffService.Result r = signoffs.signOff(
              str(request.get("challenge_id")),
              email,
              request.get("confirmed") instanceof Map<?, ?> m ? m : Map.of(),
              str(request.get("signed_name")));
          yield r.ok()
              ? ResponseEntity.ok(Map.of("signoff", r.signoff()))
              : ResponseEntity.status(r.status()).body(Map.of("error", r.error()));
        }
        default -> ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      };
    } catch (Exception e) {
      log.error("hostSignoff failed", e);
      return ResponseEntity.status(500).body(Map.of("error", "Could not complete the sign-off. Please try again."));
    }
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
