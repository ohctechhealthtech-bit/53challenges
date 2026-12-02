package com.fiftythree.challenges.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.mail.MailService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
      "hostRequests.update", "hostRequests.sendMessage", "hostRequests.convertPrefill", "hostRequests.convert");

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
    for (String f : List.of("start_date", "end_date", "voting_end_date", "cover_image")) {
      out.put(f, first(HostRequestStore.text(r, f), HostRequestStore.text(a, f)));
    }
    for (String f : List.of("age_divisions", "accepted_entry_types")) {
      JsonNode v = r.path(f).isArray() ? r.path(f) : a.path(f);
      out.put(f, v.isArray() ? v : store.node().arrayNode());
    }
    out.put("status", "draft");
    out.put("host_name", first(HostRequestStore.text(r, "company_name"), HostRequestStore.text(r, "contact_name")));
    out.put("host_email", HostRequestStore.text(r, "contact_email"));
    return out;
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
    if (p.get("challenge") instanceof Map<?, ?> m) fields.putAll((Map<String, Object>) m);
    fields.remove("id");
    // Always a draft: the host signs it off before it goes live.
    fields.put("status", "draft");
    ObjectNode challenge = catalog.create(fields, actor);
    String challengeId = challenge.path("id").asText();
    r.put("converted_challenge_id", challengeId);
    r.put("challenge_id", challengeId);
    r.put("status", "accepted");
    r.put("is_read", true);
    store.save(r, actor);
    log.info("Host request {} converted into challenge {} by {}", r.path("id").asText(), challengeId, actor);
    return Map.of("challenge", challenge, "challenge_id", challengeId, "request", r);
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
