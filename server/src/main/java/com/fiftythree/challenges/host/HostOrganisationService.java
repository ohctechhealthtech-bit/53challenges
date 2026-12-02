package com.fiftythree.challenges.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.support.DocStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Host organisations and their members, kept here (Phase 6 of removing
 * Base44; the parent's hostOrganisationApi used to hold them). An
 * organisation is created for a host the first time they submit an
 * application, with them as its owner, as the parent did.
 */
@Service
public class HostOrganisationService {

  static final String ORGS = "host_org";
  static final String MEMBERS = "host_org_member";

  private final DocStore docs;

  public HostOrganisationService(DocStore docs) {
    this.docs = docs;
  }

  /** One host's organisation, as the host workspace reads it. */
  public record Organisation(
      boolean found, JsonNode organisation, JsonNode membership, boolean isOwner) {

    public String id() {
      return found && organisation != null ? organisation.path("id").asText("") : "";
    }

    public Map<String, Object> toMap() {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("found", found);
      out.put("organisation", organisation);
      out.put("membership", membership);
      out.put("is_owner", isOwner);
      return out;
    }
  }

  private static final Organisation NONE = new Organisation(false, null, null, false);

  /** The organisation a member email belongs to. */
  public Organisation byEmail(String email) {
    String e = norm(email);
    if (e.isEmpty()) {
      return NONE;
    }
    for (ObjectNode m : docs.list(MEMBERS)) {
      if (e.equals(norm(m.path("email").asText()))) {
        Optional<ObjectNode> org = docs.get(ORGS, m.path("organisation_id").asText());
        if (org.isPresent()) {
          return new Organisation(true, org.get(), m, "owner".equals(m.path("role").asText()));
        }
      }
    }
    return NONE;
  }

  public Organisation byId(String organisationId) {
    return docs.get(ORGS, organisationId)
        .map(o -> new Organisation(true, (JsonNode) o, null, false))
        .orElse(NONE);
  }

  /** Everyone attached to an organisation. */
  public List<JsonNode> members(String organisationId) {
    List<JsonNode> out = new ArrayList<>();
    if (organisationId == null || organisationId.isBlank()) {
      return out;
    }
    for (ObjectNode m : docs.list(MEMBERS)) {
      if (organisationId.equals(m.path("organisation_id").asText())) {
        out.add(m);
      }
    }
    return out;
  }

  /** The host's organisation, created with them as owner when they have none. */
  public Organisation ensureForOwner(String email, String name, String contactName, String phone) {
    Organisation existing = byEmail(email);
    if (existing.found()) {
      return existing;
    }
    String e = norm(email);
    if (e.isEmpty()) {
      return NONE;
    }
    ObjectNode org = docs.node();
    org.put("name", name == null || name.isBlank() ? "Individual host" : name.trim());
    org.put("contact_name", contactName == null ? "" : contactName.trim());
    org.put("contact_email", e);
    org.put("phone", phone == null ? "" : phone.trim());
    org.put("owner_email", e);
    org = docs.save(ORGS, org, e);
    ObjectNode member = docs.node();
    member.put("organisation_id", org.path("id").asText());
    member.put("email", e);
    member.put("name", contactName == null ? "" : contactName.trim());
    member.put("role", "owner");
    member.put("status", "active");
    member = docs.save(MEMBERS, member, e);
    return new Organisation(true, org, member, true);
  }

  private static String norm(String v) {
    return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
  }
}
