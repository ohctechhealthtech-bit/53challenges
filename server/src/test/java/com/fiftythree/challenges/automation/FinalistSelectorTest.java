package com.fiftythree.challenges.automation;

import static com.fiftythree.challenges.automation.FinalistSelector.CONFIRMED;
import static com.fiftythree.challenges.automation.FinalistSelector.EARLIEST_SUBMISSION;
import static com.fiftythree.challenges.automation.FinalistSelector.INCLUDE_ALL_TIED;
import static com.fiftythree.challenges.automation.FinalistSelector.INTEGRITY_REVIEW;
import static com.fiftythree.challenges.automation.FinalistSelector.REVIEW;
import static com.fiftythree.challenges.automation.FinalistSelector.REVIEW_REQUIRED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fiftythree.challenges.automation.FinalistSelector.Candidate;
import com.fiftythree.challenges.automation.FinalistSelector.Result;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Finalist selection from the verified vote: spec scenarios 1 to 7. */
class FinalistSelectorTest {

  private static final Instant T0 = Instant.parse("2027-03-01T00:00:00Z");

  private static Candidate c(String id, long votes) {
    return new Candidate(id, votes, 0, T0.plusSeconds(id.hashCode() & 0xffff), "", null);
  }

  private static Candidate c(String id, long votes, int minute) {
    return new Candidate(id, votes, 0, T0.plusSeconds(minute * 60L), "", null);
  }

  /** e1 has 100 votes, e2 99 ... */
  private static List<Candidate> descending(int n) {
    List<Candidate> list = new ArrayList<>();
    for (int i = 1; i <= n; i++) list.add(c("e" + i, 101 - i, i));
    return list;
  }

  @Test
  void moreThanTenEligibleTakesTheTopTen() {
    Result r = FinalistSelector.select(descending(15), 10, EARLIEST_SUBMISSION, false);
    assertEquals(CONFIRMED, r.status());
    assertEquals(List.of("e1", "e2", "e3", "e4", "e5", "e6", "e7", "e8", "e9", "e10"), r.finalists());
  }

  @Test
  void fewerThanTenEligibleTakesEveryone() {
    Result r = FinalistSelector.select(descending(6), 10, EARLIEST_SUBMISSION, false);
    assertEquals(CONFIRMED, r.status());
    assertEquals(6, r.finalists().size());
  }

  @Test
  void exactlyTenEligibleTakesAllTen() {
    Result r = FinalistSelector.select(descending(10), 10, EARLIEST_SUBMISSION, false);
    assertEquals(CONFIRMED, r.status());
    assertEquals(10, r.finalists().size());
  }

  @Test
  void zeroVoteEntriesStillQualifyWhenThereAreFewerThanTheCount() {
    List<Candidate> list = List.of(c("a", 0, 1), c("b", 0, 2));
    assertEquals(List.of("a", "b"), FinalistSelector.select(list, 10, REVIEW, false).finalists());
  }

  /** Three entries level for the last two places. */
  private static List<Candidate> tieAtTheCutOff() {
    List<Candidate> list = new ArrayList<>(descending(8));   // e1..e8: 100..93
    list.add(c("late", 50, 30));
    list.add(c("early", 50, 10));
    list.add(c("middle", 50, 20));
    list.add(c("e12", 10, 40));
    return list;
  }

  @Test
  void aTieAtTheCutOffIsSettledByEarliestSubmissionWhenPublished() {
    Result r = FinalistSelector.select(tieAtTheCutOff(), 10, EARLIEST_SUBMISSION, false);
    assertEquals(CONFIRMED, r.status());
    assertEquals(10, r.finalists().size());
    assertTrue(r.finalists().containsAll(List.of("early", "middle")));
    assertFalse(r.finalists().contains("late"));
    assertTrue(r.reason().contains("earliest submission"));
  }

  @Test
  void aTieAtTheCutOffIncludesEveryTiedEntryWhenThatIsTheRule() {
    Result r = FinalistSelector.select(tieAtTheCutOff(), 10, INCLUDE_ALL_TIED, false);
    assertEquals(CONFIRMED, r.status());
    assertEquals(11, r.finalists().size());
  }

  @Test
  void aTieAtTheCutOffGoesToReviewWhenThatIsTheRule() {
    Result r = FinalistSelector.select(tieAtTheCutOff(), 10, REVIEW, false);
    assertEquals(REVIEW_REQUIRED, r.status());
    assertTrue(r.finalists().isEmpty(), "an unconfirmed list is never published");
  }

  @Test
  void aTieTheRuleCannotSeparateGoesToReviewNotToChance() {
    List<Candidate> list = new ArrayList<>(descending(9));
    list.add(new Candidate("x", 40, 0, T0, "", null));
    list.add(new Candidate("y", 40, 0, T0, "", null));   // same second as x
    Result r = FinalistSelector.select(list, 10, EARLIEST_SUBMISSION, false);
    assertEquals(REVIEW_REQUIRED, r.status());
    assertTrue(r.reason().contains("cannot separate"));
  }

  @Test
  void aTieBelowTheCutOffChangesNothing() {
    List<Candidate> list = new ArrayList<>(descending(10));
    list.add(c("x", 5, 50));
    list.add(c("y", 5, 51));
    Result r = FinalistSelector.select(list, 10, REVIEW, false);
    assertEquals(CONFIRMED, r.status());
    assertFalse(r.finalists().contains("x"));
  }

  @Test
  void flaggedVotesThatCouldChangeTheListHoldItForReview() {
    List<Candidate> list = new ArrayList<>(descending(10));      // lowest finalist: e10 with 91
    list.add(new Candidate("flagged", 80, 15, T0, "", null));    // 80 + 15 = 95 >= 91
    Result r = FinalistSelector.select(list, 10, EARLIEST_SUBMISSION, false);
    assertEquals(INTEGRITY_REVIEW, r.status());
    assertTrue(r.finalists().isEmpty());
  }

  @Test
  void flaggedVotesThatCannotChangeTheListDoNotHoldIt() {
    List<Candidate> list = new ArrayList<>(descending(10));
    list.add(new Candidate("flagged", 20, 15, T0, "", null));    // 35 < 91
    assertEquals(CONFIRMED, FinalistSelector.select(list, 10, EARLIEST_SUBMISSION, false).status());
  }

  @Test
  void aDisqualifiedEntryInTheTopTenIsSkippedAndTheNextOneQualifies() {
    List<Candidate> list = new ArrayList<>(descending(12));
    list.set(2, new Candidate("e3", 98, 0, T0, "", "Disqualified"));
    Result r = FinalistSelector.select(list, 10, EARLIEST_SUBMISSION, false);
    assertEquals(CONFIRMED, r.status());
    assertFalse(r.finalists().contains("e3"));
    assertTrue(r.finalists().contains("e11"));
    assertTrue(r.ranking().stream().anyMatch(row -> row.entryId().equals("e3") && row.outcome().equals("ineligible")));
  }

  @Test
  void perDivisionSelectsTheCountInEachDivisionOnlyWhenConfigured() {
    List<Candidate> list = new ArrayList<>();
    for (int i = 1; i <= 4; i++) list.add(new Candidate("k" + i, 50 - i, 0, T0.plusSeconds(i), "children", null));
    for (int i = 1; i <= 4; i++) list.add(new Candidate("a" + i, 100 - i, 0, T0.plusSeconds(i), "adults", null));
    Result split = FinalistSelector.select(list, 2, EARLIEST_SUBMISSION, true);
    assertEquals(CONFIRMED, split.status());
    assertTrue(split.finalists().containsAll(List.of("k1", "k2", "a1", "a2")));
    assertEquals(4, split.finalists().size());

    Result one = FinalistSelector.select(list, 2, EARLIEST_SUBMISSION, false);
    assertEquals(List.of("a1", "a2"), one.finalists(), "one list across divisions unless configured");
  }

  @Test
  void theResultDoesNotDependOnTheOrderEntriesArriveIn() {
    List<Candidate> list = tieAtTheCutOff();
    Result a = FinalistSelector.select(list, 10, EARLIEST_SUBMISSION, false);
    List<Candidate> shuffled = new ArrayList<>(list);
    Collections.reverse(shuffled);
    Result b = FinalistSelector.select(shuffled, 10, EARLIEST_SUBMISSION, false);
    assertEquals(a.finalists(), b.finalists());
  }

  @Test
  void aCountBelowOneIsRefused() {
    assertThrows(IllegalArgumentException.class, () -> FinalistSelector.select(descending(3), 0, REVIEW, false));
  }
}
