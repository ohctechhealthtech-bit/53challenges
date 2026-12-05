package com.fiftythree.challenges.lifecycle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.automation.JobRunner;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.readiness.StageGateGuard;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Moves host-run challenges through their stages: the one place that does,
 * called every minute by the central scheduler and by the {@code lifecycleTick}
 * endpoint, which now only triggers it.
 *
 * <pre>
 *   published   → entry_open   at starts_at,          if the entry_open gate passes
 *   entry_open  → voting_open  at submission_ends_at, if the voting_open gate passes
 *   voting_open → judging      at voting_ends_at      (never held: voting must stop)
 *   judging     → closed       when the results are published (ResultsService.publish)
 * </pre>
 *
 * <p>Host challenges are approval-gated: a due move waits until its lifecycle
 * gate (approval, terms, legal, child safety ...) and the readiness gate,
 * including non-critical human sign-offs, both pass. While either refuses,
 * the challenge stays where it is, what it waits for is recorded for the
 * admin screens, and admins and the host are told once per change. The
 * check is silent; the gate is evaluated, logged and passed only when it
 * can pass.
 *
 * <p>Every move runs as a {@link JobRunner} job keyed by challenge and gate,
 * so two schedulers, two server instances or a manual tick at the same
 * moment cannot move a challenge twice.
 */
@Service
public class HostLifecycleDriver {

  private static final Logger log = LoggerFactory.getLogger(HostLifecycleDriver.class);

  static final List<String> ADVANCEABLE = List.of("published", "entry_open", "voting_open");
  static final String ACTOR = "system";

  private final NativeChallengeQueryRepository challenges;
  private final GateEvaluator gates;
  private final Clock clock;
  private ChallengeCatalog catalog;
  private JobRunner jobs;
  private StageGateGuard guard;
  private BiConsumer<JsonNode, Map<String, Object>> onHeld;

  @Autowired
  public HostLifecycleDriver(NativeChallengeQueryRepository challenges, GateEvaluator gates) {
    this(challenges, gates, Clock.systemUTC());
  }

  HostLifecycleDriver(NativeChallengeQueryRepository challenges, GateEvaluator gates, Clock clock) {
    this.challenges = challenges;
    this.gates = gates;
    this.clock = clock;
  }

  @Autowired(required = false)
  public void setCatalog(ChallengeCatalog catalog) {
    this.catalog = catalog;
  }

  @Autowired(required = false)
  public void setJobs(JobRunner jobs) {
    this.jobs = jobs;
  }

  @Autowired(required = false)
  public void setGuard(StageGateGuard guard) {
    this.guard = guard;
  }

  /** Told when a due move starts (or changes what it is) waiting: challenge, {to, reasons}. */
  public void setOnHeld(BiConsumer<JsonNode, Map<String, Object>> onHeld) {
    this.onHeld = onHeld;
  }

  /** One pass. Returns the moves made: {id, to}. */
  public List<Map<String, String>> tick() {
    List<Map<String, String>> advanced = new ArrayList<>();
    for (ChallengeEntity c : challenges.findNativeByLifecycleStatuses(ADVANCEABLE)) {
      try {
        String to = advance(c);
        if (to != null) advanced.add(Map.of("id", c.getId(), "to", to));
      } catch (Exception e) {
        log.error("Host lifecycle step for {} failed", c.getId(), e);
      }
    }
    return advanced;
  }

  /** Moves one host challenge if a move is due and every gate allows it; returns the new stage or null. */
  String advance(ChallengeEntity c) {
    // Admin-managed challenges follow their own mode (StatusAutomationService).
    if (catalog != null && catalog.isAdminManaged(c.getId())) return null;
    String status = c.getLifecycleStatus();
    Instant now = clock.instant();

    if ("voting_open".equals(status)) {
      if (!due(c.getVotingEndsAt(), now)) return null;
      return once("host_close", c.getId(), () -> {
        ChallengeEntity fresh = challenges.findById(c.getId()).orElse(c);
        if (!"voting_open".equals(fresh.getLifecycleStatus())) return "already " + fresh.getLifecycleStatus();
        fresh.setLifecycleStatus("judging");
        fresh.setUpdatedDate(Instant.now());
        challenges.save(fresh);
        return "judging";
      }) ? "judging" : null;
    }

    String gateCode = null;
    if ("published".equals(status) && due(c.getStartsAt(), now)) gateCode = "entry_open";
    else if ("entry_open".equals(status) && due(c.getSubmissionEndsAt(), now)) gateCode = "voting_open";
    if (gateCode == null) return null;
    String toStatus = "entry_open".equals(gateCode) ? "active" : "voting";

    // 1. The lifecycle gate, evaluated without writing anything.
    GateEvaluator.ChallengeData data = gates.toChallengeData(c);
    GateEvaluator.Evaluation evaluation = gates.evaluate(c.getId(), gateCode, data);
    List<String> waiting = new ArrayList<>();
    for (Map<String, Object> m : evaluation.missing()) waiting.add(String.valueOf(m.get("description")));
    if (!evaluation.blockingFindingIds().isEmpty()) {
      waiting.add(evaluation.blockingFindingIds().size() + " open compliance finding(s)");
    }
    // 2. Readiness, approval-gated: critical blockers and human sign-offs.
    JsonNode json = catalog == null ? null : catalog.getFull(c.getId()).orElse(null);
    if (waiting.isEmpty() && guard != null && json != null) {
      String fromStatus = json.path("status").asText("draft");
      waiting.addAll(guard.wouldBlock(json, fromStatus, toStatus, true));
    }
    if (!waiting.isEmpty()) {
      held(c.getId(), json, toStatus, waiting);
      return null;
    }

    final String gate = gateCode;
    boolean moved = once("host_gate:" + gate, c.getId(), () -> {
      gates.logEvaluation(c.getId(), gate, evaluation, "", ACTOR);
      GateEvaluator.PassResult result = gates.pass(c.getId(), gate, "", ACTOR, data, false);
      if (!result.passed()) throw new IllegalStateException("Gate " + gate + " refused at the last check");
      String after = challenges.findById(c.getId()).map(ChallengeEntity::getLifecycleStatus).orElse("");
      // passGate leaves the stage alone when readiness refuses at the last
      // moment; failing here retries the job instead of marking it done.
      if (!gate.equals(after)) throw new IllegalStateException("Held by readiness at the last check");
      return gate;
    });
    if (moved && catalog != null) catalog.markStatusHeld(c.getId(), null, List.of());
    return moved ? gate : null;
  }

  private void held(String id, JsonNode json, String to, List<String> waiting) {
    if (catalog == null) return;
    if (catalog.markStatusHeld(id, to, waiting) && onHeld != null && json != null) {
      onHeld.accept(json, Map.of("to", to, "reasons", waiting));
    }
  }

  /** Runs once per challenge and step, across every caller; true when it ran now. */
  private boolean once(String job, String id, JobRunner.Work work) {
    if (jobs == null) {
      try {
        work.run();
        return true;
      } catch (Exception e) {
        log.warn("Host lifecycle {} for {} did not run: {}", job, id, e.getMessage());
        return false;
      }
    }
    return jobs.runOnce(job, id, work) == JobRunner.Outcome.RAN;
  }

  private static boolean due(Instant when, Instant now) {
    return when != null && !when.isAfter(now);
  }
}
