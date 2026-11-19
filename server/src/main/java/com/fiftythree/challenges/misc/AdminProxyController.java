package com.fiftythree.challenges.misc;

import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.upstream.ChallengeApiClient.UpstreamResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import com.fiftythree.challenges.payments.StripeClient;
import com.fiftythree.challenges.quote.HostQuoteService;
import com.fiftythree.challenges.quote.HostRequestLookup;
import com.fiftythree.challenges.signoff.HostSignoffService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;

/**
 * Admin-only endpoints: {@code adminChallenge}, proxied to the parent app, and
 * {@code hostRequestQuote}, answered here.
 *
 * <p>Both exist for one reason — the API key must never reach a browser. The
 * admin check happens here, before anything is forwarded, so an unauthenticated
 * caller cannot use this app as an open relay to the parent's admin API.
 */
@RestController
public class AdminProxyController {

  private static final org.slf4j.Logger log =
      org.slf4j.LoggerFactory.getLogger(AdminProxyController.class);

  private final ChallengeApiClient upstream;
  private final CallerResolver caller;
  private final HostQuoteService quotes;
  private final HostRequestLookup requests;
  private final HostSignoffService signoffs;

  public AdminProxyController(
      ChallengeApiClient upstream, CallerResolver caller, HostQuoteService quotes,
      HostRequestLookup requests, HostSignoffService signoffs) {
    this.upstream = upstream;
    this.caller = caller;
    this.quotes = quotes;
    this.requests = requests;
    this.signoffs = signoffs;
  }

  @PostMapping("/api/apps/{appId}/functions/adminChallenge")
  public ResponseEntity<?> adminChallenge(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    ResponseEntity<?> denied = requireAdmin(request);
    if (denied != null) {
      return denied;
    }

    String action = str(request.get("action"));
    if (action.isEmpty()) {
      return error(400, "missing_action", "Missing action");
    }

    // The actor is taken from the session, never from params. An admin's own
    // actingEmail arrives in the body, and the parent records it as the name
    // against the action — so a caller could attribute a funds movement or a
    // scoring override to a colleague. Admin is already required to get here,
    // so this is not a way in; it is a way to be someone else in the log,
    // which is the part of an audit trail that has to hold.
    Map<String, Object> params = new LinkedHashMap<>();
    Object given = request.get("params");
    if (given instanceof Map<?, ?> m) {
      m.forEach((k, v) -> params.put(String.valueOf(k), v));
    }
    String actor = str(caller.email(str(request.get("session_token"))));
    params.put("actingEmail", actor);
    params.put("acting_email", actor);

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("action", action);
    payload.put("params", params);

    UpstreamResponse res = upstream.postTo(upstream.sibling("adminChallengeApi"), payload);

    // The parent reports failure in the body as ok:false while still answering
    // 200, so the status is taken from the payload when it disagrees.
    int status = res.body().path("ok").isBoolean() && !res.body().path("ok").asBoolean()
        ? (res.status() >= 400 ? res.status() : 400)
        : 200;
    if (status == 200 && "hostRequests.convert".equals(action)) {
      holdForHost(str(params.get("id")), res.body(), actor);
    }
    return ResponseEntity.status(status).body(res.body());
  }

  /**
   * A challenge made from a host's request waits for that host to sign it
   * off (see HostSignoffService). Never fails the conversion: the challenge
   * already exists on the main site, and the admin needs to see that.
   */
  private void holdForHost(String requestId, JsonNode body, String actor) {
    try {
      JsonNode data = body.path("data");
      String challengeId = firstText(
          data.path("challenge").path("id"), data.path("challenge_id"),
          data.path("request").path("converted_challenge_id"), data.path("request").path("challenge_id"),
          data.path("converted_challenge_id"), data.path("id"));
      Optional<HostRequestLookup.Applicant> applicant = requests.find(requestId, actor);
      if (challengeId.isEmpty()) {
        // The reply did not name the new challenge; the request itself does.
        challengeId = applicant.map(HostRequestLookup.Applicant::convertedChallengeId).orElse("");
      }
      String id = challengeId;
      applicant.ifPresentOrElse(
          a -> signoffs.register(id, requestId, a.source(), a.email(), a.title(), actor),
          () -> log.warn("Converted request {} not found; challenge {} not held for host sign-off", requestId, id));
    } catch (Exception e) {
      log.error("Could not hold converted challenge for host sign-off (request {})", requestId, e);
    }
  }

  private static String firstText(JsonNode... nodes) {
    for (JsonNode n : nodes) {
      if (n != null && n.isValueNode() && !n.asText("").isBlank()) {
        return n.asText().trim();
      }
    }
    return "";
  }

  /**
   * Quotes are made here, not forwarded: the main site's hostRequestQuote only
   * accepts a session the main site issued, so it refused every admin once
   * sign-in moved to this app. See {@link HostQuoteService}.
   */
  @PostMapping("/api/apps/{appId}/functions/hostRequestQuote")
  public ResponseEntity<?> hostRequestQuote(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    ResponseEntity<?> denied = requireAdmin(request);
    if (denied != null) {
      return denied;
    }
    String action = str(request.get("action"));
    String requestId = str(request.get("request_id"));
    if (requestId.isBlank()) {
      return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "request_id is required"));
    }
    try {
      HostQuoteService.Reply reply = switch (action) {
        case "send_quote" -> quotes.send(requestId, request.get("amount"), str(request.get("notes")),
            str(caller.email(str(request.get("session_token")))));
        case "check_status", "status" -> quotes.status(requestId);
        default -> HostQuoteService.Reply.error(400, "Unknown action");
      };
      return ResponseEntity.status(reply.status()).body(reply.body());
    } catch (StripeClient.StripeException e) {
      return ResponseEntity.status(e.status() >= 400 ? e.status() : 502)
          .body(Map.of("ok", false, "error", e.getMessage()));
    } catch (Exception e) {
      log.error("hostRequestQuote '{}' failed for {}", action, requestId, e);
      return ResponseEntity.status(500)
          .body(Map.of("ok", false, "error", "Could not process the quote. Please try again."));
    }
  }

  /** Null when the caller is an admin, otherwise the 403 to return. */
  private ResponseEntity<?> requireAdmin(Map<String, Object> request) {
    if (caller.isAdmin(str(request.get("session_token")))) {
      return null;
    }
    return error(403, "forbidden", "Admins only");
  }

  private static ResponseEntity<?> error(int status, String code, String message) {
    return ResponseEntity.status(status)
        .body(Map.of("ok", false, "error", Map.of("code", code, "message", message)));
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
