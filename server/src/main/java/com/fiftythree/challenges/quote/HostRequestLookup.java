package com.fiftythree.challenges.quote;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.entity.ChallengeDraftEntity;
import com.fiftythree.challenges.entity.ChallengeDraftRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Who a host request belongs to, read on the server.
 *
 * <p>The quote email goes to the address on the request itself, never one the
 * browser supplied: otherwise the admin endpoint would mail a payment link to
 * any address it was handed.
 *
 * <p>Requests from /host-apply are local drafts; the rest live on the main
 * site and are read through its admin API with our key.
 */
@Component
public class HostRequestLookup {

  private static final Logger log = LoggerFactory.getLogger(HostRequestLookup.class);

  /** The applicant a quote goes to. */
  public record Applicant(String source, String email, String name, String title, String convertedChallengeId) {}

  private final ChallengeDraftRepository drafts;
  private final com.fiftythree.challenges.host.HostRequestStore store;
  private final ObjectMapper mapper;

  public HostRequestLookup(
      ChallengeDraftRepository drafts, com.fiftythree.challenges.host.HostRequestStore store,
      ObjectMapper mapper) {
    this.drafts = drafts;
    this.store = store;
    this.mapper = mapper;
  }

  public Optional<Applicant> find(String requestId, String actingEmail) {
    if (requestId == null || requestId.isBlank()) {
      return Optional.empty();
    }
    Optional<ChallengeDraftEntity> draft = drafts.findById(requestId);
    if (draft.isPresent()) {
      return Optional.of(fromDraft(draft.get()));
    }
    return fromMainSite(requestId, actingEmail);
  }

  private Applicant fromDraft(ChallengeDraftEntity d) {
    JsonNode a = readTree(d.getAnswers());
    String email = first(text(a, "contact_email"), text(a, "org_contact_email"), text(a, "host_email"));
    String name = first(text(a, "contact_name"), text(a, "name"));
    return new Applicant("local", email.toLowerCase().trim(), name, nz(d.getChallengeTitle()), nz(d.getChallengeId()));
  }

  /** A request in Admin > Host requests (enquiry, idea or proposal). */
  private Optional<Applicant> fromMainSite(String requestId, String actingEmail) {
    return store.get(requestId).map(request -> new Applicant("request",
        text(request, "contact_email").toLowerCase().trim(),
        text(request, "contact_name"),
        first(text(request, "working_title"), text(request, "company_name")),
        first(text(request, "converted_challenge_id"), text(request, "challenge_id"))));
  }

  private JsonNode readTree(String json) {
    try {
      return json == null || json.isBlank() ? mapper.createObjectNode() : mapper.readTree(json);
    } catch (Exception e) {
      return mapper.createObjectNode();
    }
  }

  private static String text(JsonNode node, String field) {
    JsonNode v = node.path(field);
    return v.isValueNode() ? v.asText("").trim() : "";
  }

  private static String first(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return "";
  }

  private static String nz(String v) {
    return v == null ? "" : v;
  }
}
