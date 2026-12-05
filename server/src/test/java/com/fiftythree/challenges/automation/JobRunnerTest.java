package com.fiftythree.challenges.automation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/** Scheduled work happens once, retries, and survives a crash (spec scenarios 26 and 27). */
class JobRunnerTest {

  private final Map<String, JobRunEntity> rows = new HashMap<>();
  private final Map<String, Long> versions = new HashMap<>();
  private MutableClock clock;
  private JobRunner runner;

  /** A clock the test can move forward. */
  static final class MutableClock extends Clock {
    Instant now = Instant.parse("2027-03-31T13:00:00Z");
    @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(java.time.ZoneId z) { return this; }
    @Override public Instant instant() { return now; }
  }

  @BeforeEach
  void setUp() {
    JobRunRepository repo = mock(JobRunRepository.class);
    when(repo.find(anyString(), anyString())).thenAnswer(i -> Optional.ofNullable(copy(rows.get(key(i.getArgument(0), i.getArgument(1))))));
    // Insert: the unique key refuses a second row for the same job and key.
    // Update: the version number refuses a stale copy, as @Version does.
    when(repo.saveAndFlush(any())).thenAnswer(i -> save(i.getArgument(0), true));
    when(repo.save(any())).thenAnswer(i -> save(i.getArgument(0), false));
    doAnswer(i -> { JobRunEntity r = i.getArgument(0); rows.remove(key(r.getJob(), r.getRunKey())); return null; })
        .when(repo).delete(any());
    clock = new MutableClock();
    runner = new JobRunner(repo, clock);
  }

  private JobRunEntity save(JobRunEntity r, boolean flush) {
    String k = key(r.getJob(), r.getRunKey());
    JobRunEntity stored = rows.get(k);
    if (r.getLockVersion() == null) {
      if (stored != null) throw new DataIntegrityViolationException("uk_job_run");
      r.setLockVersion(0L);
    } else {
      if (stored == null || !stored.getLockVersion().equals(r.getLockVersion())) {
        throw new ObjectOptimisticLockingFailureException(JobRunEntity.class, r.getId());
      }
      r.setLockVersion(r.getLockVersion() + 1);
    }
    rows.put(k, copy(r));
    return r;
  }

  private static String key(String job, String key) {
    return job + "|" + key;
  }

  private static JobRunEntity copy(JobRunEntity r) {
    if (r == null) return null;
    JobRunEntity c = new JobRunEntity();
    c.setId(r.getId()); c.setJob(r.getJob()); c.setRunKey(r.getRunKey()); c.setStatus(r.getStatus());
    c.setAttempts(r.getAttempts()); c.setStartedAt(r.getStartedAt()); c.setFinishedAt(r.getFinishedAt());
    c.setNextAttemptAt(r.getNextAttemptAt()); c.setLastError(r.getLastError()); c.setLockVersion(r.getLockVersion());
    return c;
  }

  @Test
  void workRunsOnceHoweverOftenTheSchedulerFires() {
    AtomicInteger calls = new AtomicInteger();
    assertEquals(JobRunner.Outcome.RAN, runner.runOnce("voting_close", "c1", () -> "n" + calls.incrementAndGet()));
    assertEquals(JobRunner.Outcome.ALREADY_DONE, runner.runOnce("voting_close", "c1", () -> "n" + calls.incrementAndGet()));
    assertEquals(1, calls.get());
  }

  @Test
  void aSecondCopyRunningAtTheSameMomentCannotClaimTheSameWork() {
    assertEquals(JobRunner.Outcome.RAN, runner.runOnce("voting_close", "c1", () -> {
      // While the first copy is mid-run, a second copy fires.
      assertEquals(JobRunner.Outcome.BUSY, runner.runOnce("voting_close", "c1", () -> "second"));
      return "first";
    }));
    assertEquals("done", rows.get("voting_close|c1").getStatus());
  }

  @Test
  void aFailureIsRetriedAfterABackOffAndThenSucceeds() {
    assertEquals(JobRunner.Outcome.FAILED, runner.runOnce("j", "k", () -> { throw new IllegalStateException("mail down"); }));
    assertEquals(JobRunner.Outcome.WAITING, runner.runOnce("j", "k", () -> "too soon"));
    clock.now = clock.now.plus(Duration.ofMinutes(2));
    assertEquals(JobRunner.Outcome.RAN, runner.runOnce("j", "k", () -> "ok"));
    assertEquals(2, rows.get("j|k").getAttempts());
  }

  @Test
  void itGivesUpAfterTheLastAttemptAndAnAdminCanReset() {
    for (int i = 0; i < JobRunner.MAX_ATTEMPTS; i++) {
      runner.runOnce("j", "k", () -> { throw new IllegalStateException("broken"); });
      clock.now = clock.now.plus(Duration.ofHours(2));
    }
    assertEquals("gave_up", rows.get("j|k").getStatus());
    assertEquals(JobRunner.Outcome.GAVE_UP, runner.runOnce("j", "k", () -> "no"));
    runner.reset("j", "k");
    assertEquals(JobRunner.Outcome.RAN, runner.runOnce("j", "k", () -> "fixed"));
  }

  @Test
  void aRunAbandonedByACrashIsTakenOverAfterItsLease() {
    JobRunEntity stuck = new JobRunEntity();
    stuck.setId("x"); stuck.setJob("j"); stuck.setRunKey("k"); stuck.setStatus("running"); stuck.setAttempts(1);
    stuck.setStartedAt(clock.now); stuck.setLockVersion(0L);
    rows.put("j|k", stuck);
    assertEquals(JobRunner.Outcome.BUSY, runner.runOnce("j", "k", () -> "too soon"));
    clock.now = clock.now.plus(JobRunner.LEASE).plusSeconds(1);
    assertEquals(JobRunner.Outcome.RAN, runner.runOnce("j", "k", () -> "recovered"));
  }

  @Test
  void backOffGrowsAndIsCapped() {
    assertEquals(Duration.ofMinutes(1), JobRunner.backoff(1));
    assertEquals(Duration.ofMinutes(8), JobRunner.backoff(4));
    assertEquals(Duration.ofMinutes(60), JobRunner.backoff(20));
  }
}
