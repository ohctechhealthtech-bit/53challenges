package com.fiftythree.challenges.results;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.JudgingPanelEntity;
import com.fiftythree.challenges.entity.JudgingPanelRepository;
import com.fiftythree.challenges.entity.ScoreRepository;
import com.fiftythree.challenges.judging.local.JudgingStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/** The winner declaration workflow end to end, on in-memory tables. */
class ResultsServiceTest {

  private static final String C = "challenge-1";
  private static final String REASON = "The published rules require this because of X.";
  private final ObjectMapper mapper = new ObjectMapper();

  // in-memory tables
  private final Map<String, ChallengeResultEntity> resultRows = new HashMap<>();
  private final List<ChallengeWinnerEntity> winnerRows = new ArrayList<>();
  private final Map<String, TieResolutionEntity> tieRows = new HashMap<>();
  private final List<ResultAuditEntity> auditRows = new ArrayList<>();
  private final List<EntryEntity> entryRows = new ArrayList<>();
  private final List<TieBreakVoteEntity> voteRows = new ArrayList<>();

  // what the engine sees (replaced per test)
  private ResultsEngine.Inputs inputs;
  private List<String> blockers = List.of();
  private ObjectNode challenge;
  private ResultsService service;

  private static ChallengeResultEntity copy(ChallengeResultEntity s) {
    ChallengeResultEntity c = new ChallengeResultEntity();
    c.setChallengeId(s.getChallengeId());
    c.setStatus(s.getStatus());
    c.setResultVersion(s.getResultVersion());
    c.setRulesVersion(s.getRulesVersion());
    c.setCalculation(s.getCalculation());
    c.setCalculationHash(s.getCalculationHash());
    c.setCalculatedAt(s.getCalculatedAt());
    c.setSubmittedBy(s.getSubmittedBy());
    c.setApprovedBy(s.getApprovedBy());
    c.setPublishedBy(s.getPublishedBy());
    c.setPublishedAt(s.getPublishedAt());
    c.setLockVersion(s.getLockVersion());
    c.setUpdatedDate(s.getUpdatedDate());
    return c;
  }

  @BeforeEach
  void setUp() {
    ChallengeResultRepository results = mock(ChallengeResultRepository.class);
    when(results.findById(anyString())).thenAnswer(i ->
        Optional.ofNullable(resultRows.get(i.<String>getArgument(0))).map(ResultsServiceTest::copy));
    // Optimistic locking, as @Version does: a stale copy cannot be saved.
    when(results.saveAndFlush(any())).thenAnswer(i -> {
      ChallengeResultEntity s = i.getArgument(0);
      ChallengeResultEntity stored = resultRows.get(s.getChallengeId());
      long expected = stored == null ? 0 : stored.getLockVersion();
      long given = s.getLockVersion() == null ? 0 : s.getLockVersion();
      if (stored != null && given != expected) {
        throw new ObjectOptimisticLockingFailureException(ChallengeResultEntity.class, s.getChallengeId());
      }
      s.setLockVersion(given + 1);
      resultRows.put(s.getChallengeId(), copy(s));
      return copy(s);
    });
    ChallengeWinnerRepository winners = mock(ChallengeWinnerRepository.class);
    when(winners.findFor(anyString(), anyInt())).thenAnswer(i -> winnerRows.stream()
        .filter(w -> w.getChallengeId().equals(i.getArgument(0)) && w.getResultVersion() == (int) i.getArgument(1))
        .toList());
    when(winners.saveAllAndFlush(any())).thenAnswer(i -> {
      List<ChallengeWinnerEntity> rows = i.getArgument(0);
      for (ChallengeWinnerEntity r : rows) {
        // The database's unique keys.
        boolean dupEntry = winnerRows.stream().anyMatch(w -> w.getChallengeId().equals(r.getChallengeId())
            && w.getAwardKey().equals(r.getAwardKey()) && w.getResultVersion().equals(r.getResultVersion())
            && w.getEntryId().equals(r.getEntryId()));
        boolean dupPlace = winnerRows.stream().anyMatch(w -> w.getChallengeId().equals(r.getChallengeId())
            && w.getAwardKey().equals(r.getAwardKey()) && w.getResultVersion().equals(r.getResultVersion())
            && w.getPlace().equals(r.getPlace()) && w.getJointIndex().equals(r.getJointIndex()));
        if (dupEntry || dupPlace || r.getPlace() < 1 || r.getPlace() > r.getMaxPlaces()) {
          throw new org.springframework.dao.DataIntegrityViolationException("constraint");
        }
        winnerRows.add(r);
      }
      return rows;
    });
    TieResolutionRepository ties = mock(TieResolutionRepository.class);
    when(ties.findFor(anyString(), anyInt())).thenAnswer(i -> tieRows.values().stream()
        .filter(t -> t.getChallengeId().equals(i.getArgument(0)) && t.getResultVersion() == (int) i.getArgument(1))
        .toList());
    when(ties.findById(anyString())).thenAnswer(i -> Optional.ofNullable(tieRows.get(i.<String>getArgument(0))));
    when(ties.saveAndFlush(any())).thenAnswer(i -> {
      TieResolutionEntity t = i.getArgument(0);
      tieRows.put(t.getId(), t);
      return t;
    });
    ResultAuditRepository audit = mock(ResultAuditRepository.class);
    when(audit.save(any())).thenAnswer(i -> {
      auditRows.add(i.getArgument(0));
      return i.getArgument(0);
    });
    RulesVersionRepository rulesVersions = mock(RulesVersionRepository.class);
    when(rulesVersions.findFor(anyString())).thenReturn(List.of());
    ChallengeCatalog catalog = mock(ChallengeCatalog.class);
    challenge = mapper.createObjectNode().put("id", C).put("title", "T").put("status", "completed")
        .put("judge_weight", 70).put("public_weight", 30);
    when(catalog.get(C)).thenAnswer(i -> Optional.of(challenge));
    JudgingStore judging = mock(JudgingStore.class);
    JudgingPanelEntity panel = new JudgingPanelEntity();
    panel.setId("panel-1");
    when(judging.roundPanel(C)).thenReturn(panel);
    EntryQueryRepository entries = mock(EntryQueryRepository.class);
    when(entries.findByChallengeIdOrderByCreatedDateDesc(C)).thenReturn(entryRows);
    TieBreakVoteRepository tieVotes = mock(TieBreakVoteRepository.class);
    when(tieVotes.findFor(anyString())).thenAnswer(i -> voteRows.stream()
        .filter(v -> v.getResolutionId().equals(i.getArgument(0))).toList());
    when(tieVotes.saveAndFlush(any())).thenAnswer(i -> {
      voteRows.add(i.getArgument(0));
      return i.getArgument(0);
    });
    service = new ResultsService(results, winners, ties, tieVotes, audit,
        rulesVersions, catalog, judging, mock(JudgingPanelRepository.class), mock(ScoreRepository.class),
        entries, mapper) {
      @Override
      ResultsEngine.Inputs inputs(String challengeId, ChallengeResultEntity state) {
        // Resolutions come from the in-memory table, like the real service.
        List<ResultsEngine.Resolution> rs = new ArrayList<>(inputs.resolutions());
        for (TieResolutionEntity t : tieRows.values()) {
          Map<String, Double> counts = new HashMap<>();
          voteRows.stream().filter(v -> v.getResolutionId().equals(t.getId()))
              .forEach(v -> counts.merge(v.getEntryId(), 1d, Double::sum));
          rs.add(new ResultsEngine.Resolution(t.getId(), t.getAwardKey(), t.getPlace(),
              new java.util.HashSet<>(entryIds(t)), t.getMethod(), effective(t), counts, t.getWinnerEntryId()));
        }
        return new ResultsEngine.Inputs(inputs.entries(), inputs.judgeAverage(), inputs.criterionAverage(),
            inputs.votes(), 70, 30, rs);
      }

      @Override
      List<String> blockers(String challengeId, CompetitionRules rules, ResultsEngine.Inputs in) {
        return blockers;
      }
    };
    for (String id : List.of("a", "b", "c")) {
      EntryEntity e = new EntryEntity();
      e.setId(id);
      e.setChallengeId(C);
      entryRows.add(e);
    }
  }

  private void scores(double a, double b, double c) {
    List<ResultsEngine.EntryInfo> list = List.of(
        new ResultsEngine.EntryInfo("a", "A", "adults", Instant.parse("2026-11-01T00:00:00Z")),
        new ResultsEngine.EntryInfo("b", "B", "adults", Instant.parse("2026-11-01T00:00:01Z")),
        new ResultsEngine.EntryInfo("c", "C", "adults", Instant.parse("2026-11-01T00:00:02Z")));
    inputs = new ResultsEngine.Inputs(list, Map.of("a", a, "b", b, "c", c), Map.of(),
        Map.of("a", 5L, "b", 1L, "c", 0L), 70, 30, List.of());
  }

  private void rules(String unresolved, boolean joint) {
    challenge.set("results_rules", mapper.valueToTree(Map.of(
        "awards", List.of(Map.of("key", "official", "label", "Winner", "basis", "judges", "places", 1)),
        "tie_break_primary", "none", "tie_break_secondary", "none",
        "joint_winners_allowed", joint, "unresolved_tie_method", unresolved)));
  }

  @Test
  void theWholeLifecycleWithTwoAdmins() {
    rules("manual_review", false);
    scores(90, 80, 70);
    assertEquals("provisional", service.calculate(C, "ann@x").getStatus());
    assertEquals("awaiting_approval", service.submit(C, "ann@x").getStatus());
    assertThrows(IllegalArgumentException.class, () -> service.approve(C, "ann@x"),
        "the submitter cannot approve their own results");
    assertEquals("finalized", service.approve(C, "bob@x").getStatus());
    assertEquals(1, winnerRows.size());
    assertEquals("a", winnerRows.get(0).getEntryId());
    assertEquals("published", service.publish(C, "ann@x").getStatus());
    assertTrue(entryRows.stream().filter(e -> "a".equals(e.getId())).allMatch(e -> Boolean.TRUE.equals(e.getIsWinner())));
    assertFalse(entryRows.stream().filter(e -> !"a".equals(e.getId())).anyMatch(e -> Boolean.TRUE.equals(e.getIsWinner())));
    // Published results are locked.
    assertThrows(IllegalArgumentException.class, () -> service.calculate(C, "ann@x"));
    // Every step is in the audit trail, with the original scores in the calculation.
    List<String> actions = auditRows.stream().map(ResultAuditEntity::getAction).toList();
    assertTrue(actions.containsAll(List.of("calculate", "submit", "approve", "publish")));
    assertTrue(auditRows.get(0).getDetail().contains("judge_average"));
  }

  @Test
  void aTieBlocksSubmissionAndNamesNoWinnerUntilSettledByTheRules() {
    rules("manual_review", false);
    scores(80, 80, 70);
    assertEquals("tie_break_pending", service.calculate(C, "ann@x").getStatus());
    assertThrows(IllegalArgumentException.class, () -> service.submit(C, "ann@x"));
    // Manual decisions need a reason and evidence.
    assertThrows(IllegalArgumentException.class, () -> service.proposeManual(C, "official", 1, "b", "short", "evidence doc", "ann@x"));
    assertThrows(IllegalArgumentException.class, () -> service.proposeManual(C, "official", 1, "b", REASON, "", "ann@x"));
    // Not an entry in the tie.
    assertThrows(IllegalArgumentException.class, () -> service.proposeManual(C, "official", 1, "c", REASON, "Minutes of review", "ann@x"));
    TieResolutionEntity t = service.proposeManual(C, "official", 1, "b", REASON, "Minutes of review meeting 3 Dec", "ann@x");
    // Proposed only: still pending.
    assertEquals("tie_break_pending", service.calculate(C, "ann@x").getStatus());
    assertThrows(IllegalArgumentException.class, () -> service.decideManual(t.getId(), true, null, "ann@x"),
        "the proposer cannot approve their own decision");
    service.decideManual(t.getId(), true, null, "bob@x");
    assertEquals("provisional", service.calculate(C, "ann@x").getStatus());
    service.submit(C, "ann@x");
    service.approve(C, "bob@x");
    assertEquals("b", winnerRows.get(0).getEntryId());
  }

  @Test
  void anAdminCannotPickAWinnerOutsideThePublishedMethod() {
    rules("additional_judging", false);
    scores(80, 80, 70);
    service.calculate(C, "ann@x");
    assertThrows(IllegalArgumentException.class,
        () -> service.proposeManual(C, "official", 1, "a", REASON, "Some evidence here", "ann@x"));
    assertThrows(IllegalArgumentException.class,
        () -> service.openTieBreak(C, "official", 1, "additional_voting", Instant.now().plusSeconds(7200), "ann@x"));
  }

  @Test
  void jointWinnersAreRecordedForTheSamePlace() {
    rules("joint_winners", true);
    scores(80, 80, 70);
    assertEquals("provisional", service.calculate(C, "ann@x").getStatus());
    service.submit(C, "ann@x");
    service.approve(C, "bob@x");
    assertEquals(2, winnerRows.size());
    assertTrue(winnerRows.stream().allMatch(w -> w.getPlace() == 1));
  }

  @Test
  void approvalIsRefusedWhenScoresChangedAfterSubmission() {
    rules("manual_review", false);
    scores(90, 80, 70);
    service.calculate(C, "ann@x");
    service.submit(C, "ann@x");
    scores(70, 95, 70); // a late score change
    assertThrows(IllegalArgumentException.class, () -> service.approve(C, "bob@x"));
    assertEquals("provisional", resultRows.get(C).getStatus());
    assertTrue(winnerRows.isEmpty());
  }

  @Test
  void theSystemSendsCompleteResultsOnceAndAnyOneAdminApproves() {
    rules("manual_review", false);
    scores(90, 80, 70);
    // Judging not finished: nothing is sent.
    blockers = List.of("Judging is incomplete: 2 score(s) still to come.");
    assertFalse(service.autoSubmit(C, "system"));
    blockers = List.of();
    assertTrue(service.autoSubmit(C, "system"));
    assertEquals("awaiting_approval", service.state(C).getStatus());
    assertFalse(service.autoSubmit(C, "system"), "sent once only");
    // Sent back by an admin: the system does not send it again by itself.
    service.reject(C, "ann@x", REASON);
    assertFalse(service.autoSubmit(C, "system"));
    service.submit(C, "bob@x");
    assertEquals("finalized", service.approve(C, "ann@x").getStatus());
  }

  @Test
  void anyAdminApprovesResultsTheSystemSent() {
    rules("manual_review", false);
    scores(90, 80, 70);
    assertTrue(service.autoSubmit(C, "system"));
    assertEquals("finalized", service.approve(C, "ann@x").getStatus());
    assertEquals("a", winnerRows.get(0).getEntryId());
  }

  @Test
  void anOpenTieIsNotSentForApproval() {
    rules("manual_review", false);
    scores(80, 80, 70);
    assertFalse(service.autoSubmit(C, "system"));
  }

  @Test
  void blockersStopSubmissionWithIncompleteJudging() {
    rules("manual_review", false);
    scores(90, 80, 70);
    blockers = List.of("Judging is incomplete: 2 score(s) still to come.");
    service.calculate(C, "ann@x");
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service.submit(C, "ann@x"));
    assertTrue(e.getMessage().contains("Judging is incomplete"));
  }

  @Test
  void twoAdminsApprovingAtOnceCannotBothSucceed() {
    rules("manual_review", false);
    scores(90, 80, 70);
    service.calculate(C, "ann@x");
    service.submit(C, "ann@x");
    // Bob's screen loaded the record; Cat approves first.
    ChallengeResultEntity bobsCopy = service.state(C);
    service.approve(C, "cat@x");
    // Bob's stale copy cannot be written (the version moved on) …
    bobsCopy.setStatus("finalized");
    assertThrows(ObjectOptimisticLockingFailureException.class, () -> resultRowsSave(bobsCopy));
    // … and a second approval is refused outright, with no duplicate winners.
    assertThrows(IllegalArgumentException.class, () -> service.approve(C, "bob@x"));
    assertEquals(1, winnerRows.size());
  }

  private void resultRowsSave(ChallengeResultEntity s) {
    ChallengeResultEntity stored = resultRows.get(s.getChallengeId());
    if (!stored.getLockVersion().equals(s.getLockVersion())) {
      throw new ObjectOptimisticLockingFailureException(ChallengeResultEntity.class, s.getChallengeId());
    }
  }

  @Test
  void aCorrectionNeedsAReasonStartsANewVersionAndWithdrawsBadges() {
    rules("manual_review", false);
    scores(90, 80, 70);
    service.calculate(C, "ann@x");
    service.submit(C, "ann@x");
    service.approve(C, "bob@x");
    service.publish(C, "ann@x");
    assertThrows(IllegalArgumentException.class, () -> service.correct(C, "ann@x", "oops"));
    ChallengeResultEntity s = service.correct(C, "ann@x", "A judge's score for entry a was entered against the wrong entry.");
    assertEquals(2, s.getResultVersion());
    assertEquals("draft", s.getStatus());
    assertFalse(entryRows.stream().anyMatch(e -> Boolean.TRUE.equals(e.getIsWinner())));
    // The corrected results go through approval again; version 1 winners stay on record.
    scores(80, 90, 70);
    service.calculate(C, "ann@x");
    service.submit(C, "ann@x");
    service.approve(C, "bob@x");
    assertEquals(2, winnerRows.size());
    assertEquals("b", winnerRows.stream().filter(w -> w.getResultVersion() == 2).findFirst().orElseThrow().getEntryId());
    assertTrue(auditRows.stream().anyMatch(a -> "correction_started".equals(a.getAction()) && a.getReason() != null));
  }

  @Test
  void aScoreChangeWithdrawsAPendingApprovalAndApprovedResultsNeedACorrection() {
    rules("manual_review", false);
    scores(90, 80, 70);
    service.calculate(C, "ann@x");
    service.submit(C, "ann@x");
    // A judge's score changes while the submission waits: it is withdrawn.
    service.assertScoresMayChange(C);
    service.scoreChanged(C, "judge@x");
    ChallengeResultEntity s = service.state(C);
    assertEquals("provisional", s.getStatus());
    assertNull(s.getSubmittedBy());
    assertTrue(auditRows.stream().anyMatch(a -> "approval_invalidated".equals(a.getAction())));
    // Approved and published results refuse score changes outright.
    service.submit(C, "ann@x");
    service.approve(C, "bob@x");
    assertThrows(IllegalArgumentException.class, () -> service.assertScoresMayChange(C));
    service.publish(C, "ann@x");
    assertThrows(IllegalArgumentException.class, () -> service.assertScoresMayChange(C));
    // A correction withdraws the approval and its evidence; scores may change again.
    s = service.correct(C, "ann@x", "A judge's score for entry a was entered against the wrong entry.");
    assertNull(s.getApprovedBy());
    assertNull(s.getApprovedAt());
    assertNull(s.getSubmittedAt());
    service.assertScoresMayChange(C);
  }

  @Test
  void repeatedCalculationIsStable() {
    rules("manual_review", false);
    scores(90, 80, 70);
    String first = service.calculate(C, "ann@x").getCalculationHash();
    String second = service.calculate(C, "ann@x").getCalculationHash();
    assertEquals(first, second);
  }

  @Test
  void aTieBreakVoteIsOneVotePerPersonAndSettlesTheTieOnceClosed() {
    rules("additional_voting", false);
    scores(80, 80, 70);
    service.calculate(C, "ann@x");
    assertThrows(IllegalArgumentException.class, () -> service.openTieBreak(C, "official", 1, "additional_voting",
        Instant.now().plusSeconds(600), "ann@x"), "a vote must run at least an hour");
    TieResolutionEntity t = service.openTieBreak(C, "official", 1, "additional_voting",
        Instant.now().plusSeconds(7200), "ann@x");
    assertEquals(1, service.openVotes(C).size());
    service.castTieVote(t.getId(), "b", "v1@x");
    service.castTieVote(t.getId(), "b", "v2@x");
    service.castTieVote(t.getId(), "a", "v3@x");
    assertThrows(IllegalArgumentException.class, () -> service.castTieVote(t.getId(), "a", "v1@x"),
        "one vote per person");
    assertThrows(IllegalArgumentException.class, () -> service.castTieVote(t.getId(), "c", "v4@x"),
        "only tied entries");
    // While open: still pending.
    assertEquals("tie_break_pending", service.calculate(C, "ann@x").getStatus());
    // Closed: the tie-break vote decides.
    t.setRoundEndsAt(Instant.now().minusSeconds(1));
    assertEquals("provisional", service.calculate(C, "ann@x").getStatus());
    service.submit(C, "ann@x");
    service.approve(C, "bob@x");
    assertEquals("b", winnerRows.get(0).getEntryId());
  }
}
