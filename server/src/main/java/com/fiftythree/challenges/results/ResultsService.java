package com.fiftythree.challenges.results;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.JudgingPanelEntity;
import com.fiftythree.challenges.entity.JudgingPanelRepository;
import com.fiftythree.challenges.entity.ScoreEntity;
import com.fiftythree.challenges.entity.ScoreRepository;
import com.fiftythree.challenges.judging.local.JudgingRound;
import com.fiftythree.challenges.judging.local.JudgingStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The results lifecycle of a challenge:
 *
 * <pre>
 *   draft → calculating → provisional → tie_break_pending → awaiting_approval
 *         → finalized → published
 * </pre>
 *
 * <ul>
 *   <li><b>Calculate</b>: {@link ResultsEngine} on the current scores and
 *       votes; the full calculation (every original score and each tie-break
 *       step) goes into the audit trail.
 *   <li><b>Submit</b> (one admin) and <b>approve</b> (a different admin): the
 *       approval recalculates and refuses if anything changed since
 *       submission; it then writes the winner records.
 *   <li><b>Publish</b>: winners become public (entry winner badges) and the
 *       results lock. A later change is a <b>correction</b>: a new result
 *       version with a stated reason, approved again by two admins.
 *   <li><b>Ties</b>: settled only as the published rules say: a tie-break
 *       judging round, a tie-break public vote, joint winners, or a manual
 *       decision proposed with a reason and evidence and approved by a
 *       different admin.
 * </ul>
 *
 * Every write is checked against the row's version, so two admins acting at
 * once cannot both succeed; the second is told to reload.
 */
@Service
public class ResultsService {

  private org.springframework.beans.factory.ObjectProvider<com.fiftythree.challenges.readiness.StageGateGuard> readinessGuard;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setReadinessGuard(
      org.springframework.beans.factory.ObjectProvider<com.fiftythree.challenges.readiness.StageGateGuard> g) {
    this.readinessGuard = g;
  }

  private com.fiftythree.challenges.readiness.StageGateGuard readinessGuard() {
    return readinessGuard == null ? null : readinessGuard.getIfAvailable();
  }

  private static final Logger log = LoggerFactory.getLogger(ResultsService.class);
  static final int MIN_REASON = 20;
  static final int MIN_EVIDENCE = 10;

  private final ChallengeResultRepository results;
  private final ChallengeWinnerRepository winners;
  private final TieResolutionRepository resolutions;
  private final TieBreakVoteRepository tieVotes;
  private final ResultAuditRepository audit;
  private final RulesVersionRepository rulesVersions;
  private final ChallengeCatalog catalog;
  private final JudgingStore judging;
  private final JudgingPanelRepository panels;
  private final ScoreRepository scores;
  private final EntryQueryRepository entries;
  private final ObjectMapper mapper;

  public ResultsService(ChallengeResultRepository results, ChallengeWinnerRepository winners,
      TieResolutionRepository resolutions, TieBreakVoteRepository tieVotes, ResultAuditRepository audit,
      RulesVersionRepository rulesVersions, ChallengeCatalog catalog, JudgingStore judging,
      JudgingPanelRepository panels, ScoreRepository scores, EntryQueryRepository entries, ObjectMapper mapper) {
    this.results = results;
    this.winners = winners;
    this.resolutions = resolutions;
    this.tieVotes = tieVotes;
    this.audit = audit;
    this.rulesVersions = rulesVersions;
    this.catalog = catalog;
    this.judging = judging;
    this.panels = panels;
    this.scores = scores;
    this.entries = entries;
    this.mapper = mapper;
  }

  // ─────────────────────────────── state ───────────────────────────────────

  public ChallengeResultEntity state(String challengeId) {
    return results.findById(challengeId).orElseGet(() -> {
      ChallengeResultEntity r = new ChallengeResultEntity();
      r.setChallengeId(challengeId);
      r.setStatus("draft");
      r.setResultVersion(1);
      r.setRulesVersion(0);
      r.setUpdatedDate(Instant.now());
      return r;
    });
  }

  public CompetitionRules rules(String challengeId) {
    JsonNode c = catalog.get(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    return CompetitionRules.from(c.path("results_rules"));
  }

  // ─────────────────────────────── inputs ──────────────────────────────────

  /** Everything the engine needs, read from this site's tables. */
  ResultsEngine.Inputs inputs(String challengeId, ChallengeResultEntity state) {
    JsonNode c = catalog.get(challengeId).orElseThrow();
    JudgingRound round = judging.round(challengeId);
    List<ResultsEngine.EntryInfo> list = new ArrayList<>();
    Map<String, Double> judgeAvg = new HashMap<>();
    Map<String, Map<String, Double>> criteria = new HashMap<>();
    Map<String, Long> votes = new HashMap<>();
    for (EntryEntity e : round.entries()) {
      list.add(new ResultsEngine.EntryInfo(e.getId(), e.getTitle(), nz(e.getDivision()).toLowerCase(),
          e.getSubmittedAt() != null ? e.getSubmittedAt() : e.getCreatedDate()));
      Double avg = round.judgeAverage(e.getId());
      if (avg != null) judgeAvg.put(e.getId(), avg);
      Map<String, Double> perCriterion = new LinkedHashMap<>();
      var mine = round.scoresFor(e.getId()).values();
      for (String k : JudgingStore.CRITERIA) {
        perCriterion.put(k, mine.stream().mapToDouble(s -> round.criteria(s).get(k)).average().orElse(-1));
      }
      criteria.put(e.getId(), perCriterion);
      votes.put(e.getId(), round.votes(e.getId()));
    }
    List<ResultsEngine.Resolution> rs = new ArrayList<>();
    for (TieResolutionEntity t : resolutions.findFor(challengeId, state.getResultVersion())) {
      rs.add(new ResultsEngine.Resolution(t.getId(), t.getAwardKey(), t.getPlace(),
          new LinkedHashSet<>(entryIds(t)), t.getMethod(),
          effectiveStatus(t), roundScores(t), t.getWinnerEntryId()));
    }
    return new ResultsEngine.Inputs(list, judgeAvg, criteria, votes,
        c.path("judge_weight").asDouble(70), c.path("public_weight").asDouble(30), rs);
  }

  /** A judging or voting round counts once it is complete. */
  private String effectiveStatus(TieResolutionEntity t) {
    if ("open".equals(t.getStatus())) {
      if ("additional_voting".equals(t.getMethod()) && t.getRoundEndsAt() != null
          && !Instant.now().isBefore(t.getRoundEndsAt())) {
        return "completed";
      }
      if ("additional_judging".equals(t.getMethod()) && judgingRoundComplete(t)) {
        return "completed";
      }
    }
    return t.getStatus();
  }

  private Map<String, Double> roundScores(TieResolutionEntity t) {
    Map<String, Double> out = new HashMap<>();
    if ("additional_voting".equals(t.getMethod())) {
      for (TieBreakVoteEntity v : tieVotes.findFor(t.getId())) out.merge(v.getEntryId(), 1d, Double::sum);
    } else if ("additional_judging".equals(t.getMethod())) {
      JudgingPanelEntity p = tieBreakPanel(t);
      Map<String, List<Double>> totals = new HashMap<>();
      for (ScoreEntity s : scores.findAll()) {
        if (p.getId().equals(s.getPanelId()) && "submitted".equals(s.getStatus())) {
          totals.computeIfAbsent(s.getEntryId(), k -> new ArrayList<>()).add(total(s));
        }
      }
      totals.forEach((k, v) -> out.put(k, v.stream().mapToDouble(Double::doubleValue).average().orElse(0)));
    }
    return out;
  }

  /** Every accepted judge has scored every tied entry in the tie-break round. */
  boolean judgingRoundComplete(TieResolutionEntity t) {
    JudgingPanelEntity p = tieBreakPanel(t);
    var judges = judging.accepted(t.getChallengeId());
    if (judges.isEmpty()) return false;
    Set<String> done = new java.util.HashSet<>();
    for (ScoreEntity s : scores.findAll()) {
      if (p.getId().equals(s.getPanelId()) && "submitted".equals(s.getStatus())) {
        done.add(s.getJudgeProfileId() + "|" + s.getEntryId());
      }
    }
    for (var a : judges) {
      for (String e : entryIds(t)) {
        if (!done.contains(a.getJudgeProfileId() + "|" + e)) return false;
      }
    }
    return true;
  }

  private double total(ScoreEntity s) {
    try {
      JsonNode n = mapper.readTree(s.getScores() == null ? "{}" : s.getScores());
      double t = 0;
      for (String k : JudgingStore.CRITERIA) t += n.path(k).asDouble(0);
      return t;
    } catch (Exception e) {
      return 0;
    }
  }

  /** A live calculation, stored nowhere: for screens showing current standings. */
  public List<ResultsEngine.AwardResult> preview(String challengeId) {
    ChallengeResultEntity s = state(challengeId);
    return ResultsEngine.calculate(rules(challengeId), inputs(challengeId, s));
  }

  // ─────────────────────────────── calculate ───────────────────────────────

  /** What blocks results from going for approval, in words. */
  List<String> blockers(String challengeId, CompetitionRules rules, ResultsEngine.Inputs in) {
    List<String> out = new ArrayList<>();
    JsonNode c = catalog.get(challengeId).orElseThrow();
    String status = c.path("status").asText("");
    String votingEnds = c.path("voting_end_date").asText("");
    boolean votingOver = "completed".equals(status) || "judging".equals(status)
        || (!votingEnds.isEmpty() && !"null".equals(votingEnds) && Instant.parse(votingEnds).isBefore(Instant.now()));
    if (!votingOver) out.add("Voting has not closed yet.");
    boolean needsJudges = rules.awards().stream().anyMatch(a -> !"public".equals(a.basis()));
    if (needsJudges) {
      JudgingRound round = judging.round(challengeId);
      int judges = round.accepted().size();
      if (judges == 0 && c.path("judge_weight").asDouble(70) > 0) {
        out.add("No judge has accepted a place on the panel.");
      } else {
        int missing = 0;
        for (EntryEntity e : round.entries()) missing += Math.max(0, judges - round.scoresFor(e.getId()).size());
        if (missing > 0) out.add("Judging is incomplete: " + missing + " score(s) still to come.");
      }
    }
    return out;
  }

  ObjectNode calculationJson(String challengeId, CompetitionRules rules, ResultsEngine.Inputs in,
      List<ResultsEngine.AwardResult> awards, List<String> blockers) {
    ObjectNode o = mapper.createObjectNode();
    o.set("rules", rules.toJson(mapper));
    ArrayNode a = o.putArray("awards");
    for (ResultsEngine.AwardResult r : awards) a.add(mapper.valueToTree(r));
    o.set("blockers", mapper.valueToTree(blockers));
    ObjectNode inputs = o.putObject("inputs");
    inputs.put("judge_weight", in.judgeWeight());
    inputs.put("public_weight", in.publicWeight());
    inputs.set("judge_average", mapper.valueToTree(new java.util.TreeMap<>(in.judgeAverage())));
    inputs.set("criterion_average", mapper.valueToTree(new java.util.TreeMap<>(in.criterionAverage())));
    inputs.set("votes", mapper.valueToTree(new java.util.TreeMap<>(in.votes())));
    inputs.set("eligible_entries", mapper.valueToTree(in.entries().stream().map(ResultsEngine.EntryInfo::id).sorted().toList()));
    inputs.set("resolutions", mapper.valueToTree(in.resolutions()));
    return o;
  }

  static String hash(JsonNode calc) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(calc.toString().getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** Recalculates the provisional results. Not once they are awaiting approval or later. */
  @Transactional
  public ChallengeResultEntity calculate(String challengeId, String actor) {
    ChallengeResultEntity s = state(challengeId);
    if (Set.of("awaiting_approval", "finalized", "published").contains(s.getStatus())) {
      throw new IllegalArgumentException("Results are " + label(s.getStatus())
          + ". Reject the submission or start a correction before recalculating.");
    }
    String before = s.getStatus();
    s.setStatus("calculating");
    s.setUpdatedDate(Instant.now());
    s = results.saveAndFlush(s);

    CompetitionRules rules = rules(challengeId);
    ResultsEngine.Inputs in = inputs(challengeId, s);
    List<ResultsEngine.AwardResult> awards = ResultsEngine.calculate(rules, in);
    List<String> blockers = blockers(challengeId, rules, in);
    ObjectNode calc = calculationJson(challengeId, rules, in, awards, blockers);
    boolean pending = awards.stream().anyMatch(a -> ResultsEngine.PENDING.equals(a.status()));
    s.setStatus(pending ? "tie_break_pending" : "provisional");
    s.setCalculation(calc.toString());
    s.setCalculationHash(hash(calc));
    s.setCalculatedAt(Instant.now());
    s.setRulesVersion(currentRulesVersion(challengeId));
    s.setUpdatedDate(Instant.now());
    s = results.saveAndFlush(s);
    record(challengeId, s.getResultVersion(), actor, "calculate", null, calc,
        "from " + before + " to " + s.getStatus());
    return s;
  }

  /** One admin sends results for approval. Ties must be settled and nothing may block. */
  @Transactional
  public ChallengeResultEntity submit(String challengeId, String actor) {
    ChallengeResultEntity s = calculate(challengeId, actor);
    if (!"provisional".equals(s.getStatus())) {
      throw new IllegalArgumentException("Settle the tie(s) before sending results for approval.");
    }
    JsonNode calc = parse(s.getCalculation());
    if (calc.path("blockers").size() > 0) {
      throw new IllegalArgumentException("Not ready: " + String.join(" ", strings(calc.path("blockers"))));
    }
    s.setStatus("awaiting_approval");
    s.setSubmittedBy(actor);
    s.setSubmittedAt(Instant.now());
    s.setApprovedBy(null);
    s.setApprovedAt(null);
    s.setUpdatedDate(Instant.now());
    s = results.saveAndFlush(s);
    record(challengeId, s.getResultVersion(), actor, "submit", null, null, null);
    return s;
  }

  /**
   * The system sends results for approval by itself as soon as they are
   * complete: voting closed, every judge score in, no tie left open. It does
   * so once per result version — if an admin rejects them, they wait for an
   * admin to send them again. Any admin can then approve them (the submitter
   * is "system", so the second-person rule is met). Returns true if it sent them.
   */
  @Transactional
  public boolean autoSubmit(String challengeId, String actor) {
    ChallengeResultEntity s = state(challengeId);
    if (!Set.of("draft", "provisional", "tie_break_pending").contains(nz(s.getStatus()))
        || !nz(s.getSubmittedBy()).isEmpty()) {
      return false;
    }
    CompetitionRules rules = rules(challengeId);
    ResultsEngine.Inputs in = inputs(challengeId, s);
    List<ResultsEngine.AwardResult> awards = ResultsEngine.calculate(rules, in);
    if (awards.stream().anyMatch(a -> ResultsEngine.PENDING.equals(a.status()))
        || !blockers(challengeId, rules, in).isEmpty()) {
      return false;
    }
    submit(challengeId, actor);
    return true;
  }

  /**
   * A second admin approves: the results are recalculated, must match what
   * was submitted exactly, and the winner records are written.
   */
  @Transactional
  public ChallengeResultEntity approve(String challengeId, String actor) {
    ChallengeResultEntity s = state(challengeId);
    if (!"awaiting_approval".equals(s.getStatus())) {
      throw new IllegalArgumentException("There is nothing awaiting approval.");
    }
    if (actor.equalsIgnoreCase(nz(s.getSubmittedBy()))) {
      throw new IllegalArgumentException("Results must be approved by a different administrator than the one who submitted them.");
    }
    CompetitionRules rules = rules(challengeId);
    ResultsEngine.Inputs in = inputs(challengeId, s);
    List<ResultsEngine.AwardResult> awards = ResultsEngine.calculate(rules, in);
    ObjectNode fresh = calculationJson(challengeId, rules, in, awards, blockers(challengeId, rules, in));
    if (!hash(fresh).equals(s.getCalculationHash())) {
      s.setStatus("provisional");
      s.setUpdatedDate(Instant.now());
      results.saveAndFlush(s);
      record(challengeId, s.getResultVersion(), actor, "approval_refused", "Scores or votes changed since submission",
          fresh, null);
      throw new IllegalArgumentException("Scores or votes changed after the results were submitted. "
          + "They are back to provisional: recalculate and submit again.");
    }
    if (!winners.findFor(challengeId, s.getResultVersion()).isEmpty()) {
      throw new IllegalArgumentException("Winners for this result version are already recorded.");
    }
    Instant now = Instant.now();
    List<ChallengeWinnerEntity> rows = new ArrayList<>();
    for (ResultsEngine.AwardResult a : awards) {
      if (ResultsEngine.PENDING.equals(a.status())) {
        throw new IllegalArgumentException("A tie is unresolved; results cannot be approved.");
      }
      for (ResultsEngine.Winner w : a.winners()) {
        if (w.place() < 1 || w.place() > a.places()) {
          throw new IllegalStateException("A winner falls outside the award's places.");
        }
        ChallengeWinnerEntity r = new ChallengeWinnerEntity();
        r.setId(newId());
        r.setChallengeId(challengeId);
        r.setAwardKey(a.key());
        r.setResultVersion(s.getResultVersion());
        r.setEntryId(w.entryId());
        r.setPlace(w.place());
        r.setJointIndex(w.jointIndex());
        r.setMaxPlaces(a.places());
        r.setScore(w.score());
        r.setBasis(a.basis());
        r.setCreatedDate(now);
        rows.add(r);
      }
    }
    winners.saveAllAndFlush(rows);
    s.setStatus("finalized");
    s.setApprovedBy(actor);
    s.setApprovedAt(now);
    s.setUpdatedDate(now);
    s = results.saveAndFlush(s);
    record(challengeId, s.getResultVersion(), actor, "approve", null,
        mapper.valueToTree(rows.stream().map(r -> Map.of("award", r.getAwardKey(), "place", r.getPlace(),
            "entry_id", r.getEntryId(), "joint_index", r.getJointIndex(), "score", r.getScore())).toList()), null);
    return s;
  }

  @Transactional
  public ChallengeResultEntity reject(String challengeId, String actor, String reason) {
    ChallengeResultEntity s = state(challengeId);
    if (!"awaiting_approval".equals(s.getStatus())) throw new IllegalArgumentException("There is nothing awaiting approval.");
    requireReason(reason);
    s.setStatus("provisional");
    s.setUpdatedDate(Instant.now());
    s = results.saveAndFlush(s);
    record(challengeId, s.getResultVersion(), actor, "reject", reason, null, null);
    return s;
  }

  /** Makes finalized results public: winner badges on entries, results locked. */
  @Transactional
  public ChallengeResultEntity publish(String challengeId, String actor) {
    ChallengeResultEntity s = state(challengeId);
    if (!"finalized".equals(s.getStatus())) throw new IllegalArgumentException("Only finalized results can be published.");
    // Readiness: the Results stage's critical requirements, rechecked now.
    var guard = readinessGuard();
    if (guard != null) guard.beforeResultsPublish(challengeId, actor);
    // A grand final needs the scrutineer's sign-off of this result version.
    JsonNode ch = catalog.get(challengeId).orElseThrow();
    if ("grand_final".equals(ch.path("stage").asText())) {
      JsonNode scrut = judging.extra("scrutineer", challengeId);
      if (!scrut.path("signed_off").asBoolean(false) || scrut.path("result_version").asInt(0) != s.getResultVersion()) {
        throw new IllegalArgumentException("A grand final's results need the scrutineer's sign-off (Judge scoring > Scrutineer) before publication.");
      }
    }
    Set<String> won = new LinkedHashSet<>();
    for (ChallengeWinnerEntity w : winners.findFor(challengeId, s.getResultVersion())) won.add(w.getEntryId());
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) {
      boolean winner = won.contains(e.getId());
      if (!Boolean.valueOf(winner).equals(Boolean.TRUE.equals(e.getIsWinner()))) {
        e.setIsWinner(winner);
        entries.save(e);
      }
    }
    JudgingPanelEntity panel = judging.roundPanel(challengeId);
    panel.setResultsLocked(true);
    panel.setResultsLockedAt(Instant.now());
    panels.save(panel);
    s.setStatus("published");
    s.setPublishedBy(actor);
    s.setPublishedAt(Instant.now());
    s.setUpdatedDate(Instant.now());
    s = results.saveAndFlush(s);
    record(challengeId, s.getResultVersion(), actor, "publish", null, null, null);
    // Published results finish the challenge, and everyone hears about them.
    try {
      catalog.finishWithResults(challengeId, actor);
    } catch (RuntimeException e) {
      log.warn("Challenge {} not moved to Finished after publishing: {}", challengeId, e.toString());
    }
    if (announcer != null) {
      try {
        announcer.announce(challengeId, s.getResultVersion());
      } catch (RuntimeException e) {
        log.warn("Results of {} published but not announced: {}", challengeId, e.toString());
      }
    }
    return s;
  }

  /** The account that approves and publishes an automatic challenge's results. */
  public static final String AUTOMATION = "automation";

  private ResultsAnnouncer announcer;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setAnnouncer(ResultsAnnouncer announcer) {
    this.announcer = announcer;
  }

  /**
   * An automatic challenge finishes by itself: once the system has sent the
   * complete results for approval (every judge score in, no tie open), it
   * approves and publishes them. That records the winners, moves the
   * challenge to Finished and emails everyone. Anything the publication
   * refuses (a grand final's scrutineer sign-off) leaves them finalized for
   * an admin. Returns true when the results were published.
   */
  public boolean autoFinish(String challengeId, String submitter) {
    ChallengeResultEntity s = state(challengeId);
    if ("awaiting_approval".equals(s.getStatus()) && submitter.equalsIgnoreCase(nz(s.getSubmittedBy()))) {
      approve(challengeId, AUTOMATION);
      s = state(challengeId);
    }
    if (!"finalized".equals(s.getStatus()) || !AUTOMATION.equals(nz(s.getApprovedBy()))) return false;
    try {
      publish(challengeId, AUTOMATION);
      return true;
    } catch (IllegalArgumentException e) {
      log.info("Results of {} approved automatically but not published: {}", challengeId, e.getMessage());
      return false;
    }
  }

  /**
   * A correction to finalized or published results: a new result version,
   * winner badges withdrawn until it is approved and published again.
   */
  @Transactional
  public ChallengeResultEntity correct(String challengeId, String actor, String reason) {
    ChallengeResultEntity s = state(challengeId);
    if (!Set.of("finalized", "published").contains(s.getStatus())) {
      throw new IllegalArgumentException("Only finalized or published results are corrected; recalculate instead.");
    }
    requireReason(reason);
    int from = s.getResultVersion();
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) {
      if (Boolean.TRUE.equals(e.getIsWinner())) {
        e.setIsWinner(false);
        entries.save(e);
      }
    }
    JudgingPanelEntity panel = judging.roundPanel(challengeId);
    panel.setResultsLocked(false);
    panels.save(panel);
    s.setResultVersion(from + 1);
    s.setStatus("draft");
    s.setSubmittedBy(null);
    s.setSubmittedAt(null);
    s.setApprovedBy(null);
    s.setApprovedAt(null);
    s.setPublishedBy(null);
    s.setPublishedAt(null);
    s.setUpdatedDate(Instant.now());
    s = results.saveAndFlush(s);
    record(challengeId, s.getResultVersion(), actor, "correction_started", reason, null,
        "result version " + from + " → " + s.getResultVersion());
    return s;
  }

  // ─────────────────────────── score changes ───────────────────────────────

  /**
   * Called before any judge score is saved. Approved (finalized or published)
   * results cannot be changed underneath their approval: a correction must be
   * started first, which withdraws the approval and opens a new version that
   * needs fresh submission and approval.
   */
  public void assertScoresMayChange(String challengeId) {
    String status = state(challengeId).getStatus();
    if ("finalized".equals(status) || "published".equals(status)) {
      throw new IllegalArgumentException("These results are approved, so scores can't change. "
          + "An administrator must start a correction in Results first; it withdraws the approval "
          + "and the corrected results need approving again.");
    }
  }

  /**
   * Called after a judge score is saved. A submission waiting for approval was
   * made on the old scores, so it is withdrawn and must be submitted again.
   */
  @Transactional
  public void scoreChanged(String challengeId, String actor) {
    ChallengeResultEntity s = state(challengeId);
    if (!"awaiting_approval".equals(s.getStatus())) return;
    s.setStatus("provisional");
    s.setSubmittedBy(null);
    s.setSubmittedAt(null);
    s.setUpdatedDate(Instant.now());
    s = results.saveAndFlush(s);
    record(challengeId, s.getResultVersion(), actor, "approval_invalidated",
        "A judge's score changed after the results were submitted", null, null);
  }

  // ─────────────────────────────── ties ────────────────────────────────────

  /** The pending tie groups of the last calculation. */
  List<Map<String, Object>> pendingTies(ChallengeResultEntity s) {
    List<Map<String, Object>> out = new ArrayList<>();
    JsonNode calc = parse(s.getCalculation());
    for (JsonNode a : calc.path("awards")) {
      for (JsonNode g : a.path("groups")) {
        if (ResultsEngine.PENDING.equals(g.path("state").asText())) {
          out.add(Map.of("award_key", a.path("key").asText(), "place", g.path("rank").asInt(),
              "entry_ids", strings(g.path("entryIds"))));
        }
      }
    }
    return out;
  }

  /**
   * Opens the published way of settling a tie: a tie-break judging round, or
   * a tie-break public vote ending at {@code endsAt}. A manual decision is
   * open only when the rules name it, or when a round for the same entries
   * has finished without breaking the tie.
   */
  @Transactional
  public TieResolutionEntity openTieBreak(String challengeId, String awardKey, int place, String method,
      Instant endsAt, String actor) {
    ChallengeResultEntity s = state(challengeId);
    if (!"tie_break_pending".equals(s.getStatus())) throw new IllegalArgumentException("There is no unresolved tie.");
    Map<String, Object> tie = pendingTies(s).stream()
        .filter(t -> awardKey.equals(t.get("award_key")) && place == (Integer) t.get("place")).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("That tie is not pending."));
    CompetitionRules rules = rules(challengeId);
    @SuppressWarnings("unchecked")
    List<String> ids = (List<String>) tie.get("entry_ids");
    boolean priorRoundFailed = resolutions.findFor(challengeId, s.getResultVersion()).stream()
        .anyMatch(r -> r.getAwardKey().equals(awardKey) && r.getPlace() == place
            && new java.util.TreeSet<>(entryIds(r)).equals(new java.util.TreeSet<>(ids))
            && "completed".equals(effectiveStatus(r)));
    boolean allowed = method.equals(rules.unresolvedTieMethod())
        || ("manual_review".equals(method) && priorRoundFailed);
    if (!allowed) {
      throw new IllegalArgumentException("The published rules settle this tie by "
          + rules.unresolvedTieMethod().replace('_', ' ') + ".");
    }
    if (!Set.of("additional_judging", "additional_voting").contains(method)) {
      throw new IllegalArgumentException("Use a manual proposal for a manual decision.");
    }
    boolean openAlready = resolutions.findFor(challengeId, s.getResultVersion()).stream()
        .anyMatch(r -> r.getAwardKey().equals(awardKey) && r.getPlace() == place && "open".equals(effectiveStatus(r)));
    if (openAlready) throw new IllegalArgumentException("A tie-break round for this place is already open.");
    if ("additional_voting".equals(method)) {
      if (endsAt == null || !endsAt.isAfter(Instant.now().plus(Duration.ofHours(1)))) {
        throw new IllegalArgumentException("A tie-break vote must run for at least an hour.");
      }
    }
    TieResolutionEntity t = new TieResolutionEntity();
    t.setId(newId());
    t.setChallengeId(challengeId);
    t.setAwardKey(awardKey);
    t.setResultVersion(s.getResultVersion());
    t.setPlace(place);
    t.setEntryIds(write(ids));
    t.setMethod(method);
    t.setStatus("open");
    t.setOpenedBy(actor);
    t.setOpenedAt(Instant.now());
    t.setRoundEndsAt("additional_voting".equals(method) ? endsAt : null);
    t = resolutions.saveAndFlush(t);
    if ("additional_judging".equals(method)) tieBreakPanel(t);
    record(challengeId, s.getResultVersion(), actor, "tie_round_opened", null,
        mapper.valueToTree(Map.of("award", awardKey, "place", place, "entries", ids, "method", method)), null);
    return t;
  }

  /** An admin proposes which tied entry ranks first, with a reason and evidence. */
  @Transactional
  public TieResolutionEntity proposeManual(String challengeId, String awardKey, int place, String winnerEntryId,
      String reason, String evidence, String actor) {
    ChallengeResultEntity s = state(challengeId);
    if (!"tie_break_pending".equals(s.getStatus())) throw new IllegalArgumentException("There is no unresolved tie.");
    requireReason(reason);
    if (evidence == null || evidence.trim().length() < MIN_EVIDENCE) {
      throw new IllegalArgumentException("Supporting evidence is required (a document, link or detailed record).");
    }
    Map<String, Object> tie = pendingTies(s).stream()
        .filter(t -> awardKey.equals(t.get("award_key")) && place == (Integer) t.get("place")).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("That tie is not pending."));
    @SuppressWarnings("unchecked")
    List<String> ids = (List<String>) tie.get("entry_ids");
    if (!ids.contains(winnerEntryId)) throw new IllegalArgumentException("That entry is not part of the tie.");
    CompetitionRules rules = rules(challengeId);
    boolean priorRoundFailed = resolutions.findFor(challengeId, s.getResultVersion()).stream()
        .anyMatch(r -> r.getAwardKey().equals(awardKey) && r.getPlace() == place
            && !"manual_review".equals(r.getMethod()) && "completed".equals(effectiveStatus(r)));
    if (!"manual_review".equals(rules.unresolvedTieMethod()) && !priorRoundFailed) {
      throw new IllegalArgumentException("The published rules settle this tie by "
          + rules.unresolvedTieMethod().replace('_', ' ') + ", not by a manual decision.");
    }
    boolean exists = resolutions.findFor(challengeId, s.getResultVersion()).stream()
        .anyMatch(r -> "manual_review".equals(r.getMethod()) && r.getAwardKey().equals(awardKey)
            && r.getPlace() == place && Set.of("proposed", "approved").contains(r.getStatus()));
    if (exists) throw new IllegalArgumentException("A manual decision for this tie is already proposed.");
    TieResolutionEntity t = new TieResolutionEntity();
    t.setId(newId());
    t.setChallengeId(challengeId);
    t.setAwardKey(awardKey);
    t.setResultVersion(s.getResultVersion());
    t.setPlace(place);
    t.setEntryIds(write(ids));
    t.setMethod("manual_review");
    t.setStatus("proposed");
    t.setWinnerEntryId(winnerEntryId);
    t.setReason(reason.trim());
    t.setEvidence(evidence.trim());
    t.setOpenedBy(actor);
    t.setOpenedAt(Instant.now());
    t.setProposedBy(actor);
    t.setProposedAt(Instant.now());
    t = resolutions.saveAndFlush(t);
    record(challengeId, s.getResultVersion(), actor, "manual_tie_proposed", reason,
        mapper.valueToTree(Map.of("award", awardKey, "place", place, "entries", ids, "winner", winnerEntryId,
            "evidence", evidence.trim())), null);
    return t;
  }

  /** A different admin approves or rejects a manual decision. */
  @Transactional
  public TieResolutionEntity decideManual(String resolutionId, boolean approve, String reason, String actor) {
    TieResolutionEntity t = resolutions.findById(resolutionId)
        .orElseThrow(() -> new IllegalArgumentException("Proposal not found."));
    if (!"manual_review".equals(t.getMethod()) || !"proposed".equals(t.getStatus())) {
      throw new IllegalArgumentException("This proposal is not awaiting a decision.");
    }
    if (actor.equalsIgnoreCase(nz(t.getProposedBy()))) {
      throw new IllegalArgumentException("A manual decision must be approved by a different administrator.");
    }
    if (!approve) requireReason(reason);
    t.setStatus(approve ? "approved" : "rejected");
    t.setApprovedBy(actor);
    t.setApprovedAt(Instant.now());
    t = resolutions.saveAndFlush(t);
    record(t.getChallengeId(), t.getResultVersion(), actor, approve ? "manual_tie_approved" : "manual_tie_rejected",
        reason, mapper.valueToTree(Map.of("resolution", t.getId(), "winner", nz(t.getWinnerEntryId()))), null);
    return t;
  }

  /** Open tie-break votes for a challenge, for the public vote page. */
  public List<TieResolutionEntity> openVotes(String challengeId) {
    ChallengeResultEntity s = state(challengeId);
    return resolutions.findFor(challengeId, s.getResultVersion()).stream()
        .filter(t -> "additional_voting".equals(t.getMethod()) && "open".equals(t.getStatus())
            && t.getRoundEndsAt() != null && Instant.now().isBefore(t.getRoundEndsAt()))
        .toList();
  }

  /** One vote per person per tie-break round, for one of the tied entries. */
  @Transactional
  public void castTieVote(String resolutionId, String entryId, String voterEmail) {
    TieResolutionEntity t = resolutions.findById(resolutionId)
        .filter(x -> "additional_voting".equals(x.getMethod()) && "open".equals(x.getStatus()))
        .orElseThrow(() -> new IllegalArgumentException("This tie-break vote is not open."));
    if (t.getRoundEndsAt() == null || !Instant.now().isBefore(t.getRoundEndsAt())) {
      throw new IllegalArgumentException("This tie-break vote has closed.");
    }
    if (!entryIds(t).contains(entryId)) throw new IllegalArgumentException("That entry is not in this tie-break.");
    boolean voted = tieVotes.findFor(resolutionId).stream().anyMatch(v -> voterEmail.equalsIgnoreCase(v.getVoterEmail()));
    if (voted) throw new IllegalArgumentException("You have already voted in this tie-break.");
    TieBreakVoteEntity v = new TieBreakVoteEntity();
    v.setId(newId());
    v.setResolutionId(resolutionId);
    v.setEntryId(entryId);
    v.setVoterEmail(voterEmail.toLowerCase());
    v.setCreatedDate(Instant.now());
    tieVotes.saveAndFlush(v);
  }

  /** The judging panel of a tie-break judging round, created on first use. */
  public JudgingPanelEntity tieBreakPanel(TieResolutionEntity t) {
    ObjectNode x = judging.extra("tiebreak", t.getId());
    String id = x.path("panel_id").asText("");
    if (!id.isEmpty()) {
      Optional<JudgingPanelEntity> p = panels.findById(id);
      if (p.isPresent()) return p.get();
    }
    JudgingPanelEntity main = judging.roundPanel(t.getChallengeId());
    JudgingPanelEntity p = new JudgingPanelEntity();
    p.setId(newId());
    p.setCompetitionId(t.getChallengeId());
    p.setCompetitionTitle("Tie-break: " + nz(main.getCompetitionTitle()));
    p.setCriteria(main.getCriteria());
    p.setScaleMax(main.getScaleMax());
    p.setJudgeProfileIds(main.getJudgeProfileIds());
    p.setStatus("scoring");
    p.setResultsLocked(false);
    p.setCreatedDate(Instant.now());
    p.setUpdatedDate(Instant.now());
    p.setIsSample(false);
    panels.save(p);
    x.put("panel_id", p.getId());
    judging.putExtra("tiebreak", t.getId(), x, "system");
    return p;
  }

  /** Open tie-break judging rounds a judge sits on. */
  public List<TieResolutionEntity> openJudgingRounds(String judgeProfileId) {
    List<TieResolutionEntity> out = new ArrayList<>();
    for (TieResolutionEntity t : resolutions.findAll()) {
      if (!"additional_judging".equals(t.getMethod()) || !"open".equals(t.getStatus())) continue;
      if (state(t.getChallengeId()).getResultVersion() != t.getResultVersion()) continue;
      boolean onPanel = judging.accepted(t.getChallengeId()).stream()
          .anyMatch(a -> judgeProfileId.equals(a.getJudgeProfileId()));
      if (onPanel && !judgingRoundComplete(t)) out.add(t);
    }
    return out;
  }

  public Optional<TieResolutionEntity> resolution(String id) {
    return resolutions.findById(id);
  }

  // ─────────────────────────────── rules ───────────────────────────────────

  public int currentRulesVersion(String challengeId) {
    return rulesVersions.findFor(challengeId).stream().mapToInt(RulesVersionEntity::getVersion).max().orElse(0);
  }

  public List<RulesVersionEntity> rulesHistory(String challengeId) {
    return rulesVersions.findFor(challengeId);
  }

  /**
   * An authorised amendment to locked rules: a new version with a reason.
   * Only before any result has been calculated for the challenge.
   */
  @Transactional
  public int amendRules(String challengeId, JsonNode rulesJson, String reason, String actor) {
    requireReason(reason);
    ChallengeResultEntity s = state(challengeId);
    if (!"draft".equals(s.getStatus()) || s.getResultVersion() > 1) {
      throw new IllegalArgumentException("Rules cannot change once results have been calculated.");
    }
    CompetitionRules rules = CompetitionRules.from(rulesJson);
    int version = catalog.amendRules(challengeId, rules.toJson(mapper), reason, actor);
    record(challengeId, s.getResultVersion(), actor, "rules_amended", reason, rules.toJson(mapper),
        "rules version " + version);
    return version;
  }

  // ─────────────────────────────── views ───────────────────────────────────

  /**
   * Records a competition event that is not itself a results action (voting
   * closed, finalists selected), in the same audit trail the results use, so
   * one history covers the whole competition.
   */
  public void auditEvent(String challengeId, String actor, String action, String reason, JsonNode detail) {
    record(challengeId, state(challengeId).getResultVersion(), actor, action, reason, detail, null);
  }

  /** Every challenge whose results are currently published (a correction un-publishes). */
  public List<ChallengeResultEntity> publishedStates() {
    return results.findByStatus("published");
  }

  public List<ChallengeWinnerEntity> winnersFor(String challengeId, int version) {
    return winners.findFor(challengeId, version);
  }

  public List<TieResolutionEntity> resolutionsFor(String challengeId, int version) {
    return resolutions.findFor(challengeId, version);
  }

  public List<ResultAuditEntity> auditFor(String challengeId) {
    return audit.findFor(challengeId);
  }

  public String effective(TieResolutionEntity t) {
    return effectiveStatus(t);
  }

  public List<String> entryIds(TieResolutionEntity t) {
    try {
      JsonNode n = mapper.readTree(t.getEntryIds());
      return strings(n);
    } catch (Exception e) {
      return List.of();
    }
  }

  public JsonNode parse(String raw) {
    try {
      return raw == null ? mapper.createObjectNode() : mapper.readTree(raw);
    } catch (Exception e) {
      return mapper.createObjectNode();
    }
  }

  public static String label(String status) {
    return switch (status) {
      case "draft" -> "Draft";
      case "calculating" -> "Calculating";
      case "provisional" -> "Provisional results";
      case "tie_break_pending" -> "Tie break pending";
      case "awaiting_approval" -> "Awaiting approval";
      case "finalized" -> "Finalized";
      case "published" -> "Published";
      default -> status;
    };
  }

  // ─────────────────────────────── plumbing ────────────────────────────────

  void record(String challengeId, int version, String actor, String action, String reason, JsonNode detail,
      String note) {
    ResultAuditEntity a = new ResultAuditEntity();
    a.setId(newId());
    a.setChallengeId(challengeId);
    a.setResultVersion(version);
    a.setAt(Instant.now());
    a.setActor(actor == null ? "system" : actor);
    a.setAction(action);
    a.setReason(reason);
    ObjectNode d = mapper.createObjectNode();
    if (detail != null) d.set("data", detail);
    if (note != null) d.put("note", note);
    a.setDetail(d.toString());
    audit.save(a);
    log.info("Results {} on {} (v{}) by {}", action, challengeId, version, actor);
  }

  private static void requireReason(String reason) {
    if (reason == null || reason.trim().length() < MIN_REASON) {
      throw new IllegalArgumentException("Give a reason of at least " + MIN_REASON + " characters.");
    }
  }

  static List<String> strings(JsonNode n) {
    List<String> out = new ArrayList<>();
    if (n != null && n.isArray()) n.forEach(v -> out.add(v.asText()));
    return out;
  }

  private String write(Object v) {
    try {
      return mapper.writeValueAsString(v);
    } catch (Exception e) {
      return "[]";
    }
  }

  static String newId() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 24);
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }

}
