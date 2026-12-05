package com.fiftythree.challenges.automation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.readiness.StageGateGuard;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * For the management screens: where a challenge is, how it is managed, what
 * comes next, and in plain words what it is waiting for and what to do.
 * Read-only: it evaluates gates and readiness silently and changes nothing.
 *
 * <p>The public stage shown on the site (hero, cards, Explore, Vote page) is
 * {@link com.fiftythree.challenges.lifecycle.ChallengeLifecycle}; this report
 * carries it too, so admins see exactly what visitors see.
 */
@Service
public class LifecycleMonitor {

  private static final Logger log = LoggerFactory.getLogger(LifecycleMonitor.class);
  private static final DateTimeFormatter WHEN =
      DateTimeFormatter.ofPattern("EEE d MMM yyyy, h:mm a z", Locale.ENGLISH);

  /** The host lifecycle gate a challenge passes next, and what it is waiting for in words. */
  private static final Map<String, String[]> HOST_NEXT = Map.of(
      "draft", new String[] {"draft_to_review", "Waiting for the host to submit the challenge for review"},
      "in_review", new String[] {"review_to_approved", "Waiting for challenge approval"},
      "approved", new String[] {"approved_to_published", "Waiting for approval to publish"},
      "published", new String[] {"entry_open", "Waiting for registration opening date"},
      "entry_open", new String[] {"voting_open", "Waiting for the submission deadline"});

  private final ChallengeCatalog catalog;
  private final Clock clock;
  private StageGateGuard guard;
  private com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle;
  private com.fiftythree.challenges.lifecycle.GateEvaluator gates;
  private com.fiftythree.challenges.entity.ChallengeRepository challenges;
  private com.fiftythree.challenges.results.ResultsService results;
  private com.fiftythree.challenges.judging.local.JudgingStore judging;
  private FinalistSelectionRepository selections;

  @Autowired
  public LifecycleMonitor(ChallengeCatalog catalog) {
    this(catalog, Clock.systemUTC());
  }

  LifecycleMonitor(ChallengeCatalog catalog, Clock clock) {
    this.catalog = catalog;
    this.clock = clock;
  }

  @Autowired(required = false)
  public void setSources(StageGateGuard guard, com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle,
      com.fiftythree.challenges.lifecycle.GateEvaluator gates,
      com.fiftythree.challenges.entity.ChallengeRepository challenges,
      com.fiftythree.challenges.results.ResultsService results,
      com.fiftythree.challenges.judging.local.JudgingStore judging, FinalistSelectionRepository selections) {
    this.guard = guard;
    this.lifecycle = lifecycle;
    this.gates = gates;
    this.challenges = challenges;
    this.results = results;
    this.judging = judging;
    this.selections = selections;
  }

  /** The report for one challenge; {@code deep} adds judging progress (reads every score). */
  public Map<String, Object> report(String challengeId, boolean deep) {
    JsonNode c = catalog.getFull(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    return report(c, deep);
  }

  public Map<String, Object> report(JsonNode c, boolean deep) {
    Instant now = clock.instant();
    String id = c.path("id").asText();
    String status = c.path("status").asText("draft");
    JsonNode sched = c.path("status_schedule");
    String mode = sched.path("mode").asText(ChallengeCatalog.MANUAL);
    boolean host = sched.path("host").asBoolean(false);
    ZoneId zone = ChallengeCatalog.zoneOf(c);
    if (zone.equals(java.time.ZoneOffset.UTC)) zone = ZoneId.of(ChallengeCatalog.DEFAULT_TIME_ZONE);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", id);
    out.put("title", c.path("title").asText(""));
    out.put("status", status);
    out.put("mode", mode);
    out.put("mode_label", ChallengeCatalog.modeLabel(mode));
    out.put("host", host);
    if (lifecycle != null) {
      try {
        Map<String, Object> pub = lifecycle.resolve(c);
        out.put("public_stage", pub.get("stage"));
        out.put("public_label", pub.get("label"));
      } catch (Exception e) {
        log.debug("Public stage for {} unavailable: {}", id, e.getMessage());
      }
    }
    if (sched.has("next_status")) {
      out.put("next_status", sched.path("next_status").asText());
      out.put("next_at", sched.path("next_at").asText());
    }

    List<Map<String, Object>> conditions = new ArrayList<>();
    List<String> waiting = new ArrayList<>();
    JsonNode hold = sched.path("hold");
    String avail = c.path("availability").path("state").asText("normal");

    if (!hold.isMissingNode()) {
      waiting.add("Held in Draft by " + hold.path("by").asText("an admin") + ": " + hold.path("reason").asText(""));
    }
    if (!"normal".equals(avail)) {
      waiting.add("Paused: public availability is " + avail + ". Set it back to Normal to continue.");
    }
    if (ChallengeCatalog.MANUAL.equals(mode) && !host && !"completed".equals(status) && !"archived".equals(status)) {
      waiting.add("Manual mode: the next stage change needs an administrator.");
    }

    Instant starts = time(c, "starts_at");
    Instant deadline = time(c, "submission_ends_at");
    Instant votingEnds = time(c, "voting_ends_at");
    if (starts == null) condition(conditions, waiting, "dates", "Schedule", false, "Set a start date.");
    else if (deadline != null && votingEnds != null && votingEnds.isBefore(deadline)) {
      condition(conditions, waiting, "dates", "Schedule", false, "Voting closes before the submission deadline.");
    }

    // Host-run: the lifecycle gate it passes next.
    if (host && gates != null && challenges != null) {
      challenges.findById(id).ifPresent(e -> {
        String[] next = HOST_NEXT.get(e.getLifecycleStatus() == null ? "draft" : e.getLifecycleStatus());
        if (next == null) return;
        try {
          var ev = gates.evaluate(id, next[0], gates.toChallengeData(e));
          for (var cond : ev.conditions()) {
            condition(conditions, waiting, "gate:" + cond.check(), cond.description(), cond.passed(),
                "Waiting for: " + cond.description());
          }
          if (!ev.blockingFindingIds().isEmpty()) {
            condition(conditions, waiting, "findings", "Compliance findings", false,
                "Waiting for " + ev.blockingFindingIds().size() + " open compliance finding(s) to be resolved");
          }
          if (ev.canPass() && "draft in_review approved".contains(e.getLifecycleStatus() == null ? "draft" : e.getLifecycleStatus())) {
            waiting.add(next[1]);
          }
        } catch (Exception ex) {
          log.debug("Gate evaluation for {} failed: {}", id, ex.getMessage());
        }
      });
    }

    switch (status) {
      case "draft" -> {
        if (starts != null && now.isBefore(starts)) waiting.add("Waiting for registration opening date (" + fmt(starts, zone) + ")");
        readiness(c, conditions, waiting, "draft", "active", mode);
      }
      case "active" -> {
        if (deadline != null && now.isBefore(deadline)) waiting.add("Entries open; waiting for the submission deadline (" + fmt(deadline, zone) + ")");
        readiness(c, conditions, waiting, "active", "voting", mode);
      }
      case "voting" -> {
        if (votingEnds != null && now.isBefore(votingEnds)) waiting.add("Public voting open; waiting for voting to close (" + fmt(votingEnds, zone) + ")");
        else if (votingEnds == null) condition(conditions, waiting, "voting_end", "Voting close date", false, "Set when voting closes.");
      }
      case "judging", "completed" -> afterVoting(c, id, conditions, waiting, deep);
      case "archived" -> waiting.add("Archived: nothing further happens.");
      default -> { }
    }

    JsonNode held = sched.path("held");
    if (!held.isMissingNode() && hold.isMissingNode()) {
      out.put("held_to", held.path("to").asText());
    }
    out.put("conditions", conditions);
    out.put("waiting", waiting);
    out.put("next_action", waiting.isEmpty() ? "Nothing to do: it moves on by itself on its next date." : waiting.get(0));
    return out;
  }

  private void readiness(JsonNode c, List<Map<String, Object>> conditions, List<String> waiting,
      String from, String to, String mode) {
    if (guard == null) return;
    try {
      boolean approvals = ChallengeCatalog.APPROVAL_GATED.equals(mode);
      List<String> blockers = guard.wouldBlock(c, from, to, approvals);
      if (blockers.isEmpty()) {
        condition(conditions, waiting, "readiness", "Readiness for the next stage", true, null);
      }
      for (String b : blockers) {
        condition(conditions, waiting, "readiness:" + b, b, false, "Waiting for: " + b);
      }
    } catch (Exception e) {
      log.debug("Readiness check for {} failed: {}", c.path("id").asText(), e.getMessage());
    }
  }

  private void afterVoting(JsonNode c, String id, List<Map<String, Object>> conditions, List<String> waiting, boolean deep) {
    boolean automationOn = c.path("automation").path("enabled").asBoolean(false);
    boolean confirmed = c.path("stage_gates").path("finalists_confirmed").asBoolean(false);
    String selection = selections == null ? null
        : selections.findById(id).map(FinalistSelectionEntity::getStatus).orElse(null);
    if (FinalistSelector.REVIEW_REQUIRED.equals(selection)) {
      condition(conditions, waiting, "finalists", "Finalists", false, "Waiting for an admin decision on a tie at the finalist cut-off");
    } else if (FinalistSelector.INTEGRITY_REVIEW.equals(selection)) {
      condition(conditions, waiting, "finalists", "Finalists", false, "Waiting for review of flagged votes before finalists are chosen");
    } else if (!confirmed) {
      condition(conditions, waiting, "finalists", "Finalists", false, automationOn
          ? "Waiting for the vote to be frozen and the finalists chosen"
          : "Waiting for finalist confirmation");
    } else {
      condition(conditions, waiting, "finalists", "Finalists confirmed", true, null);
    }

    if (deep && confirmed && judging != null) {
      try {
        var round = judging.round(id);
        var judges = round.accepted();
        long scope = round.entries().stream().filter(e -> Boolean.TRUE.equals(e.getIsFinalist())).count();
        if (scope == 0) scope = round.entries().size();
        long outstanding = 0;
        for (var a : judges) outstanding += Math.max(0, scope - round.scoredBy(a.getJudgeProfileId()));
        if (judges.isEmpty()) {
          condition(conditions, waiting, "judging", "Judging", false, "Waiting for sufficient judging capacity (no judges accepted)");
        } else if (outstanding > 0) {
          condition(conditions, waiting, "judging", "Judging", false, "Waiting for " + outstanding
              + " outstanding judge assessment" + (outstanding == 1 ? "" : "s"));
        } else {
          condition(conditions, waiting, "judging", "Judging complete", true, null);
        }
      } catch (Exception e) {
        log.debug("Judging progress for {} unavailable: {}", id, e.getMessage());
      }
    }

    if (results != null) {
      var st = results.state(id);
      String r = st.getStatus() == null ? "draft" : st.getStatus();
      String text = switch (r) {
        case "draft", "calculating" -> "Waiting for the results to be calculated";
        case "provisional" -> "Waiting for first result approval (submit the provisional results)";
        case "tie_break_pending" -> "Waiting for a tie-break decision";
        case "awaiting_approval" -> "Waiting for second independent administrator approval"
            + (st.getSubmittedBy() == null ? "" : " (submitted by " + st.getSubmittedBy() + ")");
        case "finalized" -> "Results approved and awaiting publication";
        default -> null;
      };
      condition(conditions, waiting, "results", "published".equals(r) ? "Results published" : "Results",
          "published".equals(r), text);
    }
  }

  private static void condition(List<Map<String, Object>> conditions, List<String> waiting, String key,
      String label, boolean met, String waitingText) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("key", key);
    m.put("label", label);
    m.put("met", met);
    if (!met && waitingText != null) {
      m.put("waiting", waitingText);
      waiting.add(waitingText);
    }
    conditions.add(m);
  }

  /**
   * What switching an existing challenge to {@code mode} would find and do,
   * shown before anyone confirms. Changes nothing.
   */
  public Map<String, Object> preview(String challengeId, String mode) {
    if (!ChallengeCatalog.LIFECYCLE_MODES.contains(mode)) {
      throw new IllegalArgumentException("Lifecycle mode must be manual, automatic or approval_gated.");
    }
    JsonNode c = catalog.getFull(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    Instant now = clock.instant();
    String status = c.path("status").asText("draft");
    Instant s = time(c, "starts_at");
    Instant se = time(c, "submission_ends_at");
    Instant ve = time(c, "voting_ends_at");
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", mode);
    out.put("current_mode", c.path("status_schedule").path("mode").asText(ChallengeCatalog.MANUAL));
    out.put("status", status);
    String dated = StatusSchedule.byDates(s, se, ve, now);
    out.put("by_dates", dated);
    String due = ChallengeCatalog.MANUAL.equals(mode) ? null : StatusSchedule.due(status, s, se, ve, now);
    out.put("would_move_to", due);
    StatusSchedule.Next next = StatusSchedule.next(status, s, se, ve, now);
    if (next != null) {
      out.put("next_status", next.status());
      out.put("next_at", next.at().toString());
    }

    List<String> problems = new ArrayList<>();
    if (s == null) problems.add("No start date: nothing can be scheduled.");
    if (se == null) problems.add("No submission deadline: it would stay Open until one is set.");
    if (ve == null) problems.add("No voting close date: voting would never finish by itself.");
    if (se != null && ve != null && ve.isBefore(se)) problems.add("Voting closes before the submission deadline.");
    if (c.path("time_zone").asText("").isBlank()) {
      problems.add("No challenge time zone: dates keep their old reading; set one in the challenge form.");
    }
    out.put("schedule_problems", problems);

    List<String> outstanding = new ArrayList<>();
    String target = due != null ? StatusSchedule.ORDER.get(StatusSchedule.ORDER.indexOf(status) + 1)
        : next != null ? next.status() : null;
    if (guard != null && target != null && !java.util.Set.of("judging", "completed").contains(target)) {
      try {
        outstanding.addAll(guard.wouldBlock(c, status, target, ChallengeCatalog.APPROVAL_GATED.equals(mode)));
      } catch (Exception e) {
        log.debug("Readiness preview for {} failed: {}", challengeId, e.getMessage());
      }
    }
    out.put("outstanding", outstanding);
    out.put("ahead_of_dates", dated != null
        && StatusSchedule.ORDER.indexOf(status) > StatusSchedule.ORDER.indexOf(dated));

    String effect;
    if (ChallengeCatalog.MANUAL.equals(mode)) {
      effect = "Status stays " + name(status) + " and changes only when an administrator sets it. Readiness, voting "
          + "integrity, scoring and result approval rules still apply.";
    } else if (due != null && outstanding.isEmpty()) {
      effect = "Moves to " + name(due) + " within a minute of saving.";
    } else if (due != null) {
      effect = "Due to move to " + name(due) + ", but waits until the " + outstanding.size()
          + " outstanding item(s) are resolved.";
    } else if (Boolean.TRUE.equals(out.get("ahead_of_dates"))) {
      effect = "Stays " + name(status) + ": status never moves backward.";
    } else {
      effect = next == null ? "Nothing changes now." : "Nothing changes now; it moves to " + name(next.status()) + " on " + fmt(next.at(), zoneFor(c)) + ".";
    }
    out.put("effect", effect);
    out.put("unchanged", List.of(
        "Entries, votes, judging scores and results already recorded are kept as they are.",
        "No email already sent is sent again, and nothing that already happened is repeated.",
        c.path("automation").path("enabled").asBoolean(false)
            ? "Automatic voting close and finalist selection stay on, as before."
            : "Automatic voting close and finalist selection stay off; this changes status only."));
    return out;
  }

  /** The status names the admin screens use. */
  static String name(String status) {
    return switch (status == null ? "" : status) {
      case "active" -> "Open";
      case "voting" -> "Voting";
      case "judging" -> "Judging";
      case "completed" -> "Finished";
      case "archived" -> "Archived";
      default -> "Draft";
    };
  }

  private static ZoneId zoneFor(JsonNode c) {
    ZoneId z = ChallengeCatalog.zoneOf(c);
    return z.equals(java.time.ZoneOffset.UTC) ? ZoneId.of(ChallengeCatalog.DEFAULT_TIME_ZONE) : z;
  }

  private static String fmt(Instant t, ZoneId zone) {
    return WHEN.format(t.atZone(zone));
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
