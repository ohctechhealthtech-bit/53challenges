package com.fiftythree.challenges.automation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * Admin side of the voting-close and finalist automation (adminChallenge proxy).
 *
 * <pre>
 *   automation.get           {challengeId}          settings, frozen vote, finalist selection, job runs
 *   automation.recheck       {challengeId, reason}  re-freeze after vote reviews, select again
 *   automation.include_tied  {challengeId, reason}  settle an unresolved tie: all tied entries go through
 *   automation.retry         {challengeId}          re-queue steps that gave up
 *   status.migration         {}                     challenges still on hand-set status, and what
 *                                                   switching each to automatic would do now
 *   status.enable            {challengeIds[], mode?} switch those challenges to automatic (or
 *                                                   approval_gated) status
 *   lifecycle.report         {challengeId}          stage, mode, next stage, what it waits for, next action
 *   lifecycle.preview        {challengeId, mode}    what switching to that mode would find and do
 * </pre>
 *
 * There is deliberately no action to pick or drop a finalist by hand.
 */
@Component
public class AutomationAdminActions {

  public static final Set<String> ACTIONS = Set.of("automation.get", "automation.recheck",
      "automation.include_tied", "automation.retry", "status.migration", "status.enable",
      "lifecycle.report", "lifecycle.preview");

  private LifecycleMonitor monitor;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setMonitor(LifecycleMonitor monitor) {
    this.monitor = monitor;
  }

  private StatusAutomationService status;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setStatus(StatusAutomationService status) {
    this.status = status;
  }

  private final CompetitionAutomationService automation;
  private final ChallengeCatalog catalog;
  private final VoteSnapshotRepository snapshots;
  private final FinalistSelectionRepository selections;
  private final JobRunRepository runs;
  private final EntryQueryRepository entries;
  private final ObjectMapper mapper;

  public AutomationAdminActions(CompetitionAutomationService automation, ChallengeCatalog catalog,
      VoteSnapshotRepository snapshots, FinalistSelectionRepository selections, JobRunRepository runs,
      EntryQueryRepository entries, ObjectMapper mapper) {
    this.automation = automation;
    this.catalog = catalog;
    this.snapshots = snapshots;
    this.selections = selections;
    this.runs = runs;
    this.entries = entries;
    this.mapper = mapper;
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  public ResponseEntity<?> handle(String action, Map<String, Object> p, String actor) {
    if (action.startsWith("status.")) return handleStatus(action, p, actor);
    if (action.startsWith("lifecycle.")) return handleLifecycle(action, p);
    String challengeId = str(p.get("challengeId") != null ? p.get("challengeId") : p.get("challenge_id"));
    if (challengeId.isEmpty()) return fail(400, "VALIDATION", "Choose a challenge.");
    try {
      switch (action) {
        case "automation.recheck" -> automation.recheck(challengeId, str(p.get("reason")), actor);
        case "automation.include_tied" -> automation.includeAllTied(challengeId, str(p.get("reason")), actor);
        case "automation.retry" -> automation.retry(challengeId, actor);
        default -> { /* automation.get */ }
      }
      return ok(view(challengeId));
    } catch (ObjectOptimisticLockingFailureException e) {
      return fail(409, "CONFLICT", "Someone else changed this at the same moment. Reload and try again.");
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  /**
   * Migration of hand-set challenges to automatic status, one admin decision
   * per challenge. Switching on never moves a challenge backward; a challenge
   * whose dates are past its status moves forward within a minute, through
   * the readiness gate, which the report says before anyone switches.
   */
  private ResponseEntity<?> handleStatus(String action, Map<String, Object> p, String actor) {
    if (status == null) return fail(503, "UNAVAILABLE", "Automatic status is not running on this server.");
    try {
      if ("status.enable".equals(action)) {
        Object raw = p.get("challengeIds") != null ? p.get("challengeIds") : p.get("challenge_ids");
        if (!(raw instanceof List<?> ids) || ids.isEmpty()) {
          throw new IllegalArgumentException("Choose the challenges to switch to automatic status.");
        }
        List<String> done = new ArrayList<>();
        for (Object o : ids.stream().limit(200).toList()) {
          String id = str(o);
          if (id.isEmpty()) continue;
          String mode = str(p.get("mode")).isEmpty() ? ChallengeCatalog.AUTOMATIC : str(p.get("mode"));
          if (ChallengeCatalog.MANUAL.equals(mode)) {
            throw new IllegalArgumentException("Use the challenge form to switch a challenge to manual, with a reason.");
          }
          catalog.update(id, Map.of("status_auto", Map.of("mode", mode),
              "status_reason", "Converted from the hand-set list"), actor).ifPresent(c -> done.add(id));
        }
        return ok(Map.of("enabled", done, "challenges", status.migrationReport()));
      }
      return ok(Map.of("challenges", status.migrationReport()));
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  private ResponseEntity<?> handleLifecycle(String action, Map<String, Object> p) {
    if (monitor == null) return fail(503, "UNAVAILABLE", "The lifecycle monitor is not running on this server.");
    String challengeId = str(p.get("challengeId") != null ? p.get("challengeId") : p.get("challenge_id"));
    if (challengeId.isEmpty()) return fail(400, "VALIDATION", "Choose a challenge.");
    try {
      if ("lifecycle.preview".equals(action)) {
        return ok(monitor.preview(challengeId, str(p.get("mode"))));
      }
      return ok(monitor.report(challengeId, true));
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  Map<String, Object> view(String challengeId) {
    JsonNode c = catalog.get(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("enabled", CompetitionAutomationService.enabled(c));
    out.put("time_zone", c.path("time_zone").asText(""));
    out.put("voting_end_date", c.path("voting_end_date").asText(""));
    out.put("finalists_config", c.path("finalists"));

    Map<String, EntryEntity> byId = new HashMap<>();
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) byId.put(e.getId(), e);

    snapshots.findById(challengeId).ifPresentOrElse(s -> {
      Map<String, Object> snap = new LinkedHashMap<>();
      snap.put("frozen_at", s.getFrozenAt());
      snap.put("total_valid", s.getTotalValid());
      snap.put("total_excluded", s.getTotalExcluded());
      snap.put("awaiting_review", sum(automation.parse(s.getExcludedTotals())));
      snap.put("hash", s.getSnapshotHash());
      out.put("snapshot", snap);
    }, () -> out.put("snapshot", null));

    selections.findById(challengeId).ifPresentOrElse(s -> {
      Map<String, Object> sel = new LinkedHashMap<>();
      sel.put("version", s.getVersion());
      sel.put("status", s.getStatus());
      sel.put("finalist_count", s.getFinalistCount());
      sel.put("tie_break", s.getTieBreak());
      sel.put("reason", s.getReason());
      sel.put("selected_at", s.getSelectedAt());
      sel.put("confirmed_at", s.getConfirmedAt());
      sel.put("confirmed_by", s.getConfirmedBy());
      List<Map<String, Object>> ranking = new ArrayList<>();
      for (JsonNode r : automation.array(s.getRanking())) {
        EntryEntity e = byId.get(r.path("entryId").asText());
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("entry_id", r.path("entryId").asText());
        row.put("title", e == null ? "(removed entry)" : nz(e.getTitle()));
        row.put("entrant_name", e == null ? "" : nz(e.getCreatorName()));
        row.put("division", r.path("division").asText(""));
        row.put("votes", r.path("votes").asLong());
        row.put("rank", r.path("rank").asInt());
        row.put("outcome", r.path("outcome").asText());
        row.put("note", r.path("note").isNull() ? null : r.path("note").asText(null));
        ranking.add(row);
      }
      sel.put("ranking", ranking);
      out.put("selection", sel);
    }, () -> out.put("selection", null));

    List<Map<String, Object>> jobs = new ArrayList<>();
    for (JobRunEntity r : runs.forKey(challengeId)) {
      Map<String, Object> j = new LinkedHashMap<>();
      j.put("job", r.getJob());
      j.put("status", r.getStatus());
      j.put("attempts", r.getAttempts());
      j.put("finished_at", r.getFinishedAt());
      j.put("next_attempt_at", r.getNextAttemptAt());
      j.put("last_error", r.getLastError());
      jobs.add(j);
    }
    out.put("jobs", jobs);
    return out;
  }

  private static long sum(JsonNode o) {
    long t = 0;
    var it = o.fields();
    while (it.hasNext()) t += it.next().getValue().asLong(0);
    return t;
  }

  private static ResponseEntity<?> ok(Object data) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("data", data);
    return ResponseEntity.ok(out);
  }

  private static ResponseEntity<?> fail(int status, String code, String message) {
    return ResponseEntity.status(status).body(Map.of("ok", false, "error", Map.of("code", code, "message", message)));
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }

  private static String nz(String v) {
    return v == null ? "" : v;
  }
}
