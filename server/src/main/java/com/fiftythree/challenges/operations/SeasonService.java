package com.fiftythree.challenges.operations;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.results.ResultsEngine;
import com.fiftythree.challenges.results.ResultsService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Stage & config (Phase 5): where a challenge is in its stages, the finalist
 * and influence settings, the season pipeline, creating a season of
 * challenges, and the scrutineer sign-off grand finals need before their
 * results are published.
 *
 * <p>Stage gates and influence values live in the challenge's settings
 * ({@code stage_gates}, {@code influence}); seasons in {@code judging_extra}
 * kind {@code season}; scrutineer sign-offs kind {@code scrutineer}.
 */
@Service
public class SeasonService {

  static final List<String[]> STEPS = List.of(
      new String[] {"draft", "Draft", "Set up and not yet public."},
      new String[] {"active", "Entries open", "Entrants submit; voting may run alongside."},
      new String[] {"voting", "Voting", "Entries closed; the public votes."},
      new String[] {"finalists", "Finalists", "Finalists chosen from the results so far."},
      new String[] {"final_round", "Final round", "The final round runs among the finalists."},
      new String[] {"completed", "Results", "Results calculated, approved and published."});

  private final ChallengeCatalog catalog;
  private final EntryQueryRepository entries;
  private final JudgingStore store;
  private final ResultsService results;

  public SeasonService(ChallengeCatalog catalog, EntryQueryRepository entries, JudgingStore store,
      ResultsService results) {
    this.catalog = catalog;
    this.entries = entries;
    this.store = store;
    this.results = results;
  }

  private JsonNode challenge(String id) {
    return catalog.get(id).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
  }

  // ─────────────────────────────── config.get ──────────────────────────────

  public Map<String, Object> config(String challengeId) {
    JsonNode c = challenge(challengeId);
    JsonNode gates = c.path("stage_gates");
    String status = c.path("status").asText("draft");
    String current = currentStep(c);
    List<Map<String, Object>> steps = new ArrayList<>();
    boolean passed = true;
    for (String[] s : STEPS) {
      String state = s[0].equals(current) ? "current" : passed ? "done" : "upcoming";
      if (s[0].equals(current)) passed = false;
      steps.add(Map.of("key", s[0], "label", s[1], "hint", s[2], "state", state));
    }
    boolean grandFinal = "grand_final".equals(c.path("stage").asText());
    JsonNode scrut = store.extra("scrutineer", challengeId);
    List<Map<String, Object>> actions = new ArrayList<>();
    switch (status) {
      case "draft" -> actions.add(action("set_stage", "active", "Open for entries",
          "Open this challenge for entries? It becomes public and its rules lock."));
      case "active" -> actions.add(action("set_stage", "voting", "Close entries and start voting",
          "Close entries now? No more entries are accepted."));
      default -> { }
    }
    if (Set.of("active", "voting").contains(status) && !gates.path("finalists_confirmed").asBoolean(false)) {
      actions.add(action("select_finalists", null, "Select finalists",
          "Mark the top " + finalistPositions(c) + " entries (ties at the cut-off included) as finalists?"));
    }
    if (gates.path("finalists_confirmed").asBoolean(false) && !gates.path("final_round_opened").asBoolean(false)) {
      actions.add(action("open_final_round", null, "Open the final round",
          "Open the final round? Voting continues among the finalists only."));
    }
    if (Set.of("voting", "completed").contains(status)) {
      actions.add(action("compute_results", null, "Calculate results",
          "Calculate provisional results now? They still need approval before anything is published."));
    }
    if ("voting".equals(status)) {
      actions.add(action("set_stage", "completed", "Close voting", "Close voting now?"));
    }
    Map<String, Object> tracker = new LinkedHashMap<>();
    tracker.put("current_label", STEPS.stream().filter(s -> s[0].equals(current)).findFirst().map(s -> s[1]).orElse(current));
    tracker.put("current_hint", STEPS.stream().filter(s -> s[0].equals(current)).findFirst().map(s -> s[2]).orElse(""));
    tracker.put("note", "Results are published from Admin > Results after a second administrator approves them.");
    tracker.put("config_locked", !"draft".equals(status));
    tracker.put("steps", steps);
    tracker.put("gates", Map.of("integrity_review_required", false, "scrutineer_required", grandFinal,
        "scrutineer_signed_off", scrut.path("signed_off").asBoolean(false),
        "finalists_confirmed", gates.path("finalists_confirmed").asBoolean(false),
        "final_round_opened", gates.path("final_round_opened").asBoolean(false)));
    tracker.put("available_actions", actions);

    Map<String, Object> influence = new LinkedHashMap<>();
    Map<String, Object> values = influenceValues(c);
    influence.put("values", values);
    influence.put("locked", !"draft".equals(status));
    influence.put("lock_reason", "draft".equals(status) ? "" : "Locked once the challenge leaves Draft.");
    influence.put("formula", "Official score = judges' average x judge weight + public score x public weight; "
        + "finalists = judge qualifiers + combined qualifiers + public wildcards.");
    influence.put("fields", Map.of(
        "numbers", List.of(
            num("judge_weight", "Judge weight (%)", 70), num("public_weight", "Public weight (%)", 30),
            num("finalist_positions", "Finalist places", 10),
            num("judge_qualifier_positions", "Places by judges' score", 5),
            num("combined_qualifier_positions", "Places by combined score", 4),
            num("public_wildcard_positions", "Public wildcards", 1)),
        "toggles", List.of(Map.of("key", "weighting_visible", "label", "Show the weighting to the public"))));

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("stage_tracker", tracker);
    out.put("judging_influence", influence);
    out.put("scrutineer", Map.of("applies", grandFinal, "scrutineer_name", scrut.path("scrutineer_name").asText(""),
        "scrutineer_signoff_date", scrut.path("signoff_at").asText("")));
    return out;
  }

  private static Map<String, Object> action(String action, String stage, String label, String confirm) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("action", action);
    if (stage != null) m.put("stage", stage);
    m.put("label", label);
    m.put("confirm", confirm);
    return m;
  }

  private static Map<String, Object> num(String key, String label, int dflt) {
    return Map.of("key", key, "label", label, "default", dflt);
  }

  String currentStep(JsonNode c) {
    String status = c.path("status").asText("draft");
    JsonNode g = c.path("stage_gates");
    if ("completed".equals(status) || "archived".equals(status)) return "completed";
    if (g.path("final_round_opened").asBoolean(false)) return "final_round";
    if (g.path("finalists_confirmed").asBoolean(false)) return "finalists";
    return switch (status) {
      case "active" -> "active";
      case "voting" -> "voting";
      default -> "draft";
    };
  }

  Map<String, Object> influenceValues(JsonNode c) {
    JsonNode inf = c.path("influence");
    Map<String, Object> v = new LinkedHashMap<>();
    v.put("judge_weight", c.path("judge_weight").asInt(70));
    v.put("public_weight", c.path("public_weight").asInt(30));
    v.put("finalist_positions", inf.path("finalist_positions").asInt(10));
    v.put("judge_qualifier_positions", inf.path("judge_qualifier_positions").asInt(5));
    v.put("combined_qualifier_positions", inf.path("combined_qualifier_positions").asInt(4));
    v.put("public_wildcard_positions", inf.path("public_wildcard_positions").asInt(1));
    v.put("weighting_visible", inf.path("weighting_visible").asBoolean(true));
    return v;
  }

  int finalistPositions(JsonNode c) {
    return c.path("influence").path("finalist_positions").asInt(10);
  }

  // ─────────────────────────────── config updates ──────────────────────────

  public void setStage(String challengeId, String stage, String actor) {
    JsonNode c = challenge(challengeId);
    String status = c.path("status").asText("draft");
    boolean allowed = switch (stage) {
      case "active" -> "draft".equals(status);
      case "voting" -> "active".equals(status);
      case "completed" -> "voting".equals(status) || "active".equals(status);
      default -> false;
    };
    if (!allowed) throw new IllegalArgumentException("A challenge that is " + status + " cannot move to " + stage + ".");
    Map<String, Object> d = new HashMap<>();
    d.put("status", stage);
    d.put("status_explicit", true);
    d.put("status_reason", "Moved to " + stage + " from Season operations");
    if ("completed".equals(stage) && c.path("voting_end_date").isTextual()
        && Instant.parse(c.path("voting_end_date").asText()).isAfter(Instant.now())) {
      // Closing voting early: the dates follow, so the pages agree.
      d.put("voting_end_date", Instant.now().toString());
    }
    catalog.update(challengeId, d, actor);
  }

  /** Marks the leading entries (ties at the cut-off included) as finalists, from the results engine. */
  public int selectFinalists(String challengeId, String actor) {
    JsonNode c = challenge(challengeId);
    int n = finalistPositions(c);
    List<ResultsEngine.AwardResult> preview = results.preview(challengeId);
    ResultsEngine.AwardResult official = preview.stream().filter(a -> "official".equals(a.key())).findFirst()
        .orElse(preview.isEmpty() ? null : preview.get(0));
    if (official == null || ResultsEngine.NO_RESULT.equals(official.status())) {
      throw new IllegalArgumentException("Nothing has been scored yet, so there are no finalists to choose.");
    }
    Set<String> finalists = new java.util.HashSet<>();
    for (ResultsEngine.Group g : official.groups()) {
      if (g.rank() <= n) finalists.addAll(g.entryIds());
    }
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) {
      boolean f = finalists.contains(e.getId());
      if (!Boolean.valueOf(f).equals(Boolean.TRUE.equals(e.getIsFinalist()))) {
        e.setIsFinalist(f);
        entries.save(e);
      }
    }
    setGate(challengeId, "finalists_confirmed", true, actor);
    return finalists.size();
  }

  public void openFinalRound(String challengeId, String actor) {
    JsonNode c = challenge(challengeId);
    if (!c.path("stage_gates").path("finalists_confirmed").asBoolean(false)) {
      throw new IllegalArgumentException("Select the finalists first.");
    }
    setGate(challengeId, "final_round_opened", true, actor);
    if (!"voting".equals(c.path("status").asText())) {
      catalog.update(challengeId, Map.of("status", "voting", "status_explicit", true,
          "status_reason", "Final round opened"), actor);
    }
  }

  private void setGate(String challengeId, String gate, boolean value, String actor) {
    JsonNode c = challenge(challengeId);
    ObjectNode g = c.path("stage_gates").isObject() ? ((ObjectNode) c.path("stage_gates")).deepCopy() : store.newNode();
    g.put(gate, value);
    g.put(gate + "_at", Instant.now().toString());
    g.put(gate + "_by", actor);
    catalog.updateSetting(challengeId, "stage_gates", g, actor);
  }

  public void updateInfluence(String challengeId, Map<String, Object> config, String actor) {
    JsonNode c = challenge(challengeId);
    if (!"draft".equals(c.path("status").asText("draft"))) {
      throw new IllegalArgumentException("The influence settings lock once the challenge leaves Draft.");
    }
    Map<String, Object> v = influenceValues(c);
    v.putAll(config);
    int jw = intOf(v.get("judge_weight"));
    int pw = intOf(v.get("public_weight"));
    if (jw < 0 || pw < 0 || jw + pw != 100) throw new IllegalArgumentException("Judge and public weights must add up to 100.");
    int places = intOf(v.get("finalist_positions"));
    int parts = intOf(v.get("judge_qualifier_positions")) + intOf(v.get("combined_qualifier_positions"))
        + intOf(v.get("public_wildcard_positions"));
    if (places < 1 || parts != places) {
      throw new IllegalArgumentException("Judge, combined and wildcard places must add up to the finalist places.");
    }
    ObjectNode inf = store.newNode();
    for (String k : List.of("finalist_positions", "judge_qualifier_positions", "combined_qualifier_positions",
        "public_wildcard_positions")) {
      inf.put(k, intOf(v.get(k)));
    }
    inf.put("weighting_visible", Boolean.TRUE.equals(v.get("weighting_visible")) || "true".equals(String.valueOf(v.get("weighting_visible"))));
    catalog.update(challengeId, Map.of("judge_weight", jw, "public_weight", pw), actor);
    catalog.updateSetting(challengeId, "influence", inf, actor);
  }

  // ─────────────────────────────── season pipeline ─────────────────────────

  public Map<String, Object> pipeline(String challengeId) {
    JsonNode c = challenge(challengeId);
    String season = c.path("season").asText("");
    List<Map<String, Object>> seasonChallenges = new ArrayList<>();
    boolean allDone = !season.isEmpty();
    if (!season.isEmpty()) {
      for (ObjectNode sc : catalog.list(Map.of("season", season), true)) {
        String st = sc.path("status").asText();
        if (!Set.of("completed", "archived").contains(st)) allDone = false;
        seasonChallenges.add(Map.of("id", sc.path("id").asText(), "title", sc.path("title").asText(),
            "stage", sc.path("stage").asText(), "stage_label", titleCase(sc.path("stage").asText()), "status", st));
      }
    }
    ObjectNode s = season.isEmpty() ? store.newNode() : store.extra("season", season);
    var state = results.state(challengeId);
    List<Map<String, Object>> podium = new ArrayList<>();
    List<Map<String, Object>> divisionWinners = new ArrayList<>();
    if ("published".equals(state.getStatus())) {
      Map<String, EntryEntity> byId = new HashMap<>();
      entries.findByChallengeIdOrderByCreatedDateDesc(challengeId).forEach(e -> byId.put(e.getId(), e));
      for (var w : results.winnersFor(challengeId, state.getResultVersion())) {
        EntryEntity e = byId.get(w.getEntryId());
        if (e == null) continue;
        Map<String, Object> m = Map.of("id", e.getId(), "entry_id", e.getId(), "title", nz(e.getTitle()),
            "creator_name", nz(e.getCreatorName()), "division", nz(e.getDivision()), "place", w.getPlace());
        if ("official".equals(w.getAwardKey())) podium.add(m);
        else divisionWinners.add(m);
      }
    }
    Object discipline = null;
    if (s.has("discipline_winner")) {
      EntryEntity e = entries.findById(s.path("discipline_winner").asText()).orElse(null);
      if (e != null) discipline = Map.of("id", e.getId(), "title", nz(e.getTitle()), "creator_name", nz(e.getCreatorName()),
          "division", nz(e.getDivision()));
    }
    List<Map<String, Object>> actions = new ArrayList<>();
    if (!season.isEmpty() && "published".equals(state.getStatus()) && !s.has("discipline_winner") && !podium.isEmpty()) {
      actions.add(action("select_discipline_winner", null, "Choose the season's discipline winner",
          "Record this entry as the season's discipline winner?"));
    }
    if (!season.isEmpty() && allDone && !s.path("completed").asBoolean(false)) {
      actions.add(action("complete_season", null, "Complete the season", "Mark the whole season as completed?"));
    }
    Map<String, Object> p = new LinkedHashMap<>();
    p.put("season", season);
    p.put("stage_label", titleCase(c.path("stage").asText()));
    p.put("is_completed", s.path("completed").asBoolean(false));
    p.put("is_archived", false);
    p.put("top_n_advance", s.path("top_n_advance").asInt(1));
    p.put("applies", !season.isEmpty());
    p.put("division_winners", divisionWinners);
    p.put("discipline_winner", discipline);
    p.put("podium", podium);
    p.put("available_actions", actions);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("season_archived", false);
    out.put("season_challenges", seasonChallenges);
    out.put("pipeline", p);
    return out;
  }

  public void seasonAction(String challengeId, String operation, String entryId, String actor) {
    JsonNode c = challenge(challengeId);
    String season = c.path("season").asText("");
    if (season.isEmpty()) throw new IllegalArgumentException("This challenge has no season.");
    ObjectNode s = store.extra("season", season);
    switch (operation) {
      case "select_discipline_winner" -> {
        var state = results.state(challengeId);
        boolean isWinner = results.winnersFor(challengeId, state.getResultVersion()).stream()
            .anyMatch(w -> w.getEntryId().equals(entryId));
        if (!"published".equals(state.getStatus()) || !isWinner) {
          throw new IllegalArgumentException("Choose an entry that won this challenge's published results.");
        }
        s.put("discipline_winner", entryId);
      }
      case "complete_season" -> s.put("completed", true);
      default -> throw new IllegalArgumentException("Unknown season action: " + operation);
    }
    s.put("updated_by", actor);
    store.putExtra("season", season, s, actor);
  }

  /** The challenges a new season would create: one per category per stage. */
  public List<Map<String, Object>> planSeason(Map<String, Object> p) {
    String season = str(p.get("season"));
    if (season.isEmpty()) throw new IllegalArgumentException("Name the season.");
    List<String> categories = p.get("categories") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
    if (categories.isEmpty()) throw new IllegalArgumentException("Choose at least one category.");
    List<Map<String, Object>> plan = new ArrayList<>();
    String[][] stages = {{"state", "State", "state_start", "state_end"}, {"national", "National", "national_start", "national_end"},
        {"grand_final", "Grand Final", "grand_start", "grand_end"}};
    for (String[] st : stages) {
      String start = str(p.get(st[2]));
      String end = str(p.get(st[3]));
      if (start.isEmpty() || end.isEmpty()) continue;
      if (!LocalDate.parse(end).isAfter(LocalDate.parse(start))) {
        throw new IllegalArgumentException(st[1] + " ends before it starts.");
      }
      for (String cat : categories) {
        plan.add(Map.of("key", cat + "-" + st[0], "title", titleCase(cat.replace('-', ' ')) + " — " + st[1] + " " + season,
            "category", cat, "stage", st[0], "start_date", start, "end_date", end));
      }
    }
    if (plan.isEmpty()) throw new IllegalArgumentException("Give the dates of at least one stage.");
    return plan;
  }

  public int createSeason(Map<String, Object> p, String actor) {
    String season = str(p.get("season"));
    List<Map<String, Object>> plan = planSeason(p);
    if (!catalog.list(Map.of("season", season), true).isEmpty()) {
      throw new IllegalArgumentException("Season " + season + " already has challenges.");
    }
    int n = 0;
    for (Map<String, Object> item : plan) {
      Map<String, Object> d = new HashMap<>();
      d.put("title", item.get("title"));
      d.put("description", "Part of the " + season + " season. Add the brief before opening this challenge.");
      d.put("category", item.get("category"));
      d.put("stage", item.get("stage"));
      d.put("season", season);
      d.put("status", "draft");
      d.put("start_date", item.get("start_date"));
      d.put("end_date", item.get("end_date"));
      catalog.create(d, actor);
      n++;
    }
    ObjectNode s = store.extra("season", season);
    s.put("top_n_advance", Math.max(1, intOf(p.getOrDefault("top_n_advance", 1))));
    s.put("created_by", actor);
    store.putExtra("season", season, s, actor);
    return n;
  }

  // ─────────────────────────────── scrutineer ──────────────────────────────

  public Map<String, Object> scrutineer(String challengeId) {
    JsonNode c = challenge(challengeId);
    if (!"grand_final".equals(c.path("stage").asText())) {
      throw new IllegalArgumentException("The scrutineer sign-off only applies to grand-final challenges.");
    }
    JsonNode s = store.extra("scrutineer", challengeId);
    var state = results.state(challengeId);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("scrutineer_name", s.path("scrutineer_name").asText(""));
    out.put("signed_off", s.path("signed_off").asBoolean(false));
    out.put("signoff_at", s.path("signoff_at").asText(null));
    out.put("voting_locked", Set.of("judging", "completed").contains(c.path("status").asText()));
    out.put("start_date", c.path("start_date").asText(null));
    out.put("end_date", c.path("end_date").asText(null));
    out.put("voting_end_date", c.path("voting_end_date").asText(null));
    out.put("can_complete_season", "published".equals(state.getStatus()));
    out.put("export_contents", List.of("Every entry and its status", "Every judge score", "Counted and excluded votes",
        "The results calculation with each tie-break step", "The results audit trail"));
    return out;
  }

  public void scrutineerUpdate(String challengeId, String operation, String name, String actor) {
    scrutineer(challengeId);
    ObjectNode s = store.extra("scrutineer", challengeId);
    switch (operation) {
      case "signoff" -> {
        var state = results.state(challengeId);
        if (!Set.of("finalized", "awaiting_approval").contains(state.getStatus())) {
          throw new IllegalArgumentException("The scrutineer signs off results that are awaiting approval or finalized.");
        }
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Give the scrutineer's name.");
        s.put("scrutineer_name", name.trim());
        s.put("signed_off", true);
        s.put("signoff_at", Instant.now().toString());
        s.put("signed_off_by", actor);
        s.put("result_version", state.getResultVersion());
      }
      case "export" -> s.put("exported_at", Instant.now().toString());
      default -> throw new IllegalArgumentException("Unknown scrutineer operation: " + operation);
    }
    store.putExtra("scrutineer", challengeId, s, actor);
  }

  /** Grand finals need the scrutineer's sign-off of the current result version before publication. */
  public boolean scrutineerBlocksPublication(String challengeId, int resultVersion) {
    JsonNode c = challenge(challengeId);
    if (!"grand_final".equals(c.path("stage").asText())) return false;
    JsonNode s = store.extra("scrutineer", challengeId);
    return !s.path("signed_off").asBoolean(false) || s.path("result_version").asInt(0) != resultVersion;
  }

  static int intOf(Object o) {
    try {
      return o == null ? 0 : (int) Math.round(Double.parseDouble(String.valueOf(o)));
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Not a number: " + o);
    }
  }

  static String titleCase(String s) {
    if (s == null || s.isEmpty()) return "";
    String t = s.replace('_', ' ');
    StringBuilder b = new StringBuilder();
    for (String w : t.split(" ")) {
      if (w.isEmpty()) continue;
      if (b.length() > 0) b.append(' ');
      b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
    }
    return b.toString();
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
