package com.fiftythree.challenges.automation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Status follows the dates, forward only. */
class StatusScheduleTest {

  private static final Instant START = Instant.parse("2027-03-01T00:00:00Z");
  private static final Instant DEADLINE = Instant.parse("2027-03-15T00:00:00Z");
  private static final Instant VOTING_ENDS = Instant.parse("2027-03-31T13:00:00Z");

  private static String due(String current, String now) {
    return StatusSchedule.due(current, START, DEADLINE, VOTING_ENDS, Instant.parse(now));
  }

  @Test
  void eachDateMovesTheStatusOnInTurn() {
    assertNull(due("draft", "2027-02-28T23:59:59Z"));
    assertEquals("active", due("draft", "2027-03-01T00:00:00Z"));
    assertEquals("voting", due("active", "2027-03-15T00:00:00Z"));
    assertEquals("judging", due("voting", "2027-03-31T13:00:00Z"));
    assertNull(due("judging", "2027-05-01T00:00:00Z"), "Finished comes with the results");
    assertNull(due("completed", "2027-05-01T00:00:00Z"));
  }

  @Test
  void neverMovesBackward() {
    // Finished early by hand while the dates still say voting: stays finished.
    assertNull(due("completed", "2027-03-20T00:00:00Z"));
    assertNull(due("voting", "2027-03-02T00:00:00Z"));
  }

  @Test
  void archivedAndUnknownStatusesAreLeftAlone() {
    assertNull(due("archived", "2027-04-01T00:00:00Z"));
    assertNull(due("deleted", "2027-04-01T00:00:00Z"));
  }

  @Test
  void aChallengeSwitchedOnLateIsDueStraightForTheStageItsDatesAreIn() {
    assertEquals("judging", due("draft", "2027-04-01T00:00:00Z"));
  }

  @Test
  void withoutAStartDateNothingIsDue() {
    assertNull(StatusSchedule.due("draft", null, DEADLINE, VOTING_ENDS, Instant.parse("2027-04-01T00:00:00Z")));
  }

  @Test
  void withoutAVotingCloseVotingStaysOpen() {
    assertEquals("voting", StatusSchedule.byDates(START, DEADLINE, null, Instant.parse("2030-01-01T00:00:00Z")));
  }

  @Test
  void theNextChangeIsTheNextDateAhead() {
    StatusSchedule.Next n = StatusSchedule.next("draft", START, DEADLINE, VOTING_ENDS, Instant.parse("2027-02-01T00:00:00Z"));
    assertEquals("active", n.status());
    assertEquals(START, n.at());
    n = StatusSchedule.next("active", START, DEADLINE, VOTING_ENDS, Instant.parse("2027-03-05T00:00:00Z"));
    assertEquals("voting", n.status());
    assertEquals(DEADLINE, n.at());
    assertNull(StatusSchedule.next("completed", START, DEADLINE, VOTING_ENDS, Instant.parse("2027-03-05T00:00:00Z")));
  }
}
