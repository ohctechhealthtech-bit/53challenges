package com.fiftythree.challenges.judging.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.JudgeProfileEntity;
import com.fiftythree.challenges.entity.ScoreEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The judge's own workspace (the Judging Control Room at /judge), answered
 * from this site's tables (Phase 4). Every answer is about the signed-in
 * judge; entries reach judges <b>blind</b>: no entrant name, email, state or
 * city, only an anonymous label, the work and the challenge brief.
 */
@Component
public class JudgePortal {

  private final JudgingStore store;
  private final ChallengeCatalog catalog;
  private com.fiftythree.challenges.results.ResultsService resultsService;
  private com.fiftythree.challenges.entity.ScoreRepository scores;

  @org.springframework.beans.factory.annotation.Autowired
  public void setResults(com.fiftythree.challenges.results.ResultsService resultsService,
      com.fiftythree.challenges.entity.ScoreRepository scores) {
    this.resultsService = resultsService;
    this.scores = scores;
  }

  public JudgePortal(JudgingStore store, ChallengeCatalog catalog) {
    this.store = store;
    this.catalog = catalog;
  }

  /** Answers a read action, or returns {"error": …}. */
  public Map<String, Object> read(String action, String judgeEmail, Map<String, Object> request) {
    Optional<JudgeProfileEntity> found = store.judgeByEmail(judgeEmail);
    if (found.isEmpty() || !"active".equals(found.get().getStatus())) {
      if ("judge-profile".equals(action)) {
        return Map.of("judge", Map.of("email", judgeEmail, "status", found.isPresent() ? "inactive" : "none"),
            "rounds", List.of());
      }
      return Map.of("error", "This account is not an active judge.");
    }
    JudgeProfileEntity judge = found.get();
    String roundId = str(request.get("round_id"));
    return switch (action) {
      case "judge-profile" -> profile(judge);
      case "judge-overview" -> overview(judge);
      case "judge-rubric" -> Map.of("rubric", Map.of("criteria", JudgingStore.RUBRIC));
      case "judge-assignments" -> Map.of("assignments", assignments(judge));
      case "judge-entries", "judge-queue" -> entries(judge, roundId, str(request.get("category")));
      case "judge-panel-progress" -> panelProgress(judge, roundId);
      case "judge-variance-alerts" -> Map.of("alerts", alerts(judge));
      case "judge-results" -> Map.of("results", results(judge, roundId));
      case "judge-policies" -> Map.of("policies", POLICIES);
      default -> Map.of("error", "Unknown action: " + action);
    };
  }

  /** Answers a write action, or returns {"error": …}. */
  public Map<String, Object> write(String action, String judgeEmail, Map<String, Object> request) {
    JudgeProfileEntity judge = store.activeJudge(judgeEmail).orElse(null);
    if (judge == null) return Map.of("error", "This account is not an active judge.");
    try {
      if ("judge-assignment-respond".equals(action)) {
        store.respond(str(request.get("assignment_id")), judge, str(request.get("response")));
        return Map.of("success", true);
      }
      if ("judge-score".equals(action)) {
        @SuppressWarnings("unchecked")
        Map<String, Object> criteria = request.get("criteria") instanceof Map<?, ?> m
            ? (Map<String, Object>) m : Map.of();
        String round = str(request.get("round_id"));
        ScoreEntity s;
        if (round.startsWith(TB)) {
          var t = resultsService.resolution(round.substring(TB.length()))
              .filter(x -> resultsService.openJudgingRounds(judge.getId()).stream()
                  .anyMatch(o -> o.getId().equals(x.getId())))
              .orElseThrow(() -> new IllegalArgumentException("This tie-break round is not open to you."));
          s = store.saveScoreOn(resultsService.tieBreakPanel(t), t.getChallengeId(), str(request.get("entry_id")),
              judge, criteria, judgeEmail, false, resultsService.entryIds(t));
        } else {
          // Approved results only change through a correction; a pending
          // approval is withdrawn by any score change.
          resultsService.assertScoresMayChange(round);
          s = store.saveScore(round, str(request.get("entry_id")), judge, criteria, judgeEmail, false);
          resultsService.scoreChanged(round, judgeEmail);
        }
        return Map.of("success", true, "score_id", s.getId());
      }
      return Map.of("error", "Unknown action: " + action);
    } catch (IllegalArgumentException e) {
      return Map.of("error", e.getMessage());
    }
  }

  // ──────────────────────────────────────────────────────────────────────────

  private List<CompetitionAssignmentEntity> live(JudgeProfileEntity judge) {
    return store.invitationsForJudge(judge).stream()
        .filter(a -> !"cancelled".equals(a.getStatus()) && !"declined".equals(a.getStatus()))
        .toList();
  }

  private Map<String, Object> profile(JudgeProfileEntity judge) {
    Map<String, Object> j = store.judgeJson(judge, true);
    j.put("status", "active");
    List<Map<String, Object>> rounds = new ArrayList<>();
    for (CompetitionAssignmentEntity a : live(judge)) {
      if ("accepted".equals(a.getStatus())) {
        rounds.add(Map.of("round_id", a.getCompetitionId(), "title", nz(a.getCompetitionTitle())));
      }
    }
    for (var t : resultsService.openJudgingRounds(judge.getId())) {
      rounds.add(Map.of("round_id", TB + t.getId(), "title", tieTitle(t)));
    }
    return Map.of("judge", j, "rounds", rounds);
  }

  private Map<String, Object> overview(JudgeProfileEntity judge) {
    int active = 0;
    int total = 0;
    int scored = 0;
    int alerts = 0;
    String next = null;
    for (CompetitionAssignmentEntity a : live(judge)) {
      if (!"accepted".equals(a.getStatus())) continue;
      active++;
      JudgingRound r = store.round(a.getCompetitionId());
      total += r.entries().size();
      scored += r.scoredBy(judge.getId());
      for (EntryEntity e : r.entries()) {
        if (AdminJudgingActions.varianceAlert(r, e.getId())) alerts++;
      }
      String due = dueDate(a.getCompetitionId());
      if (due != null && (next == null || due.compareTo(next) < 0)) next = due;
    }
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("active_assignments", active);
    m.put("entries_total", total);
    m.put("entries_scored", scored);
    m.put("entries_remaining", Math.max(0, total - scored));
    m.put("variance_alerts", alerts);
    m.put("next_due_date", next);
    m.put("submitted_label", scored + " of " + total + " scored");
    return Map.of("overview", m);
  }

  private List<Map<String, Object>> assignments(JudgeProfileEntity judge) {
    List<Map<String, Object>> out = new ArrayList<>();
    // An open tie-break judging round shows as its own accepted assignment.
    for (var t : resultsService.openJudgingRounds(judge.getId())) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("assignment_id", TB + t.getId());
      m.put("id", TB + t.getId());
      m.put("round_id", TB + t.getId());
      m.put("status", "accepted");
      m.put("challenge_title", tieTitle(t));
      m.put("stage", "tie-break");
      m.put("category", "");
      m.put("entries_total", resultsService.entryIds(t).size());
      m.put("entries_scored", tieScored(t, judge));
      m.put("due_date", null);
      out.add(m);
    }
    for (CompetitionAssignmentEntity a : live(judge)) {
      JsonNode c = catalog.get(a.getCompetitionId()).orElse(null);
      JudgingRound r = "accepted".equals(a.getStatus()) ? store.round(a.getCompetitionId()) : null;
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("assignment_id", a.getId());
      m.put("id", a.getId());
      m.put("round_id", a.getCompetitionId());
      m.put("status", nz(a.getStatus()));
      m.put("challenge_title", c == null ? nz(a.getCompetitionTitle()) : c.path("title").asText(""));
      m.put("stage", c == null ? "" : c.path("stage").asText(""));
      m.put("category", c == null ? "" : c.path("category").asText(""));
      m.put("entries_total", r == null ? 0 : r.entries().size());
      m.put("entries_scored", r == null ? 0 : r.scoredBy(judge.getId()));
      m.put("due_date", dueDate(a.getCompetitionId()));
      out.add(m);
    }
    return out;
  }

  /** The judge must have accepted a place on this challenge's panel. */
  private boolean onPanel(JudgeProfileEntity judge, String challengeId) {
    return store.accepted(challengeId).stream().anyMatch(a -> judge.getId().equals(a.getJudgeProfileId()));
  }

  private Map<String, Object> entries(JudgeProfileEntity judge, String roundId, String category) {
    if (roundId.startsWith(TB)) return tieEntries(judge, roundId.substring(TB.length()));
    List<String> rounds = roundId.isEmpty()
        ? live(judge).stream().filter(a -> "accepted".equals(a.getStatus()))
            .map(CompetitionAssignmentEntity::getCompetitionId).toList()
        : List.of(roundId);
    List<Map<String, Object>> out = new ArrayList<>();
    for (String cid : rounds) {
      if (!onPanel(judge, cid)) {
        if (!roundId.isEmpty()) return Map.of("error", "You have not accepted a place on this panel.");
        continue;
      }
      JsonNode c = catalog.get(cid).orElse(null);
      JudgingRound r = store.round(cid);
      int panelSize = r.accepted().size();
      boolean locked = Boolean.TRUE.equals(r.panel().getResultsLocked());
      for (EntryEntity e : r.entries()) {
        String cat = nz(c == null ? "" : c.path("category").asText(""));
        if (!category.isEmpty() && !category.equalsIgnoreCase(cat)) continue;
        Map<String, ScoreEntity> all = r.scoresFor(e.getId());
        ScoreEntity mine = all.get(judge.getId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("round_id", cid);
        m.put("challenge_title", c == null ? "" : c.path("title").asText(""));
        m.put("title", nz(e.getTitle()));
        String label = JudgingStore.anonymousId(e.getId());
        m.put("participant_display_name", "Entrant " + label);
        m.put("blind_name", label);
        m.put("creator_name", "Entrant " + label);
        m.put("category", cat);
        m.put("division_name", nz(e.getDivision()));
        m.put("description", nz(e.getDescription()));
        m.put("work_type", nz(e.getWorkType()));
        m.put("media_type", com.fiftythree.challenges.entry.EntryMediaType.of(e.getWorkType(), e.getWorkLink()));
        m.put("work_url", nz(e.getWorkLink()));
        m.put("work_link", nz(e.getWorkLink()));
        m.put("media_url", nz(e.getWorkLink()));
        m.put("work_text", nz(e.getWorkText()));
        m.put("brief", c == null ? "" : c.path("description").asText(""));
        m.put("status", nz(e.getStatus()));
        m.put("locked", locked);
        m.put("my_score", mine == null ? null : Map.of("criteria", r.criteria(mine), "total", r.total(mine)));
        m.put("judge_status", locked ? "locked" : mine != null ? "scored" : "to_score");
        m.put("requires_admin_score_review", AdminJudgingActions.varianceAlert(r, e.getId()));
        m.put("tie_break_pending", false);
        m.put("panel_progress", Map.of("judges_submitted", all.size(), "judges_total", panelSize));
        out.add(m);
      }
    }
    return Map.of("entries", out, "total", out.size());
  }

  private Map<String, Object> panelProgress(JudgeProfileEntity judge, String roundId) {
    List<Map<String, Object>> rows = new ArrayList<>();
    List<String> rounds = roundId.isEmpty()
        ? live(judge).stream().filter(a -> "accepted".equals(a.getStatus()))
            .map(CompetitionAssignmentEntity::getCompetitionId).toList()
        : List.of(roundId);
    for (String cid : rounds) {
      if (!onPanel(judge, cid)) continue;
      JudgingRound r = store.round(cid);
      int n = 0;
      for (CompetitionAssignmentEntity a : r.accepted()) {
        n++;
        boolean me = judge.getId().equals(a.getJudgeProfileId());
        int total = r.entries().size();
        int scored = r.scoredBy(a.getJudgeProfileId());
        Map<String, Object> m = new LinkedHashMap<>();
        // Other judges are not named to each other.
        m.put("judge_label", me ? "You" : "Judge " + (char) ('A' + n - 1));
        m.put("is_me", me);
        m.put("scored", scored);
        m.put("total", total);
        m.put("percent", total == 0 ? 0 : Math.round(100.0 * scored / total));
        m.put("submitted", total > 0 && scored >= total);
        m.put("round_id", cid);
        m.put("round_title", nz(r.panel().getCompetitionTitle()));
        // Scores stay hidden from judges until results are locked.
        m.put("revealed", Boolean.TRUE.equals(r.panel().getResultsLocked()));
        rows.add(m);
      }
    }
    return Map.of("panel_progress", rows);
  }

  private List<Map<String, Object>> alerts(JudgeProfileEntity judge) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (CompetitionAssignmentEntity a : live(judge)) {
      if (!"accepted".equals(a.getStatus())) continue;
      JudgingRound r = store.round(a.getCompetitionId());
      for (EntryEntity e : r.entries()) {
        if (!r.scoresFor(e.getId()).containsKey(judge.getId())) continue;
        double[] totals = r.scoresFor(e.getId()).values().stream().mapToDouble(r::total).toArray();
        if (totals.length < 2) continue;
        double spread = java.util.Arrays.stream(totals).max().orElse(0)
            - java.util.Arrays.stream(totals).min().orElse(0);
        if (spread > JudgingStore.VARIANCE_ALERT) {
          out.add(Map.of("id", e.getId(), "spread", JudgingRound.round(spread), "reason", "variance",
              "entry_title", nz(e.getTitle()), "challenge_title", nz(r.panel().getCompetitionTitle())));
        }
      }
    }
    return out;
  }

  /** Results are shown to judges only once they are published, from the published calculation. */
  private List<Map<String, Object>> results(JudgeProfileEntity judge, String roundId) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (roundId.isEmpty() || !onPanel(judge, roundId)) return out;
    var state = resultsService.state(roundId);
    if (!"published".equals(state.getStatus())) return out;
    JudgingRound r = store.round(roundId);
    Map<String, EntryEntity> byId = new java.util.HashMap<>();
    r.entries().forEach(e -> byId.put(e.getId(), e));
    JsonNode calc = resultsService.parse(state.getCalculation());
    for (JsonNode award : calc.path("awards")) {
      if (!"official".equals(award.path("key").asText())) continue;
      for (JsonNode g : award.path("groups")) {
        for (JsonNode idNode : g.path("entryIds")) {
          EntryEntity e = byId.get(idNode.asText());
          if (e == null) continue;
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("id", e.getId());
          m.put("rank", g.path("rank").asInt());
          m.put("aggregate_judge_score", r.judgeAverage(e.getId()));
          m.put("judge_count", r.scoresFor(e.getId()).size());
          m.put("tie_break", g.path("steps").size() > 0 ? g.path("state").asText() : null);
          m.put("entry_title", nz(e.getTitle()));
          m.put("participant_display_name", "Entrant " + JudgingStore.anonymousId(e.getId()));
          out.add(m);
        }
      }
    }
    return out;
  }

  private String dueDate(String challengeId) {
    return catalog.get(challengeId).map(c -> {
      String v = c.path("voting_end_date").asText("");
      return v.isEmpty() || "null".equals(v) ? c.path("end_date").asText(null) : v;
    }).orElse(null);
  }

  /** Round ids of tie-break judging rounds: "tb:" + the resolution id. */
  static final String TB = "tb:";

  private String tieTitle(com.fiftythree.challenges.results.TieResolutionEntity t) {
    String title = catalog.get(t.getChallengeId()).map(c -> c.path("title").asText("")).orElse("");
    return "Tie-break: " + title + " (place " + t.getPlace() + ")";
  }

  private int tieScored(com.fiftythree.challenges.results.TieResolutionEntity t, JudgeProfileEntity judge) {
    String panelId = resultsService.tieBreakPanel(t).getId();
    return (int) scores.findAll().stream().filter(s -> panelId.equals(s.getPanelId())
        && judge.getId().equals(s.getJudgeProfileId()) && "submitted".equals(s.getStatus())).count();
  }

  /** The tied entries of a tie-break round, blind, with this judge's own tie-break scores. */
  private Map<String, Object> tieEntries(JudgeProfileEntity judge, String resolutionId) {
    var t = resultsService.resolution(resolutionId)
        .filter(x -> resultsService.openJudgingRounds(judge.getId()).stream().anyMatch(o -> o.getId().equals(x.getId())))
        .orElse(null);
    if (t == null) return Map.of("error", "This tie-break round is not open to you.");
    String panelId = resultsService.tieBreakPanel(t).getId();
    Map<String, ScoreEntity> mine = new java.util.HashMap<>();
    for (ScoreEntity s : scores.findAll()) {
      if (panelId.equals(s.getPanelId()) && judge.getId().equals(s.getJudgeProfileId())) mine.put(s.getEntryId(), s);
    }
    JudgingRound r = store.round(t.getChallengeId());
    List<Map<String, Object>> out = new ArrayList<>();
    for (String id : resultsService.entryIds(t)) {
      EntryEntity e = r.entries().stream().filter(x -> x.getId().equals(id)).findFirst().orElse(null);
      if (e == null) continue;
      ScoreEntity s = mine.get(id);
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", e.getId());
      m.put("round_id", TB + t.getId());
      m.put("title", nz(e.getTitle()));
      m.put("participant_display_name", "Entrant " + JudgingStore.anonymousId(e.getId()));
      m.put("description", nz(e.getDescription()));
      m.put("work_type", nz(e.getWorkType()));
      m.put("media_type", com.fiftythree.challenges.entry.EntryMediaType.of(e.getWorkType(), e.getWorkLink()));
      m.put("work_url", nz(e.getWorkLink()));
      m.put("work_link", nz(e.getWorkLink()));
      m.put("work_text", nz(e.getWorkText()));
      m.put("tie_break_pending", true);
      m.put("my_score", s == null ? null : Map.of("criteria", r.criteria(s), "total", r.total(s)));
      m.put("judge_status", s == null ? "to_score" : "scored");
      out.add(m);
    }
    return Map.of("entries", out, "total", out.size());
  }

  static final List<Map<String, String>> POLICIES = List.of(
      Map.of("title", "Judge blind", "body", "Entries are shown without the entrant's name or location. "
          + "Do not try to find out who made an entry, and judge only the work in front of you."),
      Map.of("title", "Conflicts of interest", "body", "If you know an entrant or have any interest in an "
          + "entry, stop and tell the 53 Challenges team before scoring it."),
      Map.of("title", "Scoring", "body", "Score each of the four criteria from 0 to 25 in half points. "
          + "Your total is out of 100. You can change a score until results are locked."),
      Map.of("title", "Confidentiality", "body", "Keep entries, scores and discussions private until "
          + "results are announced."));

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
