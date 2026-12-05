package com.fiftythree.challenges.lifecycle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The one place that decides where a challenge is in its life, for every
 * page: the hero banner, the challenge cards, Explore and the Vote page all
 * show what this returns, and voting is accepted only when it says so.
 *
 * <p>It weighs, in this order: whether the challenge is public at all; an
 * admin's cancellation, suspension or postponement (setting
 * {@code availability}); the compliance launch gate; a host's pending
 * sign-off; published results; the voting window (with the final round, when
 * opened); and after voting, the results workflow, judging and finalists.
 *
 * <p>Times are UTC instants; {@code time_zone} is the challenge's Australian
 * IANA zone, which pages use to show the official time. A visitor's location
 * never changes a deadline.
 */
@Service
public class ChallengeLifecycle {

  private static final Logger log = LoggerFactory.getLogger(ChallengeLifecycle.class);

  public static final Set<String> AVAILABILITY = Set.of("normal", "suspended", "postponed", "cancelled");
  private static final Set<String> RESULTS_IN_PROGRESS =
      Set.of("calculating", "provisional", "tie_break_pending", "awaiting_approval", "finalized");

  private final ChallengeCatalog catalog;
  private final Clock clock;
  private LifecycleGateService gates;
  private com.fiftythree.challenges.signoff.HostSignoffService signoffs;
  private com.fiftythree.challenges.results.ResultsService results;
  private com.fiftythree.challenges.judging.local.JudgingStore judging;

  @Autowired
  public ChallengeLifecycle(ChallengeCatalog catalog) {
    this(catalog, Clock.systemUTC());
  }

  ChallengeLifecycle(ChallengeCatalog catalog, Clock clock) {
    this.catalog = catalog;
    this.clock = clock;
  }

  @Autowired(required = false)
  public void setSources(LifecycleGateService gates, com.fiftythree.challenges.signoff.HostSignoffService signoffs,
      com.fiftythree.challenges.results.ResultsService results,
      com.fiftythree.challenges.judging.local.JudgingStore judging) {
    this.gates = gates;
    this.signoffs = signoffs;
    this.results = results;
    this.judging = judging;
  }

  /** The lifecycle of a challenge by id, or empty when it does not exist. */
  public Optional<Map<String, Object>> of(String challengeId) {
    return catalog.get(challengeId).map(this::resolve);
  }

  /** Why a vote cannot be cast now, or null when voting is open. */
  public String votingRefusal(String challengeId) {
    return of(challengeId).map(l -> {
      @SuppressWarnings("unchecked")
      Map<String, Object> v = (Map<String, Object>) l.get("voting");
      return Boolean.TRUE.equals(v.get("open")) ? null : String.valueOf(v.get("reason"));
    }).orElse("This challenge could not be found.");
  }

  /**
   * Stages of a public challenge (published, open for entries, voting): any
   * of them takes entries while the time is between its start and its
   * submission deadline. Voting being open as well does not stop entries.
   */
  public static final Set<String> PUBLIC_STAGES = Set.of("published", "entry_open", "voting_open");

  /**
   * Whether a challenge takes entries now: it is public and the time is
   * between its start and its submission deadline. The dates alone decide;
   * the pauses (on hold, awaiting approval, cancelled) are checked apart.
   */
  public static boolean takesEntries(com.fiftythree.challenges.entity.ChallengeEntity c, Instant now) {
    if (c == null || !PUBLIC_STAGES.contains(c.getLifecycleStatus() == null ? "" : c.getLifecycleStatus())) return false;
    return (c.getStartsAt() == null || !now.isBefore(c.getStartsAt()))
        && (c.getSubmissionEndsAt() == null || now.isBefore(c.getSubmissionEndsAt()));
  }

  /** Stages in which no entry may be submitted, whatever the dates say. */
  public static final Set<String> ENTRY_STOPS = Set.of("cancelled", "suspended", "on_hold", "awaiting_approval");

  /** Why an entry cannot be submitted now because of the lifecycle, or null. */
  public String entryRefusal(String challengeId) {
    return of(challengeId).map(l -> ENTRY_STOPS.contains(String.valueOf(l.get("stage")))
        ? String.valueOf(l.get("message")) : null).orElse(null);
  }

  /** The lifecycle of a challenge as the catalogue returns it. */
  public Map<String, Object> resolve(JsonNode c) {
    Instant now = clock.instant();
    String id = c.path("id").asText("");
    String status = c.path("status").asText("draft");
    String zone = ChallengeCatalog.TIME_ZONES.contains(c.path("time_zone").asText(""))
        ? c.path("time_zone").asText() : ChallengeCatalog.DEFAULT_TIME_ZONE;
    JsonNode availability = c.path("availability");
    String avail = availability.path("state").asText("normal");
    if (!AVAILABILITY.contains(avail)) avail = "normal";
    String availMessage = availability.path("message").asText("").trim();

    Instant starts = time(c, "starts_at");
    Instant entriesEnd = time(c, "submission_ends_at");
    Instant votingStart = time(c, "voting_starts_at");
    if (votingStart == null) votingStart = starts;
    Instant votingEnd = time(c, "voting_ends_at");
    JsonNode gatesDone = c.path("stage_gates");
    boolean finalistsConfirmed = gatesDone.path("finalists_confirmed").asBoolean(false);
    boolean finalRound = gatesDone.path("final_round_opened").asBoolean(false);

    boolean inWindow = (votingStart == null || !now.isBefore(votingStart))
        && (votingEnd == null || now.isBefore(votingEnd));
    // The dates decide: open from the start to the submission deadline, also
    // while voting is open alongside.
    boolean entriesOpen = Set.of("active", "voting").contains(status) && (starts == null || !now.isBefore(starts))
        && (entriesEnd == null || now.isBefore(entriesEnd));

    Result r = new Result(zone, now);
    r.votingOpensAt = votingStart;
    r.votingClosesAt = votingEnd;
    r.entriesCloseAt = entriesEnd;
    r.entriesOpen = entriesOpen;

    if (!Set.of("active", "voting", "judging", "completed", "archived").contains(status)) {
      return r.stage("unavailable", "Not open yet", "neutral", "This challenge isn't open to the public yet.",
          "hidden", "This challenge is not open yet.").build();
    }
    if ("cancelled".equals(avail)) {
      r.entriesOpen = false;
      return r.stage("cancelled", "Cancelled", "danger",
          firstNonBlank(availMessage, "This challenge has been cancelled."), "hidden",
          "This challenge has been cancelled.").build();
    }
    if ("suspended".equals(avail)) {
      r.entriesOpen = false;
      return r.stage("suspended", "Temporarily paused", "warn",
          firstNonBlank(availMessage, "This challenge is temporarily paused. Please check back soon."), "hidden",
          "This challenge is temporarily paused.").build();
    }
    if (safe(() -> signoffs != null && !id.isEmpty() && signoffs.isAwaiting(id), false)) {
      r.entriesOpen = false;
      return r.stage("awaiting_approval", "Awaiting approval", "warn",
          "This challenge is waiting for final approval before it opens.", "hidden",
          "This challenge is waiting for approval.").build();
    }
    // Otherwise blocked only when an admin hid it on this site.
    if (safe(() -> gates != null && !id.isEmpty() && gates.isVoteBlocked(id), false)) {
      r.entriesOpen = false;
      return r.stage("on_hold", "On hold", "warn",
          "This challenge is paused for now. Please check back soon.", "hidden",
          "This challenge is paused for now.").build();
    }
    if ("postponed".equals(avail)) {
      // Voting is postponed; entries follow their own dates.
      r.countdownTo("Voting opens in", votingStart != null && now.isBefore(votingStart) ? votingStart : null);
      return r.stage("postponed", "Postponed", "warn",
          firstNonBlank(availMessage, "Voting has been postponed. The new dates will be announced here."),
          "hidden", "Voting has been postponed.").build();
    }

    String resultsStatus = safe(() -> results == null || id.isEmpty() ? "draft" : results.state(id).getStatus(), "draft");
    if ("published".equals(resultsStatus)) {
      r.entriesOpen = false;
      return r.stage("results_published", "Winners announced", "success",
          "The results are in. Congratulations to the winners and everyone who took part!", "read_only",
          "Voting on this challenge has closed.").scores(true).build();
    }

    // Judging, like Finished, is after voting (also when an admin sets it early).
    boolean completed = Set.of("judging", "completed", "archived").contains(status);
    if (!completed && inWindow && (!finalistsConfirmed || finalRound)) {
      r.votingOpen = true;
      r.finalistsOnly = finalRound;
      r.countdownTo("Voting closes in", votingEnd);
      return r.stage("voting_open", finalRound ? "Final round voting" : "Voting open", "success",
          finalRound ? "The finalists are in. Vote for your favourites in the final round."
              : "Public voting is open. Vote for as many entries as you like, once each.",
          "full", null).build();
    }
    if (!completed && votingStart != null && now.isBefore(votingStart)) {
      boolean upcoming = starts != null && now.isBefore(starts);
      r.countdownTo("Voting opens in", votingStart);
      if (upcoming) {
        return r.stage("upcoming", "Coming soon", "info",
            "This challenge opens soon. Get your ideas ready!", "hidden",
            "Voting on this challenge has not opened yet.").build();
      }
      return r.stage(entriesOpen ? "entries_open" : "voting_soon",
          entriesOpen ? "Open for entries" : "Voting opens soon", "info",
          "Discover the creativity of our contestants and support your favourites when voting officially begins.",
          "hidden", "Voting on this challenge has not opened yet.").build();
    }

    // After voting.
    r.entriesOpen = false;
    if (RESULTS_IN_PROGRESS.contains(resultsStatus)) {
      return r.stage("results_pending", "Results being finalised", "info",
          "Voting has closed and the results are being checked and approved. Winners will be announced here.",
          finalistsConfirmed ? "finalists" : "read_only", "Voting on this challenge has closed.").build();
    }
    boolean judges = safe(() -> judging != null && !id.isEmpty() && !judging.accepted(id).isEmpty(), false);
    if (judges && finalistsConfirmed) {
      return r.stage("judging", "Judging in progress", "info",
          "The appointed judges are reviewing the finalists. Scores and rankings stay confidential until the results are published.",
          "finalists", "Voting on this challenge has closed.").build();
    }
    if (finalistsConfirmed) {
      return r.stage("finalists", "Finalists announced", "success",
          "The finalists have been confirmed. Congratulations to everyone who made it!", "finalists",
          "Voting on this challenge has closed.").build();
    }
    if (judges) {
      return r.stage("judging", "Judging in progress", "info",
          "The appointed judges are reviewing the entries. Scores and rankings stay confidential until the results are published.",
          "read_only", "Voting on this challenge has closed.").build();
    }
    return r.stage("voting_closed", "Voting closed", "neutral",
        "Voting has closed and the votes are being validated. Thank you to everyone who voted!", "read_only",
        "Voting on this challenge has closed.").build();
  }

  // ─────────────────────────────── helpers ───────────────────────────────

  private static final class Result {
    final String zone;
    final Instant now;
    String stage;
    String label;
    String tone;
    String message;
    String gallery;
    String refusal;
    boolean votingOpen;
    boolean entriesOpen;
    boolean finalistsOnly;
    boolean scores;
    Instant votingOpensAt;
    Instant votingClosesAt;
    Instant entriesCloseAt;
    String countdownLabel;
    Instant countdownTarget;

    Result(String zone, Instant now) {
      this.zone = zone;
      this.now = now;
    }

    Result stage(String stage, String label, String tone, String message, String gallery, String refusal) {
      this.stage = stage;
      this.label = label;
      this.tone = tone;
      this.message = message;
      this.gallery = gallery;
      this.refusal = refusal;
      return this;
    }

    Result scores(boolean v) {
      this.scores = v;
      return this;
    }

    void countdownTo(String label, Instant target) {
      if (target != null && target.isAfter(now)) {
        countdownLabel = label;
        countdownTarget = target;
      }
    }

    Map<String, Object> build() {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("stage", stage);
      out.put("label", label);
      out.put("tone", tone);
      out.put("message", message);
      Map<String, Object> voting = new LinkedHashMap<>();
      voting.put("open", votingOpen);
      voting.put("opens_at", iso(votingOpensAt));
      voting.put("closes_at", iso(votingClosesAt));
      voting.put("finalists_only", finalistsOnly);
      voting.put("reason", votingOpen ? null : refusal);
      out.put("voting", voting);
      out.put("entries_open", entriesOpen);
      out.put("entries_close_at", iso(entriesCloseAt));
      // hidden | full | read_only | finalists
      out.put("gallery", gallery);
      out.put("show_scores", scores);
      out.put("time_zone", zone);
      if (countdownTarget != null) {
        out.put("countdown", Map.of("label", countdownLabel, "target", countdownTarget.toString()));
      } else {
        out.put("countdown", null);
      }
      // When this answer may change on its own: pages refresh it then.
      Instant next = null;
      for (Instant t : new Instant[] {votingOpensAt, votingClosesAt, entriesCloseAt}) {
        if (t != null && t.isAfter(now) && (next == null || t.isBefore(next))) next = t;
      }
      out.put("next_change_at", iso(next));
      out.put("server_time", now.toString());
      return out;
    }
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

  private static String iso(Instant i) {
    return i == null ? null : i.toString();
  }

  private static String firstNonBlank(String a, String b) {
    return a != null && !a.isBlank() ? a : b;
  }

  private interface Supplier<T> {
    T get() throws Exception;
  }

  /** One source failing (a table missing on an old install) must not take every page down. */
  private static <T> T safe(Supplier<T> s, T fallback) {
    try {
      return s.get();
    } catch (Exception e) {
      log.debug("Lifecycle source unavailable: {}", e.toString());
      return fallback;
    }
  }
}
