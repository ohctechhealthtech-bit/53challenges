package com.fiftythree.challenges.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.automation.JobRunEntity;
import com.fiftythree.challenges.automation.JobRunRepository;
import com.fiftythree.challenges.automation.JobRunner;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.readiness.StageGateGuard;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Host-run challenges keep their approval gates, now driven by the central
 * scheduler, and no two callers can move a challenge twice.
 */
class HostLifecycleDriverTest {

  private final Map<String, JobRunEntity> runs = new HashMap<>();
  private final ChallengeEntity row = new ChallengeEntity();
  private final List<String> gateMissing = new ArrayList<>();
  private final List<String> readinessMissing = new ArrayList<>();
  private final AtomicInteger heldEvents = new AtomicInteger();
  private NativeChallengeQueryRepository challenges;
  private GateEvaluator gates;
  private ChallengeCatalog catalog;
  private JobRunner jobs;

  @BeforeEach
  void setUp() {
    row.setId("h1");
    row.setSource("native");
    row.setLifecycleStatus("published");
    row.setStartsAt(Instant.now().minusSeconds(60));
    row.setSubmissionEndsAt(Instant.now().plusSeconds(86_400));
    row.setVotingEndsAt(Instant.now().plusSeconds(2 * 86_400));

    challenges = mock(NativeChallengeQueryRepository.class);
    // Each caller reads its own copy, as two schedulers would.
    when(challenges.findNativeByLifecycleStatuses(anyList())).thenAnswer(i -> List.of(copy(row)));
    when(challenges.findById("h1")).thenAnswer(i -> Optional.of(copy(row)));
    when(challenges.save(any())).thenAnswer(i -> {
      ChallengeEntity c = i.getArgument(0);
      row.setLifecycleStatus(c.getLifecycleStatus());
      return c;
    });

    gates = mock(GateEvaluator.class);
    when(gates.evaluate(eq("h1"), anyString(), any())).thenAnswer(i -> new GateEvaluator.Evaluation(
        gateMissing.isEmpty(),
        gateMissing.isEmpty() ? List.of(new GateEvaluator.Condition("terms", "Terms published", true))
            : gateMissing.stream().map(m -> new GateEvaluator.Condition(m, m, false)).toList(),
        List.of()));
    when(gates.pass(eq("h1"), anyString(), anyString(), anyString(), any(), anyBoolean())).thenAnswer(i -> {
      row.setLifecycleStatus(i.getArgument(1));   // the gate code is the stage it unlocks
      return new GateEvaluator.PassResult(true, List.of(), List.of());
    });

    catalog = mock(ChallengeCatalog.class);
    when(catalog.isAdminManaged("h1")).thenReturn(false);
    when(catalog.getFull("h1")).thenAnswer(i -> Optional.of(new ObjectMapper().createObjectNode()
        .put("id", "h1").put("status", "draft")));
    Map<String, String> held = new HashMap<>();
    when(catalog.markStatusHeld(eq("h1"), any(), anyList())).thenAnswer(i -> {
      String to = i.getArgument(1);
      String now = to == null ? null : to + i.getArgument(2);
      String was = held.put("h1", now);
      return !java.util.Objects.equals(was, now);
    });

    // The real once-only runner over an in-memory table with a unique key.
    JobRunRepository repo = mock(JobRunRepository.class);
    when(repo.find(anyString(), anyString())).thenAnswer(i -> Optional.ofNullable(runs.get(i.getArgument(0) + "|" + i.getArgument(1))));
    when(repo.saveAndFlush(any())).thenAnswer(i -> {
      JobRunEntity r = i.getArgument(0);
      String k = r.getJob() + "|" + r.getRunKey();
      if (r.getLockVersion() == null) {
        if (runs.containsKey(k)) throw new DataIntegrityViolationException("uk_job_run");
        r.setLockVersion(0L);
      } else {
        r.setLockVersion(r.getLockVersion() + 1);
      }
      runs.put(k, r);
      return r;
    });
    when(repo.save(any())).thenAnswer(i -> {
      JobRunEntity r = i.getArgument(0);
      runs.put(r.getJob() + "|" + r.getRunKey(), r);
      return r;
    });
    jobs = new JobRunner(repo);
  }

  private HostLifecycleDriver driver() {
    HostLifecycleDriver d = new HostLifecycleDriver(challenges, gates);
    d.setCatalog(catalog);
    d.setJobs(jobs);
    StageGateGuard guard = mock(StageGateGuard.class);
    when(guard.wouldBlock(any(), anyString(), anyString(), anyBoolean())).thenAnswer(i -> List.copyOf(readinessMissing));
    d.setGuard(guard);
    d.setOnHeld((c, h) -> heldEvents.incrementAndGet());
    return d;
  }

  private static ChallengeEntity copy(ChallengeEntity r) {
    ChallengeEntity c = new ChallengeEntity();
    c.setId(r.getId());
    c.setSource(r.getSource());
    c.setLifecycleStatus(r.getLifecycleStatus());
    c.setStartsAt(r.getStartsAt());
    c.setSubmissionEndsAt(r.getSubmissionEndsAt());
    c.setVotingEndsAt(r.getVotingEndsAt());
    return c;
  }

  @Test
  void aDueMoveWaitsForItsApprovalGateAndTellsPeopleOnce() {
    gateMissing.add("Insurance certificate verified");
    HostLifecycleDriver d = driver();
    assertTrue(d.tick().isEmpty());
    assertTrue(d.tick().isEmpty());
    assertEquals("published", row.getLifecycleStatus());
    assertEquals(1, heldEvents.get(), "announced once, not every minute");
    verify(gates, never()).pass(anyString(), anyString(), anyString(), anyString(), any(), anyBoolean());
    verify(gates, never()).logEvaluation(anyString(), anyString(), any(), anyString(), anyString());
  }

  @Test
  void readinessSignOffsHoldItTooEvenWhenTheGatePasses() {
    readinessMissing.add("Child safety officer named");
    assertTrue(driver().tick().isEmpty());
    assertEquals("published", row.getLifecycleStatus());
  }

  @Test
  void itProceedsByItselfOnceTheBlockersAreResolved() {
    gateMissing.add("Challenge approval");
    HostLifecycleDriver d = driver();
    d.tick();
    gateMissing.clear();
    assertEquals(1, d.tick().size());
    assertEquals("entry_open", row.getLifecycleStatus());
    verify(catalog).markStatusHeld(eq("h1"), isNull(), anyList());
  }

  @Test
  void theSchedulerAndTheOldTickEndpointCannotBothMoveIt() {
    HostLifecycleDriver scheduler = driver();
    HostLifecycleDriver endpoint = driver();
    // Both read the challenge as "published" before either moved it.
    List<ChallengeEntity> stale = List.of(copy(row));
    when(challenges.findNativeByLifecycleStatuses(anyList())).thenReturn(stale);
    assertEquals(1, scheduler.tick().size());
    assertEquals(0, endpoint.tick().size());
    verify(gates, times(1)).pass(eq("h1"), eq("entry_open"), anyString(), anyString(), any(), anyBoolean());
  }

  @Test
  void votingClosesOnceAtItsEndAndIsNeverHeld() {
    row.setLifecycleStatus("voting_open");
    row.setVotingEndsAt(Instant.now().minusSeconds(1));
    gateMissing.add("Anything at all");
    HostLifecycleDriver d = driver();
    assertEquals(1, d.tick().size());
    assertEquals("judging", row.getLifecycleStatus());
    row.setLifecycleStatus("voting_open");   // a stale second caller
    assertEquals(0, driver().tick().size());
  }

  @Test
  void adminManagedChallengesAreLeftToTheirOwnMode() {
    when(catalog.isAdminManaged("h1")).thenReturn(true);
    assertTrue(driver().tick().isEmpty());
    verify(gates, never()).evaluate(anyString(), anyString(), any());
  }

}
