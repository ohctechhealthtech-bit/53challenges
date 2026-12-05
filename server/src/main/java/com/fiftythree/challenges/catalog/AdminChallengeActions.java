package com.fiftythree.challenges.catalog;

import com.fiftythree.challenges.entity.CategoryEntity;
import com.fiftythree.challenges.entity.CategoryRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * The admin challenge actions ({@code challenges.*}, {@code reference.list},
 * {@code meta.actions}) answered from this site's own catalogue instead of
 * the parent platform's adminChallengeApi.
 *
 * <p>Replies keep the parent's envelope, {@code {ok:true, data}} or
 * {@code {ok:false, error:{code, message}}}, which is what
 * src/lib/adminChallengeApi.js reads.
 */
@Component
public class AdminChallengeActions {

  public static final Set<String> ACTIONS = Set.of(
      "challenges.list", "challenges.get", "challenges.create", "challenges.update",
      "challenges.delete", "reference.list", "meta.actions");

  private final ChallengeCatalog catalog;
  private final CategoryRepository categories;

  public AdminChallengeActions(ChallengeCatalog catalog, CategoryRepository categories) {
    this.catalog = catalog;
    this.categories = categories;
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  public ResponseEntity<?> handle(String action, Map<String, Object> params, String actor) {
    try {
      return switch (action) {
        case "challenges.list" -> {
          Map<String, String> filters = new LinkedHashMap<>();
          for (String k : List.of("id", "status", "stage", "season", "state", "category",
              "search", "sort", "limit")) {
            String v = ChallengeCatalog.str(params.get(k));
            if (!v.isEmpty()) filters.put(k, v);
          }
          var list = catalog.listFull(filters, true);
          withJudgeCounts(list);
          yield ok(Map.of("challenges", list, "count", list.size()));
        }
        case "challenges.get" -> catalog.getFull(ChallengeCatalog.str(params.get("id")))
            .<ResponseEntity<?>>map(c -> {
              withJudgeCounts(List.of(c));
              return ok(Map.of("challenge", c, "season_archived", false));
            })
            .orElseGet(() -> fail(404, "NOT_FOUND", "Challenge not found."));
        case "challenges.create" -> {
          var c = catalog.create(body(params), actor);
          yield ok(Map.of("challenge", c, "id", c.path("id").asText()));
        }
        case "challenges.update" -> catalog.update(ChallengeCatalog.str(params.get("id")),
                body(params), actor)
            .<ResponseEntity<?>>map(c -> ok(Map.of("challenge", c)))
            .orElseGet(() -> fail(404, "NOT_FOUND", "Challenge not found."));
        case "challenges.delete" -> {
          catalog.delete(ChallengeCatalog.str(params.get("id")));
          yield ok(Map.of("deleted", true));
        }
        case "reference.list" -> ok(catalog.reference(categoryList()));
        case "meta.actions" -> ok(Map.of("actions", List.copyOf(ACTIONS)));
        default -> fail(400, "UNKNOWN_ACTION", "Unknown action " + action);
      };
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  private com.fiftythree.challenges.entity.CompetitionAssignmentRepository invitations;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setInvitations(com.fiftythree.challenges.entity.CompetitionAssignmentRepository invitations) {
    this.invitations = invitations;
  }

  /**
   * Judges on each challenge's panel: judges_accepted, judges_invited
   * (accepted + still pending) and judges_needed (how many more to invite to
   * reach judges_required).
   */
  private void withJudgeCounts(List<? extends com.fasterxml.jackson.databind.JsonNode> list) {
    if (invitations == null || list.isEmpty()) return;
    Map<String, int[]> counts = new java.util.HashMap<>();
    for (var a : invitations.findAll()) {
      int[] c = counts.computeIfAbsent(String.valueOf(a.getCompetitionId()), k -> new int[2]);
      if ("accepted".equals(a.getStatus())) {
        c[0]++;
        c[1]++;
      } else if ("pending".equals(a.getStatus())) {
        c[1]++;
      }
    }
    for (var n : list) {
      if (!(n instanceof com.fasterxml.jackson.databind.node.ObjectNode o)) continue;
      int[] c = counts.getOrDefault(o.path("id").asText(), new int[2]);
      int required = o.path("judges_required").asInt(0);
      o.put("judges_accepted", c[0]);
      o.put("judge_count", c[0]);
      o.put("judges_invited", c[1]);
      o.put("judges_needed", Math.max(0, required - c[1]));
    }
  }

  /** The challenge fields: under {@code challenge}, or the params themselves. */
  @SuppressWarnings("unchecked")
  private static Map<String, Object> body(Map<String, Object> params) {
    Object inner = params.get("challenge");
    if (inner instanceof Map<?, ?> m) {
      return new LinkedHashMap<>((Map<String, Object>) m);
    }
    Map<String, Object> out = new LinkedHashMap<>(params);
    out.remove("id");
    return out;
  }

  /** Active categories as {key, label} for the form, in their sort order. */
  public List<Map<String, Object>> categoryList() {
    List<Map<String, Object>> out = new ArrayList<>();
    categories.findAll().stream()
        .filter(c -> !Boolean.FALSE.equals(c.getIsActive())
            && !"archived".equalsIgnoreCase(String.valueOf(c.getStatus())))
        .sorted(Comparator.comparingDouble((CategoryEntity c) ->
                c.getSortOrder() == null ? 999 : c.getSortOrder())
            .thenComparing(c -> String.valueOf(c.getName())))
        .forEach(c -> {
          Map<String, Object> row = new LinkedHashMap<>();
          String slug = c.getSlug() == null || c.getSlug().isBlank()
              ? String.valueOf(c.getName()).toLowerCase().replaceAll("[^a-z0-9]+", "-")
              : c.getSlug();
          row.put("key", slug);
          row.put("slug", slug);
          row.put("label", c.getName());
          row.put("description", c.getDescription() == null ? "" : c.getDescription());
          row.put("is_active", true);
          out.add(row);
        });
    return out;
  }

  private static ResponseEntity<?> ok(Object data) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("data", data);
    return ResponseEntity.ok(out);
  }

  private static ResponseEntity<?> fail(int status, String code, String message) {
    return ResponseEntity.status(status).body(Map.of(
        "ok", false, "error", Map.of("code", code, "message", message)));
  }
}
