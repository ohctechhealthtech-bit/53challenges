package com.fiftythree.challenges.automation;

import java.time.Instant;
import java.util.List;

/**
 * Where a challenge's status should be, from its dates alone (pure logic).
 *
 * <pre>
 *   before the start                      draft     (private)
 *   start  .. submission deadline         active    (entries open; voting too once it opens)
 *   deadline .. voting closes             voting
 *   after voting closes                   judging   (judges score the entries)
 *   results published                     completed (never by date: see ResultsService.publish)
 * </pre>
 *
 * <p>Status only ever moves <em>forward</em> on its own. A challenge an admin
 * marked Finished early is never reopened, and an archived one is never
 * touched. Whether a forward move actually happens is for the readiness gate
 * (see {@link StatusAutomationService}); this only says what is due.
 */
public final class StatusSchedule {

  /** In the order a challenge moves through them. */
  public static final List<String> ORDER = List.of("draft", "active", "voting", "judging", "completed", "archived");

  private StatusSchedule() {}

  /** The status the dates call for at {@code now}, or null when they cannot say (no start date). */
  public static String byDates(Instant starts, Instant submissionEnds, Instant votingEnds, Instant now) {
    if (starts == null) return null;
    if (now.isBefore(starts)) return "draft";
    if (submissionEnds == null || now.isBefore(submissionEnds)) return "active";
    if (votingEnds == null || now.isBefore(votingEnds)) return "voting";
    return "judging";
  }

  /**
   * The status to move to now, or null to stay. Forward only; an archived or
   * unknown status, or dates that say nothing, stay put.
   */
  public static String due(String current, Instant starts, Instant submissionEnds, Instant votingEnds, Instant now) {
    String target = byDates(starts, submissionEnds, votingEnds, now);
    int from = ORDER.indexOf(current);
    if (target == null || from < 0 || "archived".equals(current)) return null;
    return ORDER.indexOf(target) > from ? target : null;
  }

  /** The next scheduled change after {@code now}: what it will be and when. Null when none is due. */
  public static Next next(String current, Instant starts, Instant submissionEnds, Instant votingEnds, Instant now) {
    int from = ORDER.indexOf(current);
    if (from < 0 || "archived".equals(current) || "completed".equals(current)) return null;
    Instant[] at = {starts, submissionEnds, votingEnds};
    String[] to = {"active", "voting", "judging"};
    for (int i = 0; i < at.length; i++) {
      if (ORDER.indexOf(to[i]) <= from || at[i] == null) continue;
      if (at[i].isAfter(now)) return new Next(to[i], at[i]);
    }
    return null;
  }

  public record Next(String status, Instant at) {}
}
