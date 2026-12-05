package com.fiftythree.challenges.automation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.readiness.ReadinessGateException;
import com.fiftythree.challenges.readiness.StageGateGuard;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Moves automatic challenges' status forward from their dates, every minute
 * (called by {@link CompetitionAutomationScheduler}):
 * Draft → Open at the start, Open → Voting at the submission deadline,
 * Voting → Finished when voting closes.
 *
 * <p>Every move into Open or Voting must pass the readiness gate. When
 * readiness refuses, the challenge stays where it is, the blockers are shown
 * to admins in the challenge dialog, and it moves as soon as they are
 * cleared. Finishing is never held: voting must stop when the dates say.
 *
 * <p>Nothing happens to a challenge that is not automatic, is held in Draft by
 * an admin, is paused, postponed or cancelled (Public availability), or is
 * archived. Status never moves backward.
 */
@Service
public class StatusAutomationService {

  private static final Logger log = LoggerFactory.getLogger(StatusAutomationService.class);
  static final String ACTOR = "system";

  private final ChallengeCatalog catalog;
  private final Clock clock;
  private StageGateGuard guard;
  private AutomationNotifier notifier;
  private com.fiftythree.challenges.lifecycle.HostLifecycleDriver hosts;
  private com.fiftythree.challenges.signoff.HostSignoffRepository signoffs;

  @Autowired
  public StatusAutomationService(ChallengeCatalog catalog) {
    this(catalog, Clock.systemUTC());
  }

  StatusAutomationService(ChallengeCatalog catalog, Clock clock) {
    this.catalog = catalog;
    this.clock = clock;
  }

  @Autowired(required = false)
  public void setGuard(StageGateGuard guard) {
    this.guard = guard;
  }

  @Autowired(required = false)
  public void setNotifier(AutomationNotifier notifier) {
    this.notifier = notifier;
  }

  @Autowired(required = false)
  public void setSignoffs(com.fiftythree.challenges.signoff.HostSignoffRepository signoffs) {
    this.signoffs = signoffs;
  }

  /** Host-run challenges: their approval gates run from this same tick. */
  @Autowired(required = false)
  public void setHosts(com.fiftythree.challenges.lifecycle.HostLifecycleDriver hosts) {
    this.hosts = hosts;
    if (hosts != null) {
      hosts.setOnHeld((c, h) -> tellHeld(c, String.valueOf(h.get("to")), toStrings(h.get("reasons"))));
    }
  }

  /** One pass over every challenge. Returns how many moved. */
  public int tick() {
    int moved = 0;
    if (hosts != null) {
      try {
        moved += hosts.tick().size();
      } catch (Exception e) {
        log.error("Host lifecycle pass failed", e);
      }
    }
    for (JsonNode c : catalog.listFull(Map.of("limit", "1000"), true)) {
      try {
        if (advance(c) != null) moved++;
      } catch (Exception e) {
        log.error("Automatic status for challenge {} failed", c.path("id").asText(), e);
      }
    }
    return moved;
  }

  /** Moves one challenge if it is due and allowed; returns the new status, or null. */
  String advance(JsonNode c) {
    if (!ChallengeCatalog.statusAuto(c)) return null;
    if (c.path("status_auto").has("hold")) return null;
    String availability = c.path("availability").path("state").asText("normal");
    if (!"normal".equals(availability)) return null;
    String id = c.path("id").asText();
    String from = c.path("status").asText("draft");
    // Approval-gated: also waits for human sign-offs that are not critical.
    boolean approvals = ChallengeCatalog.APPROVAL_GATED.equals(ChallengeCatalog.modeOf(c.path("status_auto")));
    String to = StatusSchedule.due(from, time(c, "starts_at"), time(c, "submission_ends_at"),
        time(c, "voting_ends_at"), clock.instant());
    if (to == null) {
      if (c.path("status_auto").has("held")) catalog.markStatusHeld(id, null, List.of());
      return null;
    }
    // Skipping a stage (a challenge switched on late) still enters each gate in
    // turn, so readiness is checked for every stage it passes through.
    String step = from;
    while (!step.equals(to)) {
      String nextStep = StatusSchedule.ORDER.get(StatusSchedule.ORDER.indexOf(step) + 1);
      // Readiness only warns: the dates move the status. Approval-gated mode
      // still waits for its sign-offs.
      List<String> blockers = guard == null || !approvals ? List.of() : guard.wouldBlock(c, step, nextStep, approvals);
      if (!blockers.isEmpty()) {
        if (catalog.markStatusHeld(id, nextStep, blockers)) tellHeld(c, nextStep, blockers);
        return step.equals(from) ? null : step;
      }
      try {
        if (!catalog.advanceStatus(id, step, nextStep, ACTOR)) return step.equals(from) ? null : step;
      } catch (ReadinessGateException e) {
        List<String> reasons = e.blockers().stream().map(b -> String.valueOf(b.get("title"))).toList();
        if (catalog.markStatusHeld(id, nextStep, reasons)) tellHeld(c, nextStep, reasons);
        return step.equals(from) ? null : step;
      }
      log.info("Challenge {} moved automatically {} -> {}", id, step, nextStep);
      step = nextStep;
      c = catalog.getFull(id).map(n -> (JsonNode) n).orElse(c);
    }
    return to;
  }

  /**
   * Admin-managed challenges that still set their status by hand, with what
   * switching each to automatic would do now (the migration report).
   */
  public List<Map<String, Object>> migrationReport() {
    List<Map<String, Object>> out = new ArrayList<>();
    Instant now = clock.instant();
    for (JsonNode c : catalog.listFull(Map.of("limit", "1000"), true)) {
      if (ChallengeCatalog.statusAuto(c)) continue;
      // Host-run challenges already move through their approval gates.
      if (c.path("status_schedule").path("host").asBoolean(false)) continue;
      String status = c.path("status").asText("draft");
      if ("archived".equals(status) || "deleted".equals(status)) continue;
      Instant s = time(c, "starts_at");
      Instant se = time(c, "submission_ends_at");
      Instant ve = time(c, "voting_ends_at");
      String dated = StatusSchedule.byDates(s, se, ve, now);
      String due = StatusSchedule.due(status, s, se, ve, now);
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", c.path("id").asText());
      row.put("title", c.path("title").asText(""));
      row.put("status", status);
      row.put("by_dates", dated);
      row.put("would_move_to", due);
      row.put("ahead_of_dates", dated != null
          && StatusSchedule.ORDER.indexOf(status) > StatusSchedule.ORDER.indexOf(dated));
      row.put("safe", dated != null && due == null);
      out.add(row);
    }
    return out;
  }

  /** Admins, and the host when there is one, hear once per change of what a challenge waits for. */
  private void tellHeld(JsonNode c, String to, List<String> reasons) {
    if (notifier == null) return;
    String host = signoffs == null ? null : signoffs.findByChallengeId(c.path("id").asText(""))
        .map(com.fiftythree.challenges.signoff.HostSignoffEntity::getHostEmail).orElse(null);
    try {
      notifier.lifecycleHeld(c, to, reasons, host);
    } catch (Exception e) {
      log.warn("Lifecycle hold email for {} not sent: {}", c.path("id").asText(), e.getMessage());
    }
  }

  private static List<String> toStrings(Object o) {
    List<String> out = new ArrayList<>();
    if (o instanceof List<?> l) l.forEach(x -> out.add(String.valueOf(x)));
    return out;
  }

  private static Instant time(JsonNode c, String field) {
    String v = c.path(field).asText("");
    if (v.isBlank()) return null;
    try {
      return Instant.parse(v);
    } catch (Exception e) {
      return null;
    }
  }
}
