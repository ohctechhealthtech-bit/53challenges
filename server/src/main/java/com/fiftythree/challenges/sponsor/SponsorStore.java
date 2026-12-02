package com.fiftythree.challenges.sponsor;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.support.DocStore;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Sponsors (Admin > Sponsors) and sponsor applications, kept here (Phase 6
 * of removing Base44; both lived on the parent app).
 */
@Service
public class SponsorStore {

  static final String SPONSORS = "sponsor";
  static final String APPLICATIONS = "sponsor_application";
  public static final List<String> TIERS = List.of("platinum", "gold", "silver", "bronze", "community");
  public static final List<String> APPLICATION_STATUSES = List.of("new", "in_review", "contacted", "approved", "rejected");
  static final Set<String> PENDING = Set.of("new", "in_review", "contacted");

  private final DocStore docs;

  public SponsorStore(DocStore docs) {
    this.docs = docs;
  }

  public ObjectNode node() {
    return docs.node();
  }

  public DocStore docs() {
    return docs;
  }

  public List<ObjectNode> sponsors() {
    return docs.list(SPONSORS);
  }

  public Optional<ObjectNode> sponsor(String id) {
    return docs.get(SPONSORS, id);
  }

  public ObjectNode saveSponsor(ObjectNode s, String actor) {
    return docs.save(SPONSORS, s, actor);
  }

  public void deleteSponsor(String id) {
    docs.delete(SPONSORS, id);
  }

  public List<ObjectNode> applications() {
    return docs.list(APPLICATIONS);
  }

  public Optional<ObjectNode> application(String id) {
    return docs.get(APPLICATIONS, id);
  }

  public ObjectNode saveApplication(ObjectNode a, String actor) {
    return docs.save(APPLICATIONS, a, actor);
  }

  /** Applications waiting on a decision. */
  public int pendingCount() {
    return (int) applications().stream().filter(a -> PENDING.contains(a.path("status").asText("new"))).count();
  }

  /** An undecided application from this email, if any (one at a time). */
  public Optional<ObjectNode> pendingFrom(String email) {
    String e = norm(email);
    return applications().stream()
        .filter(a -> e.equals(norm(a.path("contact_email").asText()))
            && PENDING.contains(a.path("status").asText("new")))
        .findFirst();
  }

  /** An active (shown) sponsor with this contact email. */
  public Optional<ObjectNode> activeSponsorFor(String email) {
    String e = norm(email);
    return sponsors().stream()
        .filter(s -> e.equals(norm(s.path("contact_email").asText())) && s.path("is_active").asBoolean(true))
        .findFirst();
  }

  static String norm(String v) {
    return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
  }
}
