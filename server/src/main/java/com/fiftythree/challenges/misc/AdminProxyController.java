package com.fiftythree.challenges.misc;

import com.fiftythree.challenges.security.CallerResolver;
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
 * Admin-only endpoints: {@code adminChallenge} (every Admin dashboard action,
 * dispatched to this site's own action classes) and {@code hostRequestQuote}.
 * The caller must be an admin of this site; the acting admin is taken from the
 * session, never from the request.
 */
@RestController
public class AdminProxyController {

  private static final org.slf4j.Logger log =
      org.slf4j.LoggerFactory.getLogger(AdminProxyController.class);

  private final CallerResolver caller;
  private final HostQuoteService quotes;
  private final HostRequestLookup requests;
  private final HostSignoffService signoffs;
  private final com.fiftythree.challenges.admin.DraftRepo hostApplications;
  private final com.fasterxml.jackson.databind.ObjectMapper jsonMapper;
  private com.fiftythree.challenges.catalog.AdminChallengeActions challengeActions;
  private com.fiftythree.challenges.catalog.AdminEntryActions entryActions;
  private com.fiftythree.challenges.judging.local.AdminJudgingActions judgingActions;
  private com.fiftythree.challenges.results.ResultsAdminActions resultsActions;
  private com.fiftythree.challenges.operations.OperationsAdminActions operationsActions;
  private com.fiftythree.challenges.host.HostRequestAdminActions hostRequestActions;
  private com.fiftythree.challenges.host.MastersService mastersActions;
  private com.fiftythree.challenges.host.HostRequestStore hostRequestStore;
  private com.fiftythree.challenges.sponsor.SponsorAdminActions sponsorActions;

  @org.springframework.beans.factory.annotation.Autowired
  public void setSponsorActions(com.fiftythree.challenges.sponsor.SponsorAdminActions a) {
    this.sponsorActions = a;
  }

  @org.springframework.beans.factory.annotation.Autowired
  public void setHostSideActions(com.fiftythree.challenges.host.HostRequestAdminActions h,
      com.fiftythree.challenges.host.MastersService m, com.fiftythree.challenges.host.HostRequestStore store) {
    this.hostRequestStore = store;
    this.hostRequestActions = h;
    this.mastersActions = m;
  }

  @org.springframework.beans.factory.annotation.Autowired
  public void setOperationsActions(com.fiftythree.challenges.operations.OperationsAdminActions a) {
    this.operationsActions = a;
  }

  private com.fiftythree.challenges.automation.AutomationAdminActions automationActions;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setAutomationActions(com.fiftythree.challenges.automation.AutomationAdminActions a) {
    this.automationActions = a;
  }

  @org.springframework.beans.factory.annotation.Autowired
  public void setResultsActions(com.fiftythree.challenges.results.ResultsAdminActions a) {
    this.resultsActions = a;
  }

  @org.springframework.beans.factory.annotation.Autowired
  public void setJudgingActions(com.fiftythree.challenges.judging.local.AdminJudgingActions a) {
    this.judgingActions = a;
  }

  @org.springframework.beans.factory.annotation.Autowired
  public void setEntryActions(com.fiftythree.challenges.catalog.AdminEntryActions a) {
    this.entryActions = a;
  }

  @org.springframework.beans.factory.annotation.Autowired
  public void setChallengeActions(com.fiftythree.challenges.catalog.AdminChallengeActions a) {
    this.challengeActions = a;
  }

  public AdminProxyController(
      CallerResolver caller, HostQuoteService quotes,
      HostRequestLookup requests, HostSignoffService signoffs,
      com.fiftythree.challenges.admin.DraftRepo hostApplications,
      com.fasterxml.jackson.databind.ObjectMapper jsonMapper) {
    this.hostApplications = hostApplications;
    this.jsonMapper = jsonMapper;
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

    // Challenges are this site's own now (migration/REMOVE-BASE44.md, Phase 1).
    if (challengeActions != null && challengeActions.handles(action)) {
      return challengeActions.handle(action, params, actor);
    }
    // Entries, approvals, votes and results too (Phase 2).
    if (entryActions != null && entryActions.handles(action)) {
      return entryActions.handle(action, params, actor);
    }
    // Judges, panels and scoring too (Phase 4).
    if (judgingActions != null && judgingActions.handles(action)) {
      return judgingActions.handle(action, params, actor);
    }
    // Voting close and finalist selection (competition automation, phase 1).
    if (automationActions != null && automationActions.handles(action)) {
      return automationActions.handle(action, params, actor);
    }
    // Results, ties and winners (Phase 4).
    if (resultsActions != null && resultsActions.handles(action)) {
      return resultsActions.handle(action, params, actor);
    }
    // Host requests and Masters & packages (Phase 6).
    if (hostRequestActions != null && hostRequestActions.handles(action)) {
      ResponseEntity<?> out = hostRequestActions.handle(action, params, actor);
      if ("hostRequests.convert".equals(action) && out.getStatusCode().is2xxSuccessful()
          && out.getBody() instanceof Map<?, ?> b) {
        holdForHost(str(params.get("id")), jsonMapper.valueToTree(b), actor);
      }
      return out;
    }
    if (mastersActions != null && mastersActions.handles(action)) {
      return mastersActions.handle(action, params, actor);
    }
    if (sponsorActions != null && sponsorActions.handles(action)) {
      return sponsorActions.handle(action, params, actor);
    }
    // Host requests audit download: the requests plus the /host-apply applications.
    if ("audit.export".equals(action) && "requests".equals(str(params.get("section")))) {
      return ResponseEntity.ok(withLocalApplications(requestsAudit()));
    }
    // Stage & config, funds, exclusions, scrutineer, stats, audit (Phase 5).
    if (operationsActions != null && operationsActions.handles(action)) {
      return operationsActions.handle(action, params, actor);
    }

    // Everything is this site's own now (migration/REMOVE-BASE44.md); there is
    // no other admin API to pass an unknown action to.
    log.warn("Unknown admin action {} from {}", action, actor);
    return error(400, "unknown_action", "Unknown admin action: " + action);
  }

  /** Admin > Host requests as audit rows ({ok, data: {rows}}). */
  private JsonNode requestsAudit() {
    com.fasterxml.jackson.databind.node.ObjectNode root = jsonMapper.createObjectNode();
    root.put("ok", true);
    com.fasterxml.jackson.databind.node.ArrayNode rows = root.putObject("data").putArray("rows");
    if (hostRequestStore != null) {
      for (JsonNode r : hostRequestStore.list()) {
        com.fasterxml.jackson.databind.node.ObjectNode o = rows.addObject();
        o.put("company", r.path("company_name").asText(""));
        o.put("contact", r.path("contact_name").asText(""));
        o.put("email", r.path("contact_email").asText(""));
        o.put("working_title", r.path("working_title").asText(""));
        o.put("status", r.path("status").asText(""));
        o.put("is_read", r.path("is_read").asBoolean(false));
        o.put("expected_participants", r.path("expected_participants").asText(""));
        o.put("budget_range", r.path("budget_range").asText(""));
        o.put("converted_challenge_id", r.path("converted_challenge_id").asText(""));
        o.put("submitted_at", r.path("submitted_at").asText(""));
        o.put("source", r.path("group").asText("enquiries"));
      }
    }
    return root;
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
