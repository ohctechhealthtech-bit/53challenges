package com.fiftythree.challenges.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.mail.MailService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Admin > Host requests on this site's own data ({@code hostRequests.*},
 * envelope {@code {ok, data}}): list, get, status / read updates, the
 * conversation with the applicant (emailed), and converting a request into a
 * draft challenge.
 */
@Component
public class HostRequestAdminActions {

  private static final Logger log = LoggerFactory.getLogger(HostRequestAdminActions.class);

  public static final Set<String> ACTIONS = Set.of("hostRequests.list", "hostRequests.get",
      "hostRequests.update", "hostRequests.sendMessage", "hostRequests.convertPrefill", "hostRequests.convert",
      "hostRequests.inviteJudges");

  private final HostRequestStore store;
  private final ChallengeCatalog catalog;
  private final MailService mail;
  private final String siteUrl;

  public HostRequestAdminActions(HostRequestStore store, ChallengeCatalog catalog, MailService mail,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.store = store;
    this.catalog = catalog;
    this.mail = mail;
    this.siteUrl = siteUrl.replaceAll("/+$", "");
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  public ResponseEntity<?> handle(String action, Map<String, Object> p, String actor) {
    try {
      return ResponseEntity.ok(Map.of("ok", true, "data", data(action, p, actor)));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.status(400).body(Map.of("ok", false,
          "error", Map.of("code", "invalid", "message", e.getMessage())));
    }
  }

  /** The {@code data} of an action, for callers on the server (host portal, quotes). */
  public Object data(String action, Map<String, Object> p, String actor) {
    String id = str(p.get("id"));
    return switch (action) {
      case "hostRequests.list" -> Map.of("requests", list(str(p.get("group"))));
      case "hostRequests.get" -> detail(require(id));
      case "hostRequests.update" -> Map.of("request", update(require(id), p, actor));
      case "hostRequests.sendMessage" -> {
        ObjectNode r = require(id);
        String text = str(p.get("message")).trim();
        if (text.isEmpty()) throw new IllegalArgumentException("Write a message first.");
        String sender = str(p.get("sender")).isEmpty() ? "admin" : str(p.get("sender"));
        boolean emailed = false;
        String to = HostRequestStore.text(r, "contact_email");
        if ("admin".equals(sender) && !to.isEmpty()) {
          String title = HostRequestStore.text(r, "working_title");
          emailed = mail.send(to, "About your 53 Challenges request" + (title.isEmpty() ? "" : ": " + title),
              text + "\n\n— The 53 Challenges team\n" + siteUrl);
        }
        yield Map.of("message", store.addMessage(r, sender, text, emailed, actor));
      }
      case "hostRequests.convertPrefill" -> Map.of("prefill", prefill(require(id)));
      case "hostRequests.convert" -> convert(require(id), p, actor);
      case "hostRequests.inviteJudges" -> {
        if (nominations == null) throw new IllegalArgumentException("Judge invitations are not available.");
        require(id);
        int sent = nominations.invite(id, true, actor);
        yield Map.of("sent", sent, "host_judges", nominations.status(require(id)));
      }
      default -> throw new IllegalArgumentException("Unknown action " + action);
    };
  }

  private ObjectNode require(String id) {
    return store.get(id).orElseThrow(() -> new IllegalArgumentException("This request no longer exists."));
  }

  private List<Map<String, Object>> list(String group) {
    List<Map<String, Object>> out = new ArrayList<>();
    long now = System.currentTimeMillis();
    for (ObjectNode r : store.list()) {
      if (!group.isEmpty() && !group.equals(r.path("group").asText())) continue;
      Map<String, Object> row = new LinkedHashMap<>();
      for (String f : List.of("id", "working_title", "company_name", "contact_name", "contact_email", "status",
          "is_read", "submitted_at", "group", "kind", "proposal_status", "service_package", "start_date",
          "end_date", "state", "converted_challenge_id", "payment_status")) {
        JsonNode v = r.get(f);
        if (v == null || v.isNull()) {
          row.put(f, "is_read".equals(f) ? (Object) Boolean.FALSE : "");
        } else {
          row.put(f, v.isBoolean() ? (Object) v.asBoolean() : v.asText());
        }
      }
      row.put("challenge_title", HostRequestStore.text(r, "working_title"));
      try {
        row.put("age_days", (now - java.time.Instant.parse(r.path("submitted_at").asText()).toEpochMilli()) / 86_400_000L);
      } catch (Exception e) {
        row.put("age_days", 0);
      }
      out.add(row);
    }
    return out;
  }

  private Map<String, Object> detail(ObjectNode r) {
    Map<String, Object> out = new LinkedHashMap<>();
    ObjectNode request = r.deepCopy();
    ArrayNode messages = request.path("messages").isArray() ? (ArrayNode) request.remove("messages")
        : store.node().arrayNode();
    if (!request.has("challenge_id")) request.put("challenge_id", HostRequestStore.text(r, "converted_challenge_id"));
    out.put("request", request);
    out.put("messages", messages);
    // The wizard's answers as a question / answer list (ideas and proposals).
    List<Map<String, Object>> rows = new ArrayList<>();
    JsonNode answers = r.path("answers");
    answers.fields().forEachRemaining(f -> {
      JsonNode v = f.getValue();
      if (v.isNull() || (v.isValueNode() && v.asText("").isBlank()) || (v.isContainerNode() && v.isEmpty())) return;
      if (f.getKey().startsWith("main_app_") || f.getKey().equals("source")) return;
      Map<String, Object> row = new LinkedHashMap<>();
      String label = humanise(f.getKey());
      Object value = v.isArray() ? store.node().arrayNode().addAll((ArrayNode) v) : v.isValueNode() ? v.asText() : v.toString();
      row.put("label", label);
      row.put("question", label);
      row.put("value", value);
      row.put("answer", value);
      rows.add(row);
    });
    out.put("idea_answers", rows);
    out.put("invoices", store.invoicesFor(r.path("id").asText()));
    return out;
  }

  private ObjectNode update(ObjectNode r, Map<String, Object> p, String actor) {
    if (Boolean.TRUE.equals(p.get("markRead")) || Boolean.TRUE.equals(p.get("is_read"))) r.put("is_read", true);
    String status = str(p.get("status"));
    if (!status.isEmpty()) {
      if (!HostRequestStore.STATUSES.contains(status)) throw new IllegalArgumentException("Unknown status " + status);
      if (!HostRequestStore.text(r, "converted_challenge_id").isEmpty() && !"accepted".equals(status)) {
        throw new IllegalArgumentException("This request has already been converted into a challenge.");
      }
      r.put("status", status);
      r.put("is_read", true);
    }
    for (String f : List.of("admin_notes", "proposal_status")) {
      if (p.containsKey(f)) r.put(f, str(p.get(f)));
    }
    return store.save(r, actor);
  }

  private Map<String, Object> prefill(ObjectNode r) {
    JsonNode a = r.path("answers");
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("title", first(HostRequestStore.text(r, "working_title"), HostRequestStore.text(a, "challenge_title")));
    out.put("description", first(HostRequestStore.text(r, "description"),
        HostRequestStore.text(a, "challenge_description")));
    out.put("category", first(HostRequestStore.text(r, "category"), HostRequestStore.text(a, "category")));
    for (String f : List.of("start_date", "end_date", "voting_start_date", "voting_end_date", "cover_image")) {
      out.put(f, first(HostRequestStore.text(r, f), HostRequestStore.text(a, f)));
    }
    for (String f : List.of("age_divisions", "accepted_entry_types")) {
      JsonNode v = r.path(f).isArray() ? r.path(f) : a.path(f);
      // The application keeps the age groups as "divisions".
      if ((!v.isArray() || v.isEmpty()) && "age_divisions".equals(f) && a.path("divisions").isArray()) v = a.path("divisions");
      out.put(f, v.isArray() ? v : store.node().arrayNode());
    }
    out.put("status", "draft");
    String hostName = first(HostRequestStore.text(r, "company_name"), HostRequestStore.text(a, "organisation_name"),
        HostRequestStore.text(r, "contact_name"));
    String hostEmail = first(HostRequestStore.text(r, "contact_email"), HostRequestStore.text(a, "contact_email"),
        HostRequestStore.text(a, "host_email"));
    out.put("host_name", hostName);
    out.put("host_email", hostEmail);

    // Judges: the platform judges the host picked, and the host's own judges
    // who have joined (filled in the join form from their email). The rest
    // show as waiting; they can be chosen once they join.
    Set<String> judges = new LinkedHashSet<>();
    if (judgingStore != null) {
      for (JsonNode id : a.path("selected_judge_ids")) {
        judgingStore.judge(id.asText("")).map(j -> j.getEmail()).filter(e -> e != null && e.contains("@"))
            .ifPresent(e -> judges.add(e.toLowerCase(java.util.Locale.ROOT)));
      }
    }
    List<Map<String, Object>> own = nominations == null ? List.of() : nominations.status(r);
    for (Map<String, Object> j : own) {
      if ("joined".equals(j.get("status"))) judges.add(String.valueOf(j.get("email")));
    }
    out.put("judge_emails", new ArrayList<>(judges));
    out.put("host_judges", own);
    long wanted = judges.size() + own.stream().filter(j -> !"joined".equals(j.get("status"))).count();
    if (wanted > 0) out.put("judges_required", Math.min(9, wanted));
    // A host's challenge is run by the host: they review its entries and see
    // it in their host dashboard.
    out.put("content_type", "host_managed");

    // Readiness answers the form fills in: expected entries, the host's own
    // prizes (funded by them, agreed with the consent), and who the host is.
    ObjectNode readiness = store.node();
    long expected = expectedEntries(first(HostRequestStore.text(a, "participant_range"), HostRequestStore.text(a, "scale_band")));
    if (expected > 0) readiness.putObject("structure").put("expected_entries", expected);
    readiness.putObject("judging").put("conflict_policy", "recuse_and_rescale");
    if (a.path("prizes").isArray() && !a.path("prizes").isEmpty()) {
      boolean agreed = a.path("consent_prizes").asBoolean(false);
      var rows = readiness.putObject("finance").putArray("prizes");
      for (JsonNode pr : a.path("prizes")) {
        String label = pr.path("label").asText("").trim();
        long cents = Math.round(pr.path("amount").asDouble(0) * 100);
        if (label.isEmpty() || cents <= 0) continue;
        rows.addObject().put("label", label).put("amount_cents", cents)
            .put("type", "non_cash".equals(pr.path("type").asText()) ? "non_cash" : "cash")
            .put("funding_status", agreed ? "confirmed" : "pending").put("funding_source", hostName);
      }
    }
    if (!hostEmail.isEmpty()) readiness.putArray("host_emails").add(hostEmail.toLowerCase(java.util.Locale.ROOT));
    out.put("readiness", readiness);

    // The host's consents, as the launch-checklist ticks they cover.
    List<String> ticks = new ArrayList<>();
    if (a.path("consent_terms").asBoolean(false)) { ticks.add("legal.terms"); ticks.add("legal.policies"); }
    if (a.path("consent_prizes").asBoolean(false) && readiness.has("finance")) ticks.add("finance.prize_funding");
    if (a.path("consent_content").asBoolean(false)) ticks.add("legal.copyright");
    if (a.path("consent_child_safety").asBoolean(false)) { ticks.add("child.messaging"); ticks.add("child.pii"); }
    out.put("consent_ticks", ticks);
    return out;
  }

  /** A rough number from a participant band such as "50_250" (its middle) or "under_50". */
  static long expectedEntries(String band) {
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(band == null ? "" : band);
    List<Long> n = new ArrayList<>();
    while (m.find()) n.add(Long.parseLong(m.group()));
    if (n.isEmpty()) return 0;
    return n.size() == 1 ? n.get(0) : (n.get(0) + n.get(1)) / 2;
  }

  private com.fiftythree.challenges.judging.local.JudgingStore judgingStore;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setJudgingStore(com.fiftythree.challenges.judging.local.JudgingStore judgingStore) {
    this.judgingStore = judgingStore;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> convert(ObjectNode r, Map<String, Object> p, String actor) {
    if (!HostRequestStore.text(r, "converted_challenge_id").isEmpty()) {
      throw new IllegalArgumentException("This request has already been converted into a challenge.");
    }
    Map<String, Object> fields = new LinkedHashMap<>();
    prefill(r).forEach((k, v) -> fields.put(k, v instanceof JsonNode n ? MAPPER.convertValue(n, Object.class) : v));
    fields.remove("host_name");
    fields.remove("host_email");
    fields.remove("judge_emails");
    fields.remove("host_judges");
    fields.remove("consent_ticks");
    if (p.get("challenge") instanceof Map<?, ?> m) fields.putAll((Map<String, Object>) m);
    fields.remove("id");
    // Always a draft: the host signs it off before it goes live.
    fields.put("status", "draft");
    ObjectNode challenge = catalog.create(fields, actor);
    String challengeId = challenge.path("id").asText();
    // The host's own judges become judges by joining from their email, not
    // here; an admin then chooses them on the challenge's panel.
    if ("host_managed".equals(challenge.path("content_type").asText(""))) linkToHost(r, challengeId);
    r.put("converted_challenge_id", challengeId);
    r.put("challenge_id", challengeId);
    r.put("status", "accepted");
    r.put("is_read", true);
    store.save(r, actor);
    log.info("Host request {} converted into challenge {} by {}", r.path("id").asText(), challengeId, actor);
    return Map.of("challenge", challenge, "challenge_id", challengeId, "request", r);
  }

  private HostJudgeNominations nominations;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setNominations(HostJudgeNominations nominations) {
    this.nominations = nominations;
  }

  private com.fiftythree.challenges.admin.DraftRepo applications;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setApplications(com.fiftythree.challenges.admin.DraftRepo applications) {
    this.applications = applications;
  }

  /**
   * Hands the new challenge to its host: their application record gets the
   * challenge id and becomes host-managed, which is what the host dashboard,
   * entry review and the launch checklist read to know the host runs it.
   */
  private void linkToHost(ObjectNode r, String challengeId) {
    if (applications == null) return;
    try {
      String pid = HostRequestStore.text(r, "proposal_id");
      var app = pid.isEmpty() ? null : applications.findById(pid).orElse(null);
      if (app == null) {
        // Requests sent before the link was kept: the host's application with this title.
        String title = first(HostRequestStore.text(r, "working_title"), HostRequestStore.text(r.path("answers"), "challenge_title"));
        String email = first(HostRequestStore.text(r.path("answers"), "host_email"), HostRequestStore.text(r, "contact_email"));
        for (var d : applications.findHostApplications()) {
          if (!title.equalsIgnoreCase(d.getChallengeTitle() == null ? "" : d.getChallengeTitle().trim())) continue;
          String owner = MAPPER.readTree(d.getAnswers() == null || d.getAnswers().isBlank() ? "{}" : d.getAnswers())
              .path("host_email").asText("");
          if (owner.equalsIgnoreCase(email)) { app = d; break; }
        }
      }
      if (app == null) {
        log.warn("Host request {}: no host application found to link challenge {}", r.path("id").asText(), challengeId);
        return;
      }
      app.setChallengeId(challengeId);
      app.setContentType("host_managed");
      app.setUpdatedDate(java.time.Instant.now());
      applications.save(app);
      r.put("proposal_id", app.getId());
    } catch (Exception e) {
      log.warn("Could not link challenge {} to its host: {}", challengeId, e.toString());
    }
  }

  private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
      new com.fasterxml.jackson.databind.ObjectMapper();

  private static String humanise(String key) {
    String s = key.replace('_', ' ').trim();
    return s.isEmpty() ? key : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  private static String first(String... values) {
    for (String v : values) if (v != null && !v.isBlank()) return v;
    return "";
  }

  static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
