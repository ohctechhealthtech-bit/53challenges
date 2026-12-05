package com.fiftythree.challenges.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** Dates are read in the challenge's Australian time zone, daylight saving included (spec scenario 28). */
class ChallengeTimeZoneTest {

  private static final ZoneId SYDNEY = ZoneId.of("Australia/Sydney");
  private static final ZoneId PERTH = ZoneId.of("Australia/Perth");
  private static final ZoneId BRISBANE = ZoneId.of("Australia/Brisbane");

  @Test
  void aPlainDayIsMidnightInTheChallengesZone() {
    // Sydney in summer is UTC+11, in winter UTC+10.
    assertEquals(Instant.parse("2027-01-14T13:00:00Z"), ChallengeCatalog.instant("2027-01-15", SYDNEY));
    assertEquals(Instant.parse("2027-07-14T14:00:00Z"), ChallengeCatalog.instant("2027-07-15", SYDNEY));
    // Perth and Brisbane never change their clocks.
    assertEquals(Instant.parse("2027-01-14T16:00:00Z"), ChallengeCatalog.instant("2027-01-15", PERTH));
    assertEquals(Instant.parse("2027-01-14T14:00:00Z"), ChallengeCatalog.instant("2027-01-15", BRISBANE));
  }

  @Test
  void aLocalTimeAcrossTheDaylightSavingChangeLandsOnTheRightInstant() {
    // Daylight saving ends in Sydney at 3am on Sunday 4 April 2027.
    assertEquals(Instant.parse("2027-04-03T07:00:00Z"), ChallengeCatalog.instant("2027-04-03T18:00", SYDNEY));
    assertEquals(Instant.parse("2027-04-04T08:00:00Z"), ChallengeCatalog.instant("2027-04-04T18:00", SYDNEY));
    // It starts again at 2am on Sunday 3 October 2027.
    assertEquals(Instant.parse("2027-10-02T08:00:00Z"), ChallengeCatalog.instant("2027-10-02T18:00", SYDNEY));
    assertEquals(Instant.parse("2027-10-03T07:00:00Z"), ChallengeCatalog.instant("2027-10-03T18:00", SYDNEY));
  }

  @Test
  void anExplicitInstantIsNeverShifted() {
    assertEquals(Instant.parse("2027-03-31T13:00:00Z"), ChallengeCatalog.instant("2027-03-31T13:00:00Z", PERTH));
    assertEquals(Instant.parse("2027-03-31T13:00:00Z"), ChallengeCatalog.instant("2027-04-01T00:00:00+11:00", PERTH));
  }

  @Test
  void challengesFromBeforeTimeZonesKeepTheirOldReading() {
    assertEquals(ZoneOffset.UTC, ChallengeCatalog.zoneOf(new ObjectMapper().createObjectNode()));
    assertEquals(Instant.parse("2027-01-15T00:00:00Z"), ChallengeCatalog.instant("2027-01-15"));
    assertEquals(SYDNEY, ChallengeCatalog.zoneOf(new ObjectMapper().createObjectNode().put("time_zone", "Australia/Sydney")));
  }
}
