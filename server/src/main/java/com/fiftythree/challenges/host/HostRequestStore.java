package com.fiftythree.challenges.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.support.DocStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Host requests, kept here (Phase 6 of removing Base44; they used to live on
 * the parent app). Three groups share one record shape:
 *
 * <ul>
 *   <li>{@code enquiries}: "Host a challenge" requests (hostChallengeRequest),
 *   <li>{@code ideas}: "Tell us your idea" submissions,
 *   <li>{@code proposals}: /host-apply applications, created when the wizard
 *       prices them and listed once submitted or paid.
 * </ul>
 *
 * <p>Field names are the parent's ({@code company_name}, {@code contact_email},
 * {@code working_title}, {@code status}, {@code is_read}, {@code submitted_at},
 * ...) so every screen that read the parent reads these unchanged. Messages
 * live on the record.
 */
@Service
public class HostRequestStore {

  public static final String KIND = "host_request";
  public static final String INVOICE_KIND = "host_request_invoice";
  public static final Set<String> STATUSES = Set.of("new", "in_review", "contacted", "accepted", "declined");

  private final DocStore docs;

  public HostRequestStore(DocStore docs) {
    this.docs = docs;
  }

  public ObjectNode node() {
    return docs.node();
  }

  /** A new request; {@code group} is enquiries, ideas or proposals. */
  public ObjectNode create(String group, Map<String, Object> fields, boolean listed, String actor) {
    ObjectNode r = docs.mapper().valueToTree(fields);
    r.remove("id");
    r.put("group", group);
    r.put("kind", switch (group) {
      case "ideas" -> "idea";
      case "proposals" -> "proposal";
      default -> "enquiry";
    });
    r.put("status", "new");
    r.put("is_read", false);
    r.put("listed", listed);
    r.put("submitted_at", Instant.now().toString());
    if (!r.has("messages")) r.putArray("messages");
    return docs.save(KIND, r, actor);
  }

  public Optional<ObjectNode> get(String id) {
    return docs.get(KIND, id);
  }

  public ObjectNode save(ObjectNode r, String actor) {
    return docs.save(KIND, r, actor);
  }

  /** Every listed request (an application only priced, never sent, is not listed), newest first. */
  public List<ObjectNode> list() {
    List<ObjectNode> out = new ArrayList<>();
    for (ObjectNode r : docs.list(KIND)) {
      if (r.path("listed").asBoolean(true)) out.add(r);
    }
    out.sort((a, b) -> b.path("submitted_at").asText("").compareTo(a.path("submitted_at").asText("")));
    return out;
  }

  public List<ObjectNode> byGroup(String group) {
    return list().stream().filter(r -> group.equals(r.path("group").asText())).toList();
  }

  public List<ObjectNode> forEmail(String email) {
    String wanted = norm(email);
    if (wanted.isEmpty()) return List.of();
    return list().stream().filter(r -> wanted.equals(norm(r.path("contact_email").asText("")))).toList();
  }

  /** Appends a message to a request's conversation and returns it. */
  public ObjectNode addMessage(ObjectNode r, String sender, String text, boolean emailed, String actor) {
    ArrayNode messages = r.path("messages").isArray() ? (ArrayNode) r.path("messages") : r.putArray("messages");
    ObjectNode m = messages.addObject();
    String now = Instant.now().toString();
    m.put("id", Long.toString(System.currentTimeMillis(), 36) + messages.size());
    m.put("sender", sender);
    m.put("message", text);
    m.put("body", text);
    m.put("text", text);
    m.put("created_date", now);
    m.put("sent_at", now);
    m.put("emailed", emailed);
    m.put("sent_by", actor);
    save(r, actor);
    return m;
  }

  // ------------------------------------------------------------- invoices

  public ObjectNode createInvoice(String requestId, long cents, String email, String actor) {
    ObjectNode inv = docs.node();
    inv.put("request_id", requestId);
    inv.put("amount_cents", cents);
    inv.put("email", email);
    inv.put("status", cents > 0 ? "unpaid" : "paid");
    return docs.save(INVOICE_KIND, inv, actor);
  }

  public Optional<ObjectNode> invoice(String id) {
    return docs.get(INVOICE_KIND, id);
  }

  public ObjectNode saveInvoice(ObjectNode inv, String actor) {
    return docs.save(INVOICE_KIND, inv, actor);
  }

  public List<ObjectNode> invoicesFor(String requestId) {
    return docs.list(INVOICE_KIND).stream()
        .filter(i -> requestId.equals(i.path("request_id").asText())).toList();
  }

  static String norm(String v) {
    return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
  }

  static String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    return v.isValueNode() ? v.asText("").trim() : "";
  }
}
