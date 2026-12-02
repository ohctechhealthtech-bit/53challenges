package com.fiftythree.challenges.results;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * Admin > Results: the results lifecycle as admin actions ({@code {ok, data}}).
 *
 * <pre>
 *   results.get          state, standings per award, ties, winners, audit
 *   results.calculate    (re)calculate provisional results
 *   results.submit       send for approval
 *   results.approve      a different admin approves: winner records written
 *   results.reject       back to provisional, with a reason
 *   results.publish      winners public, results locked
 *   results.correct      start an audited correction (new result version)
 *   ties.open            open the published tie-break round (judging / vote)
 *   ties.propose         propose a manual decision with reason and evidence
 *   ties.decide          a different admin approves or rejects it
 *   rules.amend          amend locked rules, with a reason, before any result
 * </pre>
 */
@Component
public class ResultsAdminActions {

  public static final Set<String> ACTIONS = Set.of("results.get", "results.calculate", "results.submit",
      "results.approve", "results.reject", "results.publish", "results.correct", "ties.open", "ties.propose",
      "ties.decide", "rules.amend");

  private final ResultsService results;
  private final ChallengeCatalog catalog;
  private final EntryQueryRepository entries;
  private final TieBreakVoteRepository tieVotes;
  private final ObjectMapper mapper;

  public ResultsAdminActions(ResultsService results, ChallengeCatalog catalog, EntryQueryRepository entries,
      TieBreakVoteRepository tieVotes, ObjectMapper mapper) {
    this.results = results;
    this.catalog = catalog;
    this.entries = entries;
    this.tieVotes = tieVotes;
    this.mapper = mapper;
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  public ResponseEntity<?> handle(String action, Map<String, Object> p, String actor) {
    String challengeId = str(first(p, "challengeId", "challenge_id"));
    try {
      switch (action) {
        case "results.get" -> { return ok(view(challengeId, actor)); }
        case "results.calculate" -> results.calculate(challengeId, actor);
        case "results.submit" -> results.submit(challengeId, actor);
        case "results.approve" -> results.approve(challengeId, actor);
        case "results.reject" -> results.reject(challengeId, actor, str(p.get("reason")));
        case "results.publish" -> results.publish(challengeId, actor);
        case "results.correct" -> results.correct(challengeId, actor, str(p.get("reason")));
        case "ties.open" -> {
          Instant ends = null;
          if (!str(p.get("ends_at")).isEmpty()) ends = Instant.parse(str(p.get("ends_at")));
          else if (!str(p.get("hours")).isEmpty()) ends = Instant.now().plus(Duration.ofHours(Long.parseLong(str(p.get("hours")))));
          results.openTieBreak(challengeId, str(p.get("award_key")), Integer.parseInt(str(p.get("place"))),
              str(p.get("method")), ends, actor);
        }
        case "ties.propose" -> results.proposeManual(challengeId, str(p.get("award_key")),
            Integer.parseInt(str(p.get("place"))), str(p.get("winner_entry_id")), str(p.get("reason")),
            str(p.get("evidence")), actor);
        case "ties.decide" -> {
          var t = results.decideManual(str(p.get("resolution_id")), "approve".equals(str(p.get("decision"))),
              str(p.get("reason")), actor);
          challengeId = t.getChallengeId();
        }
        case "rules.amend" -> results.amendRules(challengeId, mapper.valueToTree(p.get("rules")),
            str(p.get("reason")), actor);
        default -> { return fail(400, "UNKNOWN_ACTION", "Unknown action " + action); }
      }
      return ok(view(challengeId, actor));
    } catch (ObjectOptimisticLockingFailureException e) {
      return fail(409, "CONFLICT", "Someone else changed these results at the same moment. Reload and try again.");
    } catch (org.springframework.dao.DataIntegrityViolationException e) {
      return fail(409, "CONFLICT", "These winners are already recorded (or conflict with another decision). Reload.");
    } catch (NumberFormatException | java.time.format.DateTimeParseException e) {
      return fail(400, "VALIDATION", "A number or date in the request is not valid.");
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  /** Everything the Results tab shows. */
  Map<String, Object> view(String challengeId, String actor) {
    JsonNode c = catalog.get(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    ChallengeResultEntity s = results.state(challengeId);
    JsonNode calc = results.parse(s.getCalculation());
    Map<String, EntryEntity> byId = new HashMap<>();
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) byId.put(e.getId(), e);

    List<Map<String, Object>> awards = new ArrayList<>();
    for (JsonNode a : calc.path("awards")) {
      Map<String, Object> award = new LinkedHashMap<>();
      award.put("key", a.path("key").asText());
      award.put("label", a.path("label").asText());
      award.put("basis", a.path("basis").asText());
      award.put("places", a.path("places").asInt());
      award.put("division", a.path("division").asText(""));
      award.put("status", a.path("status").asText());
      List<Map<String, Object>> rows = new ArrayList<>();
      for (JsonNode g : a.path("groups")) {
        for (JsonNode id : g.path("entryIds")) {
          EntryEntity e = byId.get(id.asText());
          Map<String, Object> r = new LinkedHashMap<>();
          r.put("entry_id", id.asText());
          r.put("title", e == null ? "(removed entry)" : nz(e.getTitle()));
          r.put("entrant_name", e == null ? "" : nz(e.getCreatorName()));
          r.put("division", e == null ? "" : nz(e.getDivision()));
          r.put("score", a.path("scores").path(id.asText()).asDouble());
          r.put("rank", g.path("rank").asInt());
          r.put("state", g.path("state").asText());
          r.put("judge_average", calc.path("inputs").path("judge_average").path(id.asText()).isNumber()
              ? calc.path("inputs").path("judge_average").path(id.asText()).asDouble() : null);
          r.put("votes", calc.path("inputs").path("votes").path(id.asText()).asLong());
          r.put("winner", false);
          rows.add(r);
        }
      }
      List<Map<String, Object>> ties = new ArrayList<>();
      for (JsonNode g : a.path("groups")) {
        if (g.path("steps").size() == 0 && !ResultsEngine.PENDING.equals(g.path("state").asText())
            && !ResultsEngine.JOINT.equals(g.path("state").asText())) continue;
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("place", g.path("rank").asInt());
        t.put("state", g.path("state").asText());
        t.put("entry_ids", g.path("entryIds"));
        t.put("steps", g.path("steps"));
        ties.add(t);
      }
      for (JsonNode w : a.path("winners")) {
        rows.stream().filter(r -> r.get("entry_id").equals(w.path("entryId").asText()))
            .forEach(r -> r.put("winner", true));
      }
      award.put("rows", rows);
      award.put("ties", ties);
      award.put("winners", a.path("winners"));
      awards.add(award);
    }

    List<Map<String, Object>> resolutions = new ArrayList<>();
    for (TieResolutionEntity t : results.resolutionsFor(challengeId, s.getResultVersion())) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", t.getId());
      m.put("award_key", t.getAwardKey());
      m.put("place", t.getPlace());
      m.put("entry_ids", results.entryIds(t));
      m.put("method", t.getMethod());
      m.put("status", results.effective(t));
      m.put("winner_entry_id", t.getWinnerEntryId());
      m.put("reason", t.getReason());
      m.put("evidence", t.getEvidence());
      m.put("opened_by", t.getOpenedBy());
      m.put("proposed_by", t.getProposedBy());
      m.put("approved_by", t.getApprovedBy());
      m.put("round_ends_at", t.getRoundEndsAt());
      m.put("can_decide", "proposed".equals(t.getStatus()) && !actor.equalsIgnoreCase(nz(t.getProposedBy())));
      if ("additional_voting".equals(t.getMethod())) {
        Map<String, Long> counts = new HashMap<>();
        tieVotes.findFor(t.getId()).forEach(v -> counts.merge(v.getEntryId(), 1L, Long::sum));
        m.put("tie_votes", counts);
      }
      resolutions.add(m);
    }

    List<Map<String, Object>> recorded = new ArrayList<>();
    for (ChallengeWinnerEntity w : results.winnersFor(challengeId, s.getResultVersion())) {
      EntryEntity e = byId.get(w.getEntryId());
      recorded.add(Map.of("award_key", w.getAwardKey(), "place", w.getPlace(), "joint_index", w.getJointIndex(),
          "entry_id", w.getEntryId(), "title", e == null ? "" : nz(e.getTitle()),
          "entrant_name", e == null ? "" : nz(e.getCreatorName()), "score", w.getScore() == null ? 0 : w.getScore()));
    }

    List<Map<String, Object>> auditRows = new ArrayList<>();
    for (ResultAuditEntity a : results.auditFor(challengeId)) {
      if (auditRows.size() >= 100) break;
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("at", a.getAt());
      m.put("actor", a.getActor());
      m.put("action", a.getAction());
      m.put("reason", a.getReason());
      m.put("version", a.getResultVersion());
      m.put("detail", results.parse(a.getDetail()));
      auditRows.add(m);
    }

    CompetitionRules rules = results.rules(challengeId);
    String status = s.getStatus();
    Map<String, Object> can = new LinkedHashMap<>();
    can.put("calculate", Set.of("draft", "provisional", "tie_break_pending", "calculating").contains(status));
    can.put("submit", "provisional".equals(status) && calc.path("blockers").size() == 0);
    can.put("approve", "awaiting_approval".equals(status) && !actor.equalsIgnoreCase(nz(s.getSubmittedBy())));
    can.put("reject", "awaiting_approval".equals(status));
    can.put("publish", "finalized".equals(status));
    can.put("correct", Set.of("finalized", "published").contains(status));
    can.put("amend_rules", "draft".equals(status) && s.getResultVersion() == 1 && c.path("rules_locked").asBoolean(false));

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("challenge", Map.of("id", challengeId, "title", c.path("title").asText(""),
        "status", c.path("status").asText(""), "judge_weight", c.path("judge_weight").asDouble(),
        "public_weight", c.path("public_weight").asDouble()));
    out.put("status", status);
    out.put("status_label", ResultsService.label(status));
    out.put("result_version", s.getResultVersion());
    out.put("rules_version", c.path("rules_version").asInt(0));
    out.put("rules", rules.toJson(mapper));
    out.put("rules_text", rules.describe());
    out.put("calculated_at", s.getCalculatedAt());
    out.put("submitted_by", s.getSubmittedBy());
    out.put("approved_by", s.getApprovedBy());
    out.put("published_at", s.getPublishedAt());
    out.put("blockers", calc.path("blockers"));
    out.put("awards", awards);
    out.put("resolutions", resolutions);
    out.put("winners", recorded);
    out.put("audit", auditRows);
    out.put("can", can);
    out.put("tie_methods", Map.of("unresolved", rules.unresolvedTieMethod(), "joint_allowed", rules.jointWinnersAllowed()));
    return out;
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

  private static String nz(String s) {
    return s == null ? "" : s;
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
