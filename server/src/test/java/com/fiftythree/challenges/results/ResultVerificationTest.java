package com.fiftythree.challenges.results;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fiftythree.challenges.results.ResultVerification.AuditSignOff;
import com.fiftythree.challenges.results.ResultVerification.Level;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Which badge a result earns, from its records alone. */
class ResultVerificationTest {

  private static final List<String> CHECKS = List.of("scores_recomputed", "winning_evidence_verified");
  private static final Instant SUBMITTED = Instant.parse("2026-11-20T10:00:00Z");
  private static final Instant APPROVED = Instant.parse("2026-11-21T10:00:00Z");
  private static final Instant PUBLISHED = Instant.parse("2026-11-22T10:00:00Z");

  private ChallengeResultEntity state;
  private List<ResultAuditEntity> log;

  @BeforeEach
  void publishedByTwoAdmins() {
    state = new ChallengeResultEntity();
    state.setChallengeId("c1");
    state.setStatus("published");
    state.setResultVersion(1);
    state.setSubmittedBy("ann@53.com");
    state.setSubmittedAt(SUBMITTED);
    state.setApprovedBy("bob@53.com");
    state.setApprovedAt(APPROVED);
    state.setPublishedAt(PUBLISHED);
    log = new ArrayList<>(List.of(
        entry(1, "submit", "ann@53.com", SUBMITTED),
        entry(1, "approve", "bob@53.com", APPROVED),
        entry(1, "publish", "ann@53.com", PUBLISHED)));
  }

  private Level level() {
    return level(Optional.empty(), false);
  }

  private Level level(Optional<AuditSignOff> audit, boolean singleApprover) {
    return ResultVerification.classify(state, 3, log, audit, CHECKS, singleApprover).level();
  }

  @Test
  void twoDifferentAdministratorsMakeItVerified() {
    assertEquals(Level.VERIFIED, level());
  }

  @Test
  void theSameAdministratorCannotSatisfyBothApprovals() {
    state.setApprovedBy("ANN@53.com ");
    log.set(1, entry(1, "approve", "ann@53.com", APPROVED));
    assertEquals(Level.NONE, level());
  }

  @Test
  void approvalWithoutAnAuditRecordEarnsNothing() {
    log.removeIf(a -> "approve".equals(a.getAction()));
    assertEquals(Level.NONE, level());
  }

  @Test
  void recordsFromAnEarlierVersionDoNotCount() {
    state.setResultVersion(2);
    assertEquals(Level.NONE, level());
  }

  @Test
  void aLogThatDisagreesWithTheResultRowEarnsNothing() {
    log.set(0, entry(1, "submit", "someone@else.com", SUBMITTED));
    assertEquals(Level.NONE, level());
  }

  @Test
  void unpublishedResultsNeverCarryABadge() {
    for (String s : List.of("draft", "provisional", "awaiting_approval", "finalized", "tie_break_pending")) {
      state.setStatus(s);
      assertEquals(Level.NONE, level(), s);
    }
  }

  @Test
  void noWinnersRecordedMeansNoBadge() {
    assertEquals(Level.NONE,
        ResultVerification.classify(state, 0, log, Optional.empty(), CHECKS, false).level());
  }

  @Test
  void singleApprovalIsApprovedOnlyWhereThatWorkflowIsPermitted() {
    state.setSubmittedBy(null);
    log.removeIf(a -> "submit".equals(a.getAction()));
    assertEquals(Level.NONE, level(Optional.empty(), false));
    assertEquals(Level.APPROVED, level(Optional.empty(), true));
  }

  @Test
  void aCompleteIndependentAuditAfterApprovalIsIndependentlyAudited() {
    assertEquals(Level.INDEPENDENTLY_AUDITED, level(Optional.of(audit("carol@audit.com", PUBLISHED, true)), false));
  }

  @Test
  void anAuditByTheSubmitterOrApproverIsNotIndependent() {
    assertEquals(Level.VERIFIED, level(Optional.of(audit("bob@53.com", PUBLISHED, true)), false));
    assertEquals(Level.VERIFIED, level(Optional.of(audit("ann@53.com", PUBLISHED, true)), false));
  }

  @Test
  void anAuditSignedBeforeThisVersionWasApprovedDoesNotCover() {
    assertEquals(Level.VERIFIED, level(Optional.of(audit("carol@audit.com", SUBMITTED, true)), false));
  }

  @Test
  void anIncompleteOrSampleAuditDoesNotCount() {
    assertEquals(Level.VERIFIED, level(Optional.of(audit("carol@audit.com", PUBLISHED, false)), false));
    AuditSignOff sample = new AuditSignOff("signed_off", "carol@audit.com", PUBLISHED, true, checklist(true));
    assertEquals(Level.VERIFIED, level(Optional.of(sample), false));
    AuditSignOff routed = new AuditSignOff("routed", "carol@audit.com", PUBLISHED, false, checklist(true));
    assertEquals(Level.VERIFIED, level(Optional.of(routed), false));
  }

  @Test
  void anAuditCannotLiftAnUnapprovedResult() {
    state.setApprovedBy("ann@53.com");
    log.set(1, entry(1, "approve", "ann@53.com", APPROVED));
    assertEquals(Level.NONE, level(Optional.of(audit("carol@audit.com", PUBLISHED, true)), false));
  }

  @Test
  void historicalWinnersNeedAnAuditRecord() {
    assertEquals(Level.NONE, ResultVerification.classifyLegacy(Optional.empty(), CHECKS).level());
    assertEquals(Level.NONE,
        ResultVerification.classifyLegacy(Optional.of(audit("carol@audit.com", PUBLISHED, false)), CHECKS).level());
    assertEquals(Level.INDEPENDENTLY_AUDITED,
        ResultVerification.classifyLegacy(Optional.of(audit("carol@audit.com", PUBLISHED, true)), CHECKS).level());
  }

  private static AuditSignOff audit(String by, Instant at, boolean complete) {
    return new AuditSignOff("signed_off", by, at, false, checklist(complete));
  }

  private static Map<String, Object> checklist(boolean complete) {
    Map<String, Object> m = new HashMap<>();
    m.put("scores_recomputed", true);
    m.put("winning_evidence_verified", complete);
    return m;
  }

  private static ResultAuditEntity entry(int version, String action, String actor, Instant at) {
    ResultAuditEntity a = new ResultAuditEntity();
    a.setId(action + version);
    a.setChallengeId("c1");
    a.setResultVersion(version);
    a.setAction(action);
    a.setActor(actor);
    a.setAt(at);
    return a;
  }
}
