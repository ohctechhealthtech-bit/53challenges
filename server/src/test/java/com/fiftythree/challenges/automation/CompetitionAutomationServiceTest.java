package com.fiftythree.challenges.automation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.operations.ExclusionService;
import com.fiftythree.challenges.results.ResultsService;
import com.fiftythree.challenges.vote.VoteEntity;
import com.fiftythree.challenges.vote.VoteIntegrityService;
import com.fiftythree.challenges.vote.VoteRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Voting closes, the vote freezes, finalists are chosen: once, and only for opted-in challenges. */
class CompetitionAutomationServiceTest {

  private static final Instant NOW = Instant.parse("2027-04-01T00:00:00Z");

  private final ObjectMapper mapper = new ObjectMapper();
  private final Map<String, VoteSnapshotEntity> snaps = new HashMap<>();
  private final Map<String, FinalistSelectionEntity> sels = new HashMap<>();
  private final Map<String, String> jobsDone = new HashMap<>();
  private final List<EntryEntity> entryRows = new ArrayList<>();
  private final List<VoteEntity> voteRows = new ArrayList<>();
  private ObjectNode challenge;
  private ChallengeCatalog catalog;
  private ResultsService results;
  private AutomationNotifier notifier;
  private ExclusionService exclusions;
  private CompetitionAutomationService svc;

  @BeforeEach
  void setUp() throws Exception {
    challenge = mapper.createObjectNode();
    challenge.put("id", "c1").put("title", "Best Song").put("status", "voting")
        .put("voting_end_date", "2027-03-31T13:00:00Z");
    challenge.putObject("automation").put("enabled", true);
    challenge.putObject("finalists").put("count", 2).put("tie_break", "earliest_submission").put("per_division", false);

    catalog = mock(ChallengeCatalog.class);
    when(catalog.listFull(any(), eq(true))).thenAnswer(i -> List.of(challenge));
    when(catalog.get("c1")).thenAnswer(i -> Optional.of(challenge));

    EntryQueryRepository entries = mock(EntryQueryRepository.class);
    when(entries.findByChallengeIdOrderByCreatedDateDesc("c1")).thenReturn(entryRows);
    VoteRepository votes = mock(VoteRepository.class);
    when(votes.findByChallengeId("c1")).thenReturn(voteRows);
    VoteIntegrityService integrity = mock(VoteIntegrityService.class);
    when(integrity.scan("c1")).thenReturn(new VoteIntegrityService.ScanResult(0, 0, 0));

    VoteSnapshotRepository snapshots = mock(VoteSnapshotRepository.class);
    when(snapshots.existsById(anyString())).thenAnswer(i -> snaps.containsKey(i.getArgument(0)));
    when(snapshots.findById(anyString())).thenAnswer(i -> Optional.ofNullable(snaps.get(i.getArgument(0))));
    when(snapshots.save(any())).thenAnswer(i -> { VoteSnapshotEntity s = i.getArgument(0); snaps.put(s.getChallengeId(), s); return s; });
    FinalistSelectionRepository selections = mock(FinalistSelectionRepository.class);
    when(selections.existsById(anyString())).thenAnswer(i -> sels.containsKey(i.getArgument(0)));
    when(selections.findById(anyString())).thenAnswer(i -> Optional.ofNullable(sels.get(i.getArgument(0))));
    when(selections.save(any())).thenAnswer(i -> { FinalistSelectionEntity s = i.getArgument(0); sels.put(s.getChallengeId(), s); return s; });

    // The real JobRunner's once-only rule, simplified: a job+key runs once.
    JobRunner jobs = mock(JobRunner.class);
    when(jobs.runOnce(anyString(), anyString(), any())).thenAnswer(i -> {
      String k = i.getArgument(0) + "|" + i.getArgument(1);
      if (jobsDone.containsKey(k)) return JobRunner.Outcome.ALREADY_DONE;
      jobsDone.put(k, ((JobRunner.Work) i.getArgument(2)).run());
      return JobRunner.Outcome.RAN;
    });

    results = mock(ResultsService.class);
    notifier = mock(AutomationNotifier.class);
    exclusions = mock(ExclusionService.class);
    svc = new CompetitionAutomationService(catalog, entries, votes, integrity, snapshots, selections, jobs, results,
        mapper, Clock.fixed(NOW, ZoneOffset.UTC));
    svc.setNotifier(notifier);
    svc.setExclusions(exclusions);

    entry("a", "approved", 1);
    entry("b", "approved", 2);
    entry("c", "approved", 3);
    entry("d", "disqualified", 4);
    votes("a", 5);
    votes("b", 3);
    votes("c", 1);
    votes("d", 9);
  }

  private void entry(String id, String status, int minute) {
    EntryEntity e = new EntryEntity();
    e.setId(id);
    e.setChallengeId("c1");
    e.setStatus(status);
    e.setCreatorEmail(id + "@x.au");
    e.setSubmittedAt(Instant.parse("2027-03-01T00:00:00Z").plusSeconds(minute * 60L));
    entryRows.add(e);
  }

  private void votes(String entryId, int n) {
    for (int i = 0; i < n; i++) {
      VoteEntity v = new VoteEntity();
      v.setId(entryId + i);
      v.setEntryId(entryId);
      v.setChallengeId("c1");
      v.setExcluded(false);
      voteRows.add(v);
    }
  }

  @Test
  void afterTheClosingTimeVotingFreezesAndTheTopEligibleEntriesBecomeFinalists() {
    assertEquals(2, svc.tick());
    assertTrue(snaps.containsKey("c1"));
    assertEquals(18L, snaps.get("c1").getTotalValid());
    FinalistSelectionEntity s = sels.get("c1");
    assertEquals("confirmed", s.getStatus());
    assertTrue(s.getFinalists().contains("\"a\"") && s.getFinalists().contains("\"b\""));
    assertFalse(s.getFinalists().contains("\"d\""), "the disqualified entry with the most votes is not a finalist");
    assertTrue(entryRows.get(0).getIsFinalist());
    assertFalse(Boolean.TRUE.equals(entryRows.get(3).getIsFinalist()));
    verify(results).auditEvent(eq("c1"), eq("system"), eq("voting_closed"), anyString(), any());
    verify(results).auditEvent(eq("c1"), eq("system"), eq("finalists_confirmed"), any(), any());
    verify(notifier).finalistsConfirmed(any(), anyInt());
  }

  @Test
  void aSecondTickDoesNothingAgain() {
    svc.tick();
    assertEquals(0, svc.tick());
    svc.tick();
    // Finalists are chosen, and announced, exactly once.
    verify(notifier, org.mockito.Mockito.times(1)).finalistsConfirmed(any(), anyInt());
    verify(results, org.mockito.Mockito.times(1)).auditEvent(eq("c1"), eq("system"), eq("finalists_confirmed"), any(), any());
  }

  @Test
  void anAutomaticChallengeFinishesByItselfOnceJudgingIsComplete() {
    challenge.remove("automation");
    challenge.putObject("status_schedule").put("auto", true).put("mode", "automatic");
    when(results.autoSubmit("c1", "system")).thenReturn(true);
    when(results.autoFinish("c1", "system")).thenReturn(true);
    svc.tick();
    verify(results).autoFinish("c1", "system");
    verify(results).auditEvent(eq("c1"), eq("system"), eq("results_auto_published"), anyString(), any());
    // No "please approve" email: nothing waits for an admin.
    verify(notifier, never()).resultsReadyForApproval(any());
  }

  @Test
  void anApprovalGatedChallengeStillWaitsForAnAdmin() {
    challenge.remove("automation");
    challenge.putObject("status_schedule").put("auto", true).put("mode", "approval_gated");
    when(results.autoSubmit("c1", "system")).thenReturn(true);
    svc.tick();
    verify(results, never()).autoFinish(anyString(), anyString());
    verify(notifier).resultsReadyForApproval(any());
  }

  @Test
  void nothingHappensBeforeTheClosingTime() {
    challenge.put("voting_end_date", "2027-04-02T00:00:00Z");
    assertEquals(0, svc.tick());
    assertTrue(snaps.isEmpty());
  }

  @Test
  void challengesNotOptedInAreLeftExactlyAsTheyWere() {
    challenge.putObject("automation").put("enabled", false);
    assertEquals(0, svc.tick());
    assertTrue(snaps.isEmpty());
    verify(results, never()).auditEvent(anyString(), anyString(), anyString(), any(), any());
  }

  @Test
  void archivedChallengesAreSkipped() {
    challenge.put("status", "archived");
    assertEquals(0, svc.tick());
  }

  @Test
  void anExcludedAccountsEntryIsNotAFinalist() {
    when(exclusions.isExcluded("a@x.au")).thenReturn(true);
    when(exclusions.reasonFor("a@x.au")).thenReturn("immediate_family");
    svc.tick();
    String f = sels.get("c1").getFinalists();
    assertFalse(f.contains("\"a\""));
    assertTrue(f.contains("\"b\"") && f.contains("\"c\""));
  }

  @Test
  void flaggedVotesAwaitingReviewHoldTheListAndTellTheAdmins() {
    for (int i = 0; i < 4; i++) {
      VoteEntity v = new VoteEntity();
      v.setId("cx" + i);
      v.setEntryId("c");
      v.setChallengeId("c1");
      v.setExcluded(true);
      v.setExcludedBy("system");
      voteRows.add(v);
    }
    svc.tick();
    assertEquals("integrity_review", sels.get("c1").getStatus());
    assertTrue(entryRows.stream().noneMatch(e -> Boolean.TRUE.equals(e.getIsFinalist())));
    verify(notifier).finalistsNeedReview(any(), eq("integrity_review"), anyString());
  }

  @Test
  void includingAllTiedOnlySettlesAnUnresolvedTie() {
    svc.tick();
    assertThrows(IllegalArgumentException.class,
        () -> svc.includeAllTied("c1", "Panel agreed under rule 7.2", "admin@x.au"));
  }

  @Test
  void anUnresolvedTieCanBeSettledOnlyByIncludingEveryTiedEntry() {
    challenge.putObject("finalists").put("count", 2).put("tie_break", "review").put("per_division", false);
    votes("c", 2);   // b and c now level on 3 for the second place
    svc.tick();
    assertEquals("review_required", sels.get("c1").getStatus());
    FinalistSelectionEntity s = svc.includeAllTied("c1", "Rules give no other way; include both.", "admin@x.au");
    assertEquals("confirmed", s.getStatus());
    assertTrue(s.getFinalists().contains("\"b\"") && s.getFinalists().contains("\"c\""));
  }

  @Test
  void theFrozenVoteIsReported() {
    assertFalse(svc.isFrozen("c1"));
    svc.tick();
    assertTrue(svc.isFrozen("c1"));
  }
}
