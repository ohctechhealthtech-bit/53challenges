package com.fiftythree.challenges.readiness;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The server-side stage gates, called from every place a challenge changes
 * stage: the catalogue's create/update (admin status changes, season
 * operations), lifecycle gate passes, host releases and sign-off, and results
 * publication. The browser never decides whether a stage may be entered.
 *
 * <p>Only moving <em>forward</em> is gated. Moving back (to Draft), closing
 * (Completed) and archiving are always allowed, so a live competition can
 * never be trapped or cancelled by readiness.
 */
@Component
public class StageGateGuard {

  private static final Logger log = LoggerFactory.getLogger(StageGateGuard.class);

  private final ReadinessService readiness;
  private final java.util.concurrent.Executor after;

  @org.springframework.beans.factory.annotation.Autowired
  public StageGateGuard(ReadinessService readiness) {
    this(readiness, Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "readiness-recalc");
      t.setDaemon(true);
      return t;
    }));
  }

  /** Tests pass a same-thread executor so re-evaluation is deterministic. */
  StageGateGuard(ReadinessService readiness, java.util.concurrent.Executor after) {
    this.readiness = readiness;
    this.after = after;
  }

  /** The readiness stage a catalogue status enters, or null when entering it is never gated. */
  public static Stage gatedStage(String status) {
    return switch (status == null ? "" : status) {
      case "active" -> Stage.SUBMISSIONS_OPEN;
      case "voting" -> Stage.JUDGING_VOTING;
      default -> null;
    };
  }

  /**
   * Throws {@link ReadinessGateException} when {@code preview} (the challenge
   * as it would be after the change) may not move from {@code from} to
   * {@code to}.
   */
  public void beforeStatusChange(JsonNode preview, String from, String to, String actor, String via) {
    Stage target = gatedStage(to);
    if (target == null) return;
    Stage now = Stage.forStatus(from, preview.path("readiness_stage").asText(""));
    if (target.ordinal() <= now.ordinal()) return;
    readiness.requireStage(preview, target, actor, via);
  }

  /** As {@link #beforeStatusChange} for a saved challenge, by id. */
  public void beforeStatusChange(String challengeId, String to, String actor, String via) {
    JsonNode c = readiness.challenge(challengeId);
    beforeStatusChange(c, c.path("status").asText("draft"), to, actor, via);
  }

  /**
   * What would stop a saved challenge moving from {@code from} to {@code to}
   * (requirement titles), without recording anything. Empty when nothing does
   * or the move is never gated.
   */
  public java.util.List<String> wouldBlock(JsonNode c, String from, String to) {
    return wouldBlock(c, from, to, false);
  }

  /** As above; {@code approvals} also waits for human sign-offs that are not critical. */
  public java.util.List<String> wouldBlock(JsonNode c, String from, String to, boolean approvals) {
    Stage target = gatedStage(to);
    if (target == null) return java.util.List.of();
    Stage now = Stage.forStatus(from, c.path("readiness_stage").asText(""));
    if (target.ordinal() <= now.ordinal()) return java.util.List.of();
    return readiness.blockersQuietly(c, target, approvals).stream()
        .map(b -> String.valueOf(b.get("title"))).toList();
  }

  /** Non-throwing form for automated paths: false (and audit-logged) when refused. */
  public boolean allows(String challengeId, String to, String actor, String via) {
    try {
      beforeStatusChange(challengeId, to, actor, via);
      return true;
    } catch (ReadinessGateException e) {
      log.info("Readiness gate held {} at its current stage ({}): {}", challengeId, via, e.getMessage());
      return false;
    } catch (IllegalArgumentException e) {
      // Not a native challenge this catalogue knows: nothing to gate.
      return true;
    }
  }

  /** Results may be published only when the RESULTS stage's critical requirements are met. */
  public void beforeResultsPublish(String challengeId, String actor) {
    JsonNode c = readiness.challenge(challengeId);
    readiness.requireStage(c, Stage.RESULTS, actor, "results.publish");
  }

  /**
   * Re-evaluates the challenge once the current transaction has committed
   * (or now, when there is none), on a background thread so a readiness
   * problem can never fail or slow the save that triggered it.
   */
  public void afterChange(String challengeId, String actor) {
    Runnable job = () -> after.execute(() -> {
      try {
        readiness.record(challengeId, actor, "challenge_changed");
      } catch (Exception e) {
        log.warn("Readiness re-evaluation of {} failed: {}", challengeId, e.getMessage());
      }
    });
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          job.run();
        }
      });
    } else {
      job.run();
    }
  }
}
