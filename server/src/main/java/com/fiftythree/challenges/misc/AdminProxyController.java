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
import com.fiftythree.challenges.moderation.ModerationRouting;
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
  private final ModerationRouting routing;
  private final com.fiftythree.challenges.sponsor.SponsorPipeline sponsors;
  private final com.fiftythree.challenges.admin.DraftRepo hostApplications;
  private final com.fasterxml.jackson.databind.ObjectMapper jsonMapper;

  public AdminProxyController(
      ChallengeApiClient upstream, CallerResolver caller, HostQuoteService quotes,
      HostRequestLookup requests, HostSignoffService signoffs, ModerationRouting routing,
      com.fiftythree.challenges.sponsor.SponsorPipeline sponsors,
      com.fiftythree.challenges.admin.DraftRepo hostApplications,
      com.fasterxml.jackson.databind.ObjectMapper jsonMapper) {
    this.hostApplications = hostApplications;
    this.jsonMapper = jsonMapper;
    this.routing = routing;
    this.sponsors = sponsors;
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

    // Entry approvals: decided here, carried out on the main site through an
    // account it trusts as admin (see ModerationRouting). Sent as the admin
    // themselves, the main site refused every admin it does not know as its
    // own: "MODERATION_REFUSED: You can only review content on your own
    // Host-managed challenge".
    if (action.startsWith("approvals.")) {
      return approvals(action, params, actor);
    }

    // Every other admin action: the main site checks that actingEmail is one of
    // ITS admins ("FORBIDDEN: Contacting an applicant is admin only"), and an
    // admin of this site may not be. This site has already checked the caller
    // is an admin here, so the action is carried out as an account the main
    // site trusts, with the real admin recorded alongside and in our log.
    ModerationRouting.Delegate trusted = routing.delegate(false);
    if (trusted != null && !trusted.email().equalsIgnoreCase(actor)) {
      params.put("actingEmail", trusted.email());
      params.put("acting_email", trusted.email());
      params.put("acting_for", actor);
      log.info("Admin {} -> {} (as {})", actor, action, trusted.email());
    }

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("action", action);
    payload.put("params", params);

    UpstreamResponse res = upstream.postTo(upstream.sibling("adminChallengeApi"), payload);

    // The parent reports failure in the body as ok:false while still answering
    // 200, so the status is taken from the payload when it disagrees.
    int status = res.body().path("ok").isBoolean() && !res.body().path("ok").asBoolean()
        ? (res.status() >= 400 ? res.status() : 400)
        : 200;
    if (status == 200 && "audit.export".equals(action) && "requests".equals(str(params.get("section")))) {
      return ResponseEntity.ok(withLocalApplications(res.body()));
    }
    if (status == 200 && "hostRequests.convert".equals(action)) {
      holdForHost(str(params.get("id")), res.body(), actor);
    }
    if (status == 200 && "sponsorApplications.decide".equals(action)
        && java.util.Set.of("approve", "approved").contains(str(params.get("decision")))) {
      sponsors.onApproved(str(params.get("id")), str(params.get("tier")));
    }
    return ResponseEntity.status(status).body(res.body());
  }

  /**
   * The Host requests tab lists the main site's requests AND this site's
   * /host-apply applications, but the main site's audit export only knows the
   * first. With none of those it returned no rows and no headers, so the
   * download was an empty file. This site's applications are added here.
   */
  private JsonNode withLocalApplications(JsonNode body) {
    if (!(body instanceof com.fasterxml.jackson.databind.node.ObjectNode root)
        || !(root.path("data") instanceof com.fasterxml.jackson.databind.node.ObjectNode data)) {
      return body;
    }
    com.fasterxml.jackson.databind.node.ArrayNode rows = data.path("rows").isArray()
        ? (com.fasterxml.jackson.databind.node.ArrayNode) data.path("rows") : data.putArray("rows");
    for (JsonNode r : rows) {
      if (r instanceof com.fasterxml.jackson.databind.node.ObjectNode o && !o.has("source")) {
        o.put("source", "enquiry");
      }
    }
    try {
      for (com.fiftythree.challenges.entity.ChallengeDraftEntity d : hostApplications.findHostApplications()) {
        JsonNode a = d.getAnswers() == null || d.getAnswers().isBlank()
            ? jsonMapper.createObjectNode() : jsonMapper.readTree(d.getAnswers());
        com.fasterxml.jackson.databind.node.ObjectNode o = rows.addObject();
        o.put("company", firstText(a.path("organisation_name"), a.path("org_name")));
        o.put("contact", firstText(a.path("contact_name"), a.path("name")));
        o.put("email", firstText(a.path("contact_email"), a.path("org_contact_email"), a.path("host_email")));
        o.put("working_title", d.getChallengeTitle() == null ? "" : d.getChallengeTitle());
        o.put("status", d.getReviewStatus() == null ? "" : d.getReviewStatus());
        o.put("is_read", true);
        o.put("expected_participants", d.getScaleBand() == null ? "" : d.getScaleBand());
        o.put("budget_range", firstText(a.path("budget")));
        o.put("converted_challenge_id", d.getChallengeId() == null ? "" : d.getChallengeId());
        o.put("submitted_at", d.getCreatedDate() == null ? "" : d.getCreatedDate().toString());
        o.put("source", "host application (/host-apply)");
      }
    } catch (Exception e) {
      log.warn("Host requests audit: could not add host applications: {}", e.toString());
    }
    com.fasterxml.jackson.databind.node.ArrayNode headers = data.putArray("headers");
    java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>();
    rows.forEach(r -> r.fieldNames().forEachRemaining(keys::add));
    if (keys.isEmpty()) {
      // Still a usable file with no rows: the columns it would have.
      keys.addAll(java.util.List.of("company", "contact", "email", "working_title", "status",
          "expected_participants", "budget_range", "converted_challenge_id", "submitted_at", "source"));
    }
    keys.forEach(headers::add);
    data.put("count", rows.size());
    return root;
  }

  /**
   * approvals.list / approvals.get / approvals.decide for the admin tab.
   *
   * <p>Admins review entries on admin-managed challenges; entries on a
   * host-managed challenge belong to its host (host dashboard) and are kept
   * out of this tab and refused here.
   */
  private ResponseEntity<?> approvals(String action, Map<String, Object> params, String actor) {
    ModerationRouting.Delegate d = routing.delegate("approvals.decide".equals(action));
    if (d == null) {
      return error(503, "no_delegate",
          "No admin of this site is also an admin on the main 53 site, so approvals cannot be carried out.");
    }
    if ("approvals.decide".equals(action)) {
      String entryId = str(params.get("id"));
      if (entryId.isEmpty()) {
        entryId = str(params.get("entry_id"));
      }
      JsonNode entry = findEntry(d, entryId);
      if (entry != null && !routing.route(entry).forAdmins()) {
        return error(403, "host_managed",
            "This challenge is host-managed. Its host approves entries from their host dashboard.");
      }
    }
    params.put("actingEmail", d.email());
    params.put("acting_email", d.email());
    params.put("decided_by", actor);
    UpstreamResponse res = upstream.postTo(upstream.sibling("adminChallengeApi"),
        Map.of("action", action, "params", params));
    int status = res.body().path("ok").isBoolean() && !res.body().path("ok").asBoolean()
        ? (res.status() >= 400 ? res.status() : 400)
        : (res.status() / 100 == 2 ? 200 : res.status());
    if (status == 200 && "approvals.decide".equals(action)) {
      routing.invalidate();
      log.info("Approval {} {} by {} via {}", str(params.get("id")), str(params.get("decision")), actor, d.email());
    }
    if (status == 200 && "approvals.list".equals(action)) {
      return ResponseEntity.ok(withoutHostManaged(res.body()));
    }
    return ResponseEntity.status(status).body(res.body());
  }

  /** The entry, from the trusted account's queue, or by asking the main site for it. */
  private JsonNode findEntry(ModerationRouting.Delegate d, String entryId) {
    if (entryId.isEmpty()) {
      return null;
    }
    for (JsonNode e : d.entries()) {
      if (entryId.equals(e.path("id").asText(""))) {
        return e;
      }
    }
    try {
      JsonNode data = upstream.postTo(upstream.sibling("adminChallengeApi"), Map.of(
          "action", "approvals.get",
          "params", Map.of("id", entryId, "actingEmail", d.email(), "acting_email", d.email()))).body().path("data");
      JsonNode entry = data.has("entry") ? data.path("entry") : data;
      return entry.isObject() && entry.has("challenge_id") ? entry : null;
    } catch (Exception e) {
      log.warn("Could not read approval {} to check who reviews it: {}", entryId, e.toString());
      return null;
    }
  }

  /** Drops host-managed entries from an approvals.list reply and corrects its counts. */
  private JsonNode withoutHostManaged(JsonNode body) {
    if (!(body instanceof com.fasterxml.jackson.databind.node.ObjectNode root)) {
      return body;
    }
    JsonNode data = root.path("data");
    com.fasterxml.jackson.databind.node.ArrayNode list = null;
    com.fasterxml.jackson.databind.node.ObjectNode holder = null;
    String field = null;
    if (data.isArray()) {
      list = (com.fasterxml.jackson.databind.node.ArrayNode) data;
    } else if (data instanceof com.fasterxml.jackson.databind.node.ObjectNode obj) {
      for (String f : java.util.List.of("entries", "items", "approvals", "results")) {
        if (obj.path(f).isArray()) {
          holder = obj;
          field = f;
          list = (com.fasterxml.jackson.databind.node.ArrayNode) obj.path(f);
          break;
        }
      }
    }
    if (list == null) {
      return body;
    }
    com.fasterxml.jackson.databind.node.ArrayNode kept = list.arrayNode();
    int dropped = 0;
    for (JsonNode e : list) {
      boolean hostManaged = e.has("challenge_id") && !routing.route(e).forAdmins();
      if (hostManaged) {
        dropped++;
      } else {
        kept.add(e);
      }
    }
    if (dropped == 0) {
      return body;
    }
    if (holder != null) {
      holder.set(field, kept);
      for (String c : java.util.List.of("pending_count", "count", "total")) {
        if (holder.path(c).isNumber()) {
          holder.put(c, Math.max(0, holder.path(c).asInt() - dropped));
        }
      }
    } else {
      root.set("data", kept);
    }
    return root;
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
