package com.fiftythree.challenges.automation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Runs a piece of scheduled work at most once, safely.
 *
 * <p>Each piece of work has a name and a key ("voting_close", challenge id).
 * Claiming it inserts a {@code job_run} row; the unique key on (job, run_key)
 * means a second copy of the scheduler, a restart mid-run, or the same tick
 * firing twice cannot claim it again. Taking over an existing row (a retry or
 * an abandoned run) goes through the row's version number, so only one
 * claimant can win that too.
 *
 * <ul>
 *   <li>done: never runs again;</li>
 *   <li>failed: retried after a growing back-off, up to {@link #MAX_ATTEMPTS};</li>
 *   <li>gave_up: needs an admin, who can {@link #reset} it;</li>
 *   <li>running: left alone, unless its lease has run out (the process died
 *       part-way), when it is taken over.</li>
 * </ul>
 *
 * The work itself must be safe to repeat after a crash, because it may have
 * done part of its job before the process died.
 */
@Service
public class JobRunner {

  private static final Logger log = LoggerFactory.getLogger(JobRunner.class);

  static final int MAX_ATTEMPTS = 5;
  static final Duration LEASE = Duration.ofMinutes(15);

  /** A piece of work. Returns a short note kept on the run record. */
  public interface Work {
    String run() throws Exception;
  }

  public enum Outcome { RAN, ALREADY_DONE, BUSY, WAITING, GAVE_UP, FAILED }

  private final JobRunRepository runs;
  private final Clock clock;

  @Autowired
  public JobRunner(JobRunRepository runs) {
    this(runs, Clock.systemUTC());
  }

  JobRunner(JobRunRepository runs, Clock clock) {
    this.runs = runs;
    this.clock = clock;
  }

  public Outcome runOnce(String job, String key, Work work) {
    JobRunEntity row = claim(job, key);
    if (row == null) {
      return runs.find(job, key).map(r -> switch (r.getStatus()) {
        case "done" -> Outcome.ALREADY_DONE;
        case "gave_up" -> Outcome.GAVE_UP;
        case "failed" -> Outcome.WAITING;
        default -> Outcome.BUSY;
      }).orElse(Outcome.BUSY);
    }
    try {
      String detail = work.run();
      Instant now = clock.instant();
      row.setStatus("done");
      row.setFinishedAt(now);
      row.setDetail(detail);
      row.setLastError(null);
      row.setNextAttemptAt(null);
      row.setUpdatedDate(now);
      runs.save(row);
      return Outcome.RAN;
    } catch (Exception e) {
      Instant now = clock.instant();
      int attempts = row.getAttempts() == null ? 1 : row.getAttempts();
      boolean giveUp = attempts >= MAX_ATTEMPTS;
      row.setStatus(giveUp ? "gave_up" : "failed");
      row.setFinishedAt(now);
      row.setLastError(String.valueOf(e.getMessage()));
      row.setNextAttemptAt(giveUp ? null : now.plus(backoff(attempts)));
      row.setUpdatedDate(now);
      runs.save(row);
      log.error("Job {} [{}] failed (attempt {}{})", job, key, attempts, giveUp ? ", giving up" : "", e);
      return giveUp ? Outcome.GAVE_UP : Outcome.FAILED;
    }
  }

  /** Lets an admin send a job back to be run again (after it gave up, or to re-run it). */
  public void reset(String job, String key) {
    runs.find(job, key).ifPresent(runs::delete);
  }

  /** 1, 2, 4, 8 ... minutes, at most an hour. */
  static Duration backoff(int attempts) {
    long minutes = Math.min(60, 1L << Math.min(6, Math.max(0, attempts - 1)));
    return Duration.ofMinutes(minutes);
  }

  /** The claimed row, or null when someone else holds it or it is not due. */
  JobRunEntity claim(String job, String key) {
    Instant now = clock.instant();
    JobRunEntity existing = runs.find(job, key).orElse(null);
    if (existing == null) {
      JobRunEntity r = new JobRunEntity();
      r.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
      r.setJob(job);
      r.setRunKey(key);
      r.setStatus("running");
      r.setAttempts(1);
      r.setStartedAt(now);
      r.setCreatedDate(now);
      r.setUpdatedDate(now);
      try {
        return runs.saveAndFlush(r);
      } catch (DataIntegrityViolationException taken) {
        return null;
      }
    }
    boolean retry = "failed".equals(existing.getStatus())
        && (existing.getNextAttemptAt() == null || !existing.getNextAttemptAt().isAfter(now));
    boolean abandoned = "running".equals(existing.getStatus())
        && existing.getStartedAt() != null && existing.getStartedAt().plus(LEASE).isBefore(now);
    if (!retry && !abandoned) {
      return null;
    }
    existing.setStatus("running");
    existing.setAttempts((existing.getAttempts() == null ? 0 : existing.getAttempts()) + 1);
    existing.setStartedAt(now);
    existing.setUpdatedDate(now);
    try {
      return runs.saveAndFlush(existing);
    } catch (ObjectOptimisticLockingFailureException taken) {
      return null;
    }
  }
}
