package com.fiftythree.challenges.automation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chooses finalists from the verified public vote. Pure: no database, no
 * clock, so every rule here is unit-tested directly.
 *
 * <p>Rules, all from the challenge's published settings:
 * <ul>
 *   <li>Only eligible entries count: approved, not disqualified, not from an
 *       excluded account. Ineligible entries are listed with the reason.</li>
 *   <li>The top {@code count} by verified votes qualify, or every eligible
 *       entry when there are fewer.</li>
 *   <li>Entries level on votes at the last qualifying place are separated by
 *       the published tie-break, never at random and never by an admin's pick:
 *       {@code earliest_submission}, {@code include_all_tied} (all of them
 *       go through) or {@code review}. If the tie-break cannot separate them,
 *       the result is {@code review_required} and nobody is confirmed.</li>
 *   <li>Votes the fraud checks flagged but no admin has yet confirmed are
 *       "suspicious". If counting them back could change who qualifies, the
 *       result is {@code integrity_review}: confirm or restore those votes
 *       first.</li>
 *   <li>With {@code perDivision}, each division gets its own {@code count}
 *       finalists; otherwise one list across all divisions.</li>
 * </ul>
 */
public final class FinalistSelector {

  public static final String EARLIEST_SUBMISSION = "earliest_submission";
  public static final String INCLUDE_ALL_TIED = "include_all_tied";
  public static final String REVIEW = "review";
  public static final Set<String> TIE_BREAKS = Set.of(EARLIEST_SUBMISSION, INCLUDE_ALL_TIED, REVIEW);

  public static final String CONFIRMED = "confirmed";
  public static final String REVIEW_REQUIRED = "review_required";
  public static final String INTEGRITY_REVIEW = "integrity_review";

  private FinalistSelector() {}

  /** One entry as the selector sees it. */
  public record Candidate(String entryId, long votes, long suspiciousVotes, Instant submittedAt,
      String division, String ineligibleReason) {
    boolean eligible() {
      return ineligibleReason == null || ineligibleReason.isBlank();
    }
  }

  /** One row of the published ranking. */
  public record Row(String entryId, long votes, int rank, String division, String outcome, String note) {}

  public record Result(String status, List<String> finalists, List<Row> ranking, String reason) {}

  public static Result select(List<Candidate> candidates, int count, String tieBreak, boolean perDivision) {
    if (count < 1) {
      throw new IllegalArgumentException("The finalist count must be at least 1.");
    }
    String rule = TIE_BREAKS.contains(tieBreak) ? tieBreak : EARLIEST_SUBMISSION;

    Map<String, List<Candidate>> groups = new LinkedHashMap<>();
    List<Row> rows = new ArrayList<>();
    for (Candidate c : candidates) {
      if (!c.eligible()) {
        rows.add(new Row(c.entryId(), c.votes(), 0, nz(c.division()), "ineligible", c.ineligibleReason()));
        continue;
      }
      String key = perDivision ? nz(c.division()) : "";
      groups.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
    }

    List<String> finalists = new ArrayList<>();
    List<String> reviewReasons = new ArrayList<>();
    List<String> integrityReasons = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    for (Map.Entry<String, List<Candidate>> g : groups.entrySet()) {
      Group out = selectGroup(g.getValue(), count, rule);
      String label = g.getKey().isEmpty() ? "" : " (" + g.getKey() + ")";
      finalists.addAll(out.finalists);
      rows.addAll(0, out.rows);
      if (out.review != null) reviewReasons.add(out.review + label);
      if (out.integrity != null) integrityReasons.add(out.integrity + label);
      if (out.note != null) notes.add(out.note + label);
    }
    rows.sort(Comparator.comparing(Row::division).thenComparing(r -> r.rank() == 0 ? Integer.MAX_VALUE : r.rank()));

    if (!integrityReasons.isEmpty()) {
      return new Result(INTEGRITY_REVIEW, List.of(), rows, String.join(" ", integrityReasons));
    }
    if (!reviewReasons.isEmpty()) {
      return new Result(REVIEW_REQUIRED, List.of(), rows, String.join(" ", reviewReasons));
    }
    return new Result(CONFIRMED, finalists, rows, notes.isEmpty() ? null : String.join(" ", notes));
  }

  private record Group(List<String> finalists, List<Row> rows, String review, String integrity, String note) {}

  private static Group selectGroup(List<Candidate> eligible, int count, String rule) {
    List<Candidate> sorted = new ArrayList<>(eligible);
    // Order for display among equals: earliest submission, then id, so the
    // list is stable. Qualification never depends on this order except
    // through the published earliest_submission rule below.
    sorted.sort(Comparator.comparingLong(Candidate::votes).reversed()
        .thenComparing(c -> c.submittedAt() == null ? Instant.MAX : c.submittedAt())
        .thenComparing(Candidate::entryId));

    Set<String> chosen = new LinkedHashSet<>();
    String review = null;
    String note = null;

    if (sorted.size() <= count) {
      sorted.forEach(c -> chosen.add(c.entryId()));
    } else {
      long cutVotes = sorted.get(count - 1).votes();
      List<Candidate> above = sorted.stream().filter(c -> c.votes() > cutVotes).toList();
      List<Candidate> tied = sorted.stream().filter(c -> c.votes() == cutVotes).toList();
      above.forEach(c -> chosen.add(c.entryId()));
      int slots = count - above.size();
      if (tied.size() <= slots) {
        tied.forEach(c -> chosen.add(c.entryId()));
      } else if (INCLUDE_ALL_TIED.equals(rule)) {
        tied.forEach(c -> chosen.add(c.entryId()));
        note = tied.size() + " entries tied on " + cutVotes + " votes for the last "
            + plural(slots, "place") + "; the published rule includes all of them.";
      } else if (EARLIEST_SUBMISSION.equals(rule)) {
        Instant last = tied.get(slots - 1).submittedAt();
        Instant next = tied.get(slots).submittedAt();
        if (last == null || next == null || last.equals(next)) {
          review = tied.size() + " entries tied on " + cutVotes + " votes for the last "
              + plural(slots, "place") + ", and the earliest-submission rule cannot separate them.";
        } else {
          tied.subList(0, slots).forEach(c -> chosen.add(c.entryId()));
          note = tied.size() + " entries tied on " + cutVotes + " votes for the last "
              + plural(slots, "place") + "; separated by earliest submission, as published.";
        }
      } else {
        review = tied.size() + " entries tied on " + cutVotes + " votes for the last "
            + plural(slots, "place") + "; the published rule is a review.";
      }
    }

    // Could the unconfirmed flagged votes change who qualifies? Only when the
    // list itself is settled; a pending tie is reviewed first anyway.
    String integrity = null;
    if (review == null && !chosen.isEmpty() && sorted.size() > chosen.size()) {
      long lowestIn = sorted.stream().filter(c -> chosen.contains(c.entryId()))
          .mapToLong(Candidate::votes).min().orElse(0);
      List<String> contenders = new ArrayList<>();
      for (Candidate c : sorted) {
        if (!chosen.contains(c.entryId()) && c.suspiciousVotes() > 0
            && c.votes() + c.suspiciousVotes() >= lowestIn) {
          contenders.add(c.entryId());
        }
      }
      if (!contenders.isEmpty()) {
        integrity = plural(contenders.size(), "entry") + " outside the finalists would reach the cut-off ("
            + lowestIn + " votes) if flagged votes still awaiting review were counted. "
            + "Confirm or restore those votes, then recheck.";
      }
    }

    List<Row> rows = new ArrayList<>();
    int rank = 0;
    long prev = Long.MIN_VALUE;
    for (int i = 0; i < sorted.size(); i++) {
      Candidate c = sorted.get(i);
      if (c.votes() != prev) {
        rank = i + 1;
        prev = c.votes();
      }
      boolean in = chosen.contains(c.entryId());
      String outcome = review != null && !in && c.votes() == sorted.get(Math.min(count, sorted.size()) - 1).votes()
          ? "tied" : in ? "finalist" : "not_selected";
      rows.add(new Row(c.entryId(), c.votes(), rank, nz(c.division()), outcome,
          c.suspiciousVotes() > 0 ? c.suspiciousVotes() + " flagged votes awaiting review" : null));
    }
    List<String> ordered = sorted.stream().map(Candidate::entryId).filter(chosen::contains).toList();
    return new Group(review == null ? ordered : List.of(), rows, review, integrity, note);
  }

  private static String plural(int n, String word) {
    return n + " " + (n == 1 ? word : word.endsWith("y") ? word.substring(0, word.length() - 1) + "ies" : word + "s");
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
