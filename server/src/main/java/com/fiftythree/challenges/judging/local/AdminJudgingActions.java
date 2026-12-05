package com.fiftythree.challenges.judging.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.JudgeProfileEntity;
import com.fiftythree.challenges.entity.ScoreEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * The admin judging actions answered from this site's own tables (Phase 4):
 * the Judge roster, Judge applications, Judge panel and Judge scoring tabs.
 * Replies keep the {@code {ok, data}} envelope.
 */
@Component
public class AdminJudgingActions {

  public static final Set<String> ACTIONS = Set.of(
      "judges.list", "judges.get", "judges.create", "judges.update",
      "judges.assignments.list", "judges.assign", "judges.unassign",
      "judgeApplications.list", "judgeApplications.get", "judgeApplications.decide",
      "judgePanel.get", "judgePanel.getMember", "judgePanel.assign", "judgePanel.remove",
      "judgePanel.addJudge", "judgePanel.resendInvite",
      "scoring.get", "scoring.judges", "scoring.update", "scoring.resolveTie");

  private final JudgingStore store;
  private final ChallengeCatalog catalog;
  private com.fiftythree.challenges.results.ResultsService results;

  @org.springframework.beans.factory.annotation.Autowired
  public void setResults(com.fiftythree.challenges.results.ResultsService results) {
    this.results = results;
  }

  public AdminJudgingActions(JudgingStore store, ChallengeCatalog catalog) {
    this.store = store;
    this.catalog = catalog;
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  public ResponseEntity<?> handle(String action, Map<String, Object> p, String actor) {
    try {
      return switch (action) {
        case "judges.list" -> judgesList(p);
        case "judges.get" -> judgesGet(p);
        case "judges.create" -> {
          Map<String, Object> j = body(p, "judge");
          JudgeProfileEntity created = store.upsertJudge(str(j.get("name")), str(j.get("email")),
              str(j.get("level")), list(j.get("disciplines")), true, actor);
          yield ok(Map.of("judge", store.judgeJson(created, true)));
        }
        case "judges.update" -> ok(Map.of("judge",
            store.judgeJson(store.updateJudge(str(p.get("id")), body(p, "judge"), actor), true)));
        case "judges.assignments.list" -> assignmentsList(str(first(p, "challengeId", "challenge_id")));
        case "judges.assign", "judgePanel.assign" -> {
          store.invite(str(first(p, "challengeId", "challenge_id")), str(first(p, "judgeEmail", "judge_email")), actor);
          yield ok(Map.of("assigned", true));
        }
        case "judges.unassign", "judgePanel.remove" -> {
          store.withdraw(str(first(p, "assignmentId", "assignment_id")), str(p.get("reason")), actor);
          yield ok(Map.of("removed", true));
        }
        case "judgePanel.addJudge" -> addJudge(p, actor);
        case "judgePanel.resendInvite" -> ok(Map.of("sent",
            store.resendInvite(str(first(p, "assignmentId", "assignment_id")), actor)));
        case "judgeApplications.list" -> applicationsList(p);
        case "judgeApplications.get" -> applicationGet(p, actor);
        case "judgeApplications.decide" -> {
          store.decideApplication(str(p.get("id")), str(p.get("decision")), str(p.get("level")),
              str(p.get("reason")), actor);
          yield ok(Map.of("decided", true));
        }
        case "judgePanel.get" -> panelGet(p);
        case "judgePanel.getMember" -> panelMember(p);
        case "scoring.get" -> scoringGet(p);
        case "scoring.judges" -> scoringJudges(p);
        case "scoring.update" -> scoringUpdate(p, actor);
        // Ties are settled only by the published rules, in Results (tie-break
        // round, tie-break vote, joint winners, or a two-admin manual decision).
        case "scoring.resolveTie" -> fail(409, "USE_RESULTS",
            "Ties are settled in Admin > Results, as the challenge's published rules say.");
        default -> fail(400, "UNKNOWN_ACTION", "Unknown action " + action);
      };
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  // ─────────────────────────────── roster ──────────────────────────────────

  private ResponseEntity<?> judgesList(Map<String, Object> p) {
    String status = str(p.get("status"));
    String search = str(p.get("search")).toLowerCase();
    List<JudgeProfileEntity> all = store.register();
    Map<String, int[]> counts = new HashMap<>();
    for (JudgeProfileEntity j : all) {
      int[] c = new int[4];
      for (CompetitionAssignmentEntity a : store.invitationsForJudge(j)) {
        c[0]++;
        switch (JudgingStore.nz(a.getStatus())) {
          case "accepted" -> c[1]++;
          case "pending" -> c[2]++;
          case "declined" -> c[3]++;
          default -> { }
        }
      }
      counts.put(j.getId(), c);
    }
    List<Map<String, Object>> rows = new ArrayList<>();
    int active = 0;
    for (JudgeProfileEntity j : all) {
      boolean isActive = "active".equals(j.getStatus());
      if (isActive) active++;
      if ("active".equals(status) && !isActive) continue;
      if ("inactive".equals(status) && isActive) continue;
      if (!search.isEmpty() && !(JudgingStore.nz(j.getName()) + " " + JudgingStore.nz(j.getEmail()))
          .toLowerCase().contains(search)) continue;
      Map<String, Object> r = store.judgeJson(j, true);
      int[] c = counts.get(j.getId());
      r.put("assignment_count", c[0]);
      r.put("accepted_count", c[1]);
      r.put("pending_count", c[2]);
      r.put("declined_count", c[3]);
      rows.add(r);
    }
    return ok(Map.of("judges", rows,
        "counts", Map.of("all", all.size(), "active", active, "inactive", all.size() - active)));
  }

  private ResponseEntity<?> judgesGet(Map<String, Object> p) {
    JudgeProfileEntity j = store.judge(str(p.get("id"))).orElse(null);
    if (j == null) return fail(404, "NOT_FOUND", "Judge not found.");
    List<Map<String, Object>> assignments = new ArrayList<>();
    Map<String, JudgingRound> rounds = new HashMap<>();
    for (CompetitionAssignmentEntity a : store.invitationsForJudge(j)) {
      JudgingRound r = rounds.computeIfAbsent(a.getCompetitionId(), this::safeRound);
      assignments.add(store.invitationJson(a, r));
    }
    return ok(Map.of("judge", store.judgeJson(j, true), "assignments", assignments, "works", store.works(j)));
  }

  private ResponseEntity<?> addJudge(Map<String, Object> p, String actor) {
    JudgeProfileEntity j = store.upsertJudge(str(p.get("name")), str(p.get("email")), str(p.get("level")),
        null, true, actor);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("judge", store.judgeJson(j, true));
    boolean invite = !Boolean.FALSE.equals(p.get("invite")) && !"false".equals(str(p.get("invite")));
    if (invite) {
      try {
        store.invite(str(first(p, "challengeId", "challenge_id")), j.getEmail(), actor);
      } catch (IllegalArgumentException e) {
        out.put("invite_error", e.getMessage());
      }
    }
    return ok(out);
  }

  // ───────────────────────────── applications ──────────────────────────────

  private ResponseEntity<?> applicationsList(Map<String, Object> p) {
    String status = str(p.get("status"));
    List<Map<String, Object>> all = store.applications().stream().map(store::applicationJson).toList();
    Map<String, Integer> counts = new LinkedHashMap<>();
    for (String s : List.of("pending", "new", "in_review", "contacted", "approved", "rejected")) counts.put(s, 0);
    int unread = 0;
    for (Map<String, Object> a : all) {
      counts.merge(String.valueOf(a.get("status")), 1, Integer::sum);
      if ("pending".equals(a.get("status")) && !Boolean.TRUE.equals(a.get("is_read"))) unread++;
    }
    counts.put("all", all.size());
    List<Map<String, Object>> rows = status.isEmpty() || "all".equals(status) ? all
        : all.stream().filter(a -> status.equals(a.get("status"))
            || ("new".equals(status) && "pending".equals(a.get("status")))).toList();
    return ok(Map.of("applications", rows, "counts", counts, "unread_count", unread, "count", rows.size()));
  }

  private ResponseEntity<?> applicationGet(Map<String, Object> p, String actor) {
    JudgeProfileEntity j = store.judge(str(p.get("id"))).orElse(null);
    if (j == null) return fail(404, "NOT_FOUND", "Application not found.");
    store.markRead(j, actor);
    return ok(Map.of("application", store.applicationJson(j), "works", store.works(j)));
  }

  // ─────────────────────────────── panel ───────────────────────────────────

  private JudgingRound safeRound(String challengeId) {
    try {
      return store.round(challengeId);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private ResponseEntity<?> assignmentsList(String challengeId) {
    JsonNode c = catalog.get(challengeId).orElse(null);
    if (c == null) return fail(404, "NOT_FOUND", "Challenge not found.");
    JudgingRound r = store.round(challengeId);
    List<Map<String, Object>> rows = store.invitations(challengeId).stream()
        .map(a -> store.invitationJson(a, r)).toList();
    int required = c.path("judges_required").asInt(3);
    int accepted = r.accepted().size();
    return ok(Map.of("challenge", Map.of("id", challengeId, "title", c.path("title").asText(""),
            "judges_required", required),
        "assignments", rows, "accepted_count", accepted, "panel_complete", accepted >= required));
  }

  private ResponseEntity<?> panelGet(Map<String, Object> p) {
    String challengeId = str(first(p, "challengeId", "challenge_id"));
    JsonNode c = catalog.get(challengeId).orElse(null);
    if (c == null) return fail(404, "NOT_FOUND", "Challenge not found.");
    JudgingRound r = store.round(challengeId);
    String search = str(p.get("search")).toLowerCase();
    List<CompetitionAssignmentEntity> inv = store.invitations(challengeId);
    List<Map<String, Object>> members = inv.stream().map(a -> store.invitationJson(a, r))
        .filter(m -> search.isEmpty() || (m.get("judge_name") + " " + m.get("judge_email")).toLowerCase().contains(search))
        .toList();
    Set<String> onPanel = new java.util.HashSet<>();
    inv.stream().filter(a -> Set.of("pending", "accepted").contains(JudgingStore.nz(a.getStatus())))
        .forEach(a -> onPanel.add(a.getJudgeProfileId()));
    List<Map<String, Object>> assignable = new ArrayList<>();
    for (JudgeProfileEntity j : store.register()) {
      if (!"active".equals(j.getStatus())) continue;
      Map<String, Object> m = store.judgeJson(j, true);
      m.put("already_on_panel", onPanel.contains(j.getId()));
      m.put("option_label", j.getName() + " (" + m.get("level") + ")");
      assignable.add(m);
    }
    int required = c.path("judges_required").asInt(3);
    long accepted = inv.stream().filter(a -> "accepted".equals(a.getStatus())).count();
    long pending = inv.stream().filter(a -> "pending".equals(a.getStatus())).count();
    long cancelled = inv.stream().filter(a -> "cancelled".equals(a.getStatus())).count();
    Map<String, Object> quorum = new LinkedHashMap<>();
    quorum.put("judges_required", required);
    quorum.put("accepted", accepted);
    quorum.put("pending", pending);
    quorum.put("cancelled", cancelled);
    quorum.put("panel_complete", accepted >= required);
    quorum.put("short_by", Math.max(0, required - accepted));
    quorum.put("quorum_text", accepted + " of " + required + " judges accepted");
    Map<String, Object> ch = new LinkedHashMap<>();
    ch.put("id", challengeId);
    ch.put("title", c.path("title").asText(""));
    ch.put("stage", c.path("stage").asText(""));
    ch.put("round_stage", c.path("status").asText(""));
    ch.put("category", c.path("category").asText(""));
    ch.put("coi_required", false);
    return ok(Map.of("challenge", ch, "quorum", quorum, "members", members, "count", members.size(),
        "recusals", List.of(), "recusals_count", 0, "challenge_recusals", List.of(),
        "assignable_judges", assignable));
  }

  private ResponseEntity<?> panelMember(Map<String, Object> p) {
    String challengeId = str(first(p, "challengeId", "challenge_id"));
    JudgeProfileEntity j = store.judgeByEmail(str(first(p, "judgeEmail", "judge_email"))).orElse(null);
    JudgingRound r = store.round(challengeId);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("on_master_roster", j != null);
    out.put("judge", j == null ? Map.of() : store.judgeJson(j, true));
    out.put("scoring", j == null ? Map.of() : judgeProgress(r, j.getId()));
    out.put("works", j == null ? List.of() : store.works(j));
    return ok(out);
  }

  private Map<String, Object> judgeProgress(JudgingRound r, String judgeId) {
    int eligible = r.entries().size();
    int scored = r.scoredBy(judgeId);
    double avg = r.entries().stream().map(e -> r.scoresFor(e.getId()).get(judgeId))
        .filter(java.util.Objects::nonNull).mapToDouble(r::total).average().orElse(0);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("scored_entries", scored);
    m.put("eligible_entries", eligible);
    m.put("progress_percent", eligible == 0 ? 0 : Math.round(100.0 * scored / eligible));
    m.put("outstanding_entries", Math.max(0, eligible - scored));
    m.put("average_total", JudgingRound.round(avg));
    m.put("scoring_complete", eligible > 0 && scored >= eligible);
    m.put("attestation_complete", true);
    m.put("attestations", List.of());
    m.put("recused_entry_ids", List.of());
    return m;
  }

  // ─────────────────────────────── scoring ─────────────────────────────────

  private ResponseEntity<?> scoringGet(Map<String, Object> p) {
    String challengeId = str(first(p, "challengeId", "challenge_id"));
    JsonNode c = catalog.get(challengeId).orElse(null);
    if (c == null) return fail(404, "NOT_FOUND", "Challenge not found.");
    JudgingRound r = store.round(challengeId);
    String search = str(p.get("search")).toLowerCase();
    // Ranks and ties come from the one results engine (official award).
    Map<String, Integer> rank = new HashMap<>();
    java.util.Set<String> pendingTie = new java.util.HashSet<>();
    var awards = results.preview(challengeId);
    awards.stream().filter(a -> "official".equals(a.key())).findFirst().or(() -> awards.stream().findFirst())
        .ifPresent(a -> a.groups().forEach(g -> g.entryIds().forEach(id -> {
          rank.put(id, g.rank());
          if (com.fiftythree.challenges.results.ResultsEngine.PENDING.equals(g.state())) pendingTie.add(id);
        })));
    int panelSize = r.accepted().size();

    List<Map<String, Object>> rows = new ArrayList<>();
    int scoredAny = 0;
    int fully = 0;
    int ties = 0;
    for (EntryEntity e : r.entries()) {
      Map<String, ScoreEntity> mine = r.scoresFor(e.getId());
      if (!mine.isEmpty()) scoredAny++;
      boolean complete = panelSize > 0 && mine.size() >= panelSize;
      if (complete) fully++;
      if (pendingTie.contains(e.getId())) ties++;
      if (!search.isEmpty() && !(JudgingStore.nz(e.getTitle()) + " " + JudgingStore.nz(e.getCreatorName()))
          .toLowerCase().contains(search)) continue;
      List<Map<String, Object>> judgeScores = new ArrayList<>();
      for (ScoreEntity s : mine.values()) {
        Map<String, Object> js = new LinkedHashMap<>();
        js.put("id", s.getId());
        js.put("judge_name", JudgingStore.nz(s.getJudgeName()));
        js.put("judge_email", store.judge(s.getJudgeProfileId()).map(JudgeProfileEntity::getEmail).orElse(""));
        js.put("criteria", r.criteria(s));
        js.put("total", JudgingRound.round(r.total(s)));
        js.put("submitted", true);
        js.put("is_migrated", false);
        judgeScores.add(js);
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("entry_id", e.getId());
      row.put("title", JudgingStore.nz(e.getTitle()));
      row.put("creator_name", JudgingStore.nz(e.getCreatorName()));
      row.put("state", JudgingStore.nz(e.getState()));
      row.put("division_name", JudgingStore.nz(e.getDivision()));
      row.put("is_finalist", Boolean.TRUE.equals(e.getIsFinalist()));
      row.put("judges_submitted", mine.size());
      row.put("judges_outstanding", Math.max(0, panelSize - mine.size()));
      row.put("judge_score_normalised", r.judgeAverage(e.getId()));
      row.put("scoring_complete", complete);
      row.put("votes", r.votes(e.getId()));
      row.put("public_vote_normalised", r.publicScore(e.getId()));
      row.put("combined_score", r.combined(e.getId()));
      row.put("rank", rank.get(e.getId()));
      row.put("tie_break_pending", pendingTie.contains(e.getId()));
      row.put("chief_judge_pick", false);
      row.put("requires_admin_score_review", varianceAlert(r, e.getId()));
      row.put("judge_scores", judgeScores);
      rows.add(row);
    }
    rows.sort(java.util.Comparator.comparingInt(m -> m.get("rank") == null ? Integer.MAX_VALUE : (Integer) m.get("rank")));
    int required = c.path("judges_required").asInt(3);
    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("scorable_entries", r.entries().size());
    summary.put("scored_entries", scoredAny);
    summary.put("fully_scored_entries", fully);
    summary.put("unscored_entries", r.entries().size() - scoredAny);
    summary.put("ties_pending", ties);
    summary.put("needs_score_review", rows.stream().filter(m -> Boolean.TRUE.equals(m.get("requires_admin_score_review"))).count());
    boolean locked = Boolean.TRUE.equals(r.panel().getResultsLocked());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("entries", rows);
    out.put("summary", summary);
    out.put("weighting", Map.of("judge_weight", r.judgeWeight(), "public_weight", r.publicWeight(),
        "weights_locked", !"draft".equals(c.path("status").asText("")),
        "weights_lock_reason", "Weights are set on the challenge and lock when it leaves Draft."));
    out.put("panel", Map.of("accepted_judges", panelSize, "judges_required", required,
        "panel_complete", panelSize >= required));
    out.put("scores_locked", locked);
    out.put("scores_lock_reason", locked ? "Results are locked." : "");
    out.put("has_unmigrated_legacy", false);
    return ok(out);
  }

  /** Judges more than 20 points apart on one entry. */
  static boolean varianceAlert(JudgingRound r, String entryId) {
    var totals = r.scoresFor(entryId).values().stream().mapToDouble(r::total).toArray();
    if (totals.length < 2) return false;
    double min = java.util.Arrays.stream(totals).min().orElse(0);
    double max = java.util.Arrays.stream(totals).max().orElse(0);
    return max - min > JudgingStore.VARIANCE_ALERT;
  }

  private ResponseEntity<?> scoringJudges(Map<String, Object> p) {
    String challengeId = str(first(p, "challengeId", "challenge_id"));
    JudgingRound r = store.round(challengeId);
    List<Map<String, Object>> rows = new ArrayList<>();
    int complete = 0;
    for (CompetitionAssignmentEntity a : store.invitations(challengeId)) {
      if ("cancelled".equals(a.getStatus())) continue;
      Map<String, Object> m = new LinkedHashMap<>(judgeProgress(r, a.getJudgeProfileId()));
      m.put("judge_email", JudgingStore.nz(a.getJudgeEmail()));
      m.put("judge_name", JudgingStore.nz(a.getJudgeName()));
      m.put("on_master_roster", store.judge(a.getJudgeProfileId()).isPresent());
      m.put("assignment_status", JudgingStore.nz(a.getStatus()));
      m.put("can_score", "accepted".equals(a.getStatus()));
      m.put("recused_categories", List.of());
      if (Boolean.TRUE.equals(m.get("scoring_complete"))) complete++;
      rows.add(m);
    }
    long accepted = rows.stream().filter(m -> "accepted".equals(m.get("assignment_status"))).count();
    long pending = rows.stream().filter(m -> "pending".equals(m.get("assignment_status"))).count();
    return ok(Map.of("judges", rows, "summary", Map.of("accepted", accepted, "pending", pending,
        "scoring_complete", complete, "awaiting_attestation", 0, "with_conflicts", 0)));
  }

  private ResponseEntity<?> scoringUpdate(Map<String, Object> p, String actor) {
    String challengeId = str(first(p, "challengeId", "challenge_id"));
    String op = str(p.get("operation"));
    switch (op) {
      case "save_score" -> {
        // Administrators never enter or change a judge's score. A score is
        // corrected by the judge who gave it; once results are approved that
        // needs a results correction first (ResultsService.assertScoresMayChange).
        throw new IllegalArgumentException("Administrators can't enter or change judge scores. "
            + "Ask the judge to rescore the entry; if the results are already approved, start a "
            + "correction in Results first.");
      }
      case "recompute", "migrate_legacy" -> {
        // Results are computed on every read; nothing is stored to refresh.
        return ok(Map.of("done", true));
      }
      default -> throw new IllegalArgumentException("Unknown operation: " + op);
    }
  }

  // ─────────────────────────────── plumbing ────────────────────────────────

  @SuppressWarnings("unchecked")
  private static Map<String, Object> body(Map<String, Object> p, String key) {
    return p.get(key) instanceof Map<?, ?> m ? (Map<String, Object>) m : p;
  }

  private static List<String> list(Object o) {
    return o instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
  }

  private static Object first(Map<String, Object> p, String... keys) {
    for (String k : keys) {
      if (p.get(k) != null && !String.valueOf(p.get(k)).isBlank()) return p.get(k);
    }
    return "";
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }

  private static ResponseEntity<?> ok(Object data) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("data", data);
    return ResponseEntity.ok(out);
  }

  private static ResponseEntity<?> fail(int status, String code, String message) {
    return ResponseEntity.status(status).body(Map.of("ok", false, "error", Map.of("code", code, "message", message)));
  }
}
