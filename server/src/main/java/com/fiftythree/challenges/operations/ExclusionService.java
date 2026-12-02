package com.fiftythree.challenges.operations;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.judging.local.JudgingExtraRepository;
import com.fiftythree.challenges.judging.local.JudgingStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * People who may not enter or vote (organisers, judges, staff, their
 * immediate family), on this site (Phase 5; the old guard was a stub that
 * never blocked anyone). Checked by entry submission, paid entries, voting
 * and the entry form's early check (exclusionGuard).
 */
@Service
public class ExclusionService {

  public static final List<String> REASONS = List.of("organiser", "judge", "staff", "immediate_family");
  static final String KIND = "exclusion";

  private final JudgingExtraRepository extras;
  private final JudgingStore store;

  public ExclusionService(JudgingExtraRepository extras, JudgingStore store) {
    this.extras = extras;
    this.store = store;
  }

  public List<Map<String, Object>> list() {
    List<Map<String, Object>> out = new ArrayList<>();
    for (Map.Entry<String, ObjectNode> row : store.all(KIND).entrySet()) {
      JsonNode c = row.getValue();
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", row.getKey());
      m.put("email", c.path("email").asText(""));
      m.put("reason", c.path("reason").asText("organiser"));
      m.put("added_by", c.path("added_by").asText(""));
      m.put("date_added", c.path("date_added").asText(""));
      out.add(m);
    }
    out.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("date_added"))).reversed());
    return out;
  }

  public void add(String email, String reason, String actor) {
    String e = norm(email);
    if (!e.contains("@")) throw new IllegalArgumentException("Enter a valid email address.");
    String r = reason == null || reason.isBlank() ? "organiser" : reason.trim().toLowerCase(Locale.ROOT);
    if (!REASONS.contains(r)) throw new IllegalArgumentException("Unknown reason: " + reason);
    if (isExcluded(e)) throw new IllegalArgumentException("This email is already excluded.");
    ObjectNode c = store.newNode();
    c.put("email", e);
    c.put("reason", r);
    c.put("added_by", actor);
    c.put("date_added", Instant.now().toString());
    store.putExtra(KIND, UUID.randomUUID().toString().replace("-", "").substring(0, 24), c, actor);
  }

  public void remove(String id) {
    store.removeExtra(KIND, id);
  }

  /** Whether this address may not enter or vote. */
  public boolean isExcluded(String email) {
    String e = norm(email);
    if (e.isEmpty()) return false;
    return list().stream().anyMatch(m -> e.equals(m.get("email")));
  }

  public String reasonFor(String email) {
    String e = norm(email);
    return list().stream().filter(m -> e.equals(m.get("email"))).map(m -> String.valueOf(m.get("reason")))
        .findFirst().orElse(null);
  }

  private static String norm(String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }
}
