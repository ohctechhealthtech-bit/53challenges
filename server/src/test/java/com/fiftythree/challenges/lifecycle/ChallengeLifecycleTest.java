package com.fiftythree.challenges.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.results.ChallengeResultEntity;
import com.fiftythree.challenges.results.ResultsService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** One lifecycle for every page, from the challenge's settings and state. */
class ChallengeLifecycleTest {

  private static final Instant NOW = Instant.parse("2026-12-02T00:00:00Z");
  private final ObjectMapper mapper = new ObjectMapper();
  private ChallengeLifecycle lifecycle;
  private ResultsService results;
  private LifecycleGateService gates;
  private String resultsStatus = "draft";

  @BeforeEach
  void setUp() {
    lifecycle = new ChallengeLifecycle(mock(ChallengeCatalog.class), Clock.fixed(NOW, ZoneOffset.UTC));
    results = mock(ResultsService.class);
    when(results.state(anyString())).thenAnswer(i -> {
      ChallengeResultEntity r = new ChallengeResultEntity();
      r.setStatus(resultsStatus);
      return r;
    });
    gates = mock(LifecycleGateService.class);
    lifecycle.setSources(gates, null, results, null);
  }

  private ObjectNode challenge(String status, String start, String entriesEnd, String voteStart, String voteEnd) {
    ObjectNode c = mapper.createObjectNode().put("id", "c1").put("status", status).put("time_zone", "Australia/Perth");
    if (start != null) c.put("starts_at", start);
    if (entriesEnd != null) c.put("submission_ends_at", entriesEnd);
    if (voteStart != null) c.put("voting_starts_at", voteStart);
    if (voteEnd != null) c.put("voting_ends_at", voteEnd);
    return c;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> voting(Map<String, Object> l) {
    return (Map<String, Object>) l.get("voting");
  }

  @Test
  void beforeVotingOpensTheGalleryIsHiddenAndTheCountdownPointsAtTheOpening() {
    var l = lifecycle.resolve(challenge("active", "2026-11-01T00:00:00Z", "2026-12-20T00:00:00Z",
        "2026-12-29T22:00:00Z", "2027-01-10T00:00:00Z"));
    assertEquals("entries_open", l.get("stage"));
    assertEquals("hidden", l.get("gallery"));
    assertFalse((Boolean) voting(l).get("open"));
    assertEquals("Voting opens in", ((Map<?, ?>) l.get("countdown")).get("label"));
    assertEquals("Australia/Perth", l.get("time_zone"));
    assertEquals("2026-12-20T00:00:00Z", l.get("next_change_at"));
  }

  @Test
  void duringTheWindowVotingIsOpenWithACloseCountdown() {
    var l = lifecycle.resolve(challenge("active", "2026-11-01T00:00:00Z", "2026-11-20T00:00:00Z",
        "2026-11-25T00:00:00Z", "2026-12-10T00:00:00Z"));
    assertEquals("voting_open", l.get("stage"));
    assertTrue((Boolean) voting(l).get("open"));
    assertNull(voting(l).get("reason"));
    assertEquals("full", l.get("gallery"));
    assertEquals("Voting closes in", ((Map<?, ?>) l.get("countdown")).get("label"));
  }

  @Test
  void theDatesAloneDecideEntriesAndVotes() {
    // Status "voting", but the entry deadline is still ahead: both are open.
    var l = lifecycle.resolve(challenge("voting", "2026-11-01T00:00:00Z", "2026-12-05T00:00:00Z",
        "2026-11-25T00:00:00Z", "2026-12-10T00:00:00Z"));
    assertEquals("voting_open", l.get("stage"));
    assertEquals(true, l.get("entries_open"));
    assertTrue((Boolean) voting(l).get("open"));
    // Deadline passed: no entries, voting still open.
    l = lifecycle.resolve(challenge("active", "2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z",
        "2026-11-25T00:00:00Z", "2026-12-10T00:00:00Z"));
    assertEquals(false, l.get("entries_open"));
    assertTrue((Boolean) voting(l).get("open"));

    var c = new com.fiftythree.challenges.entity.ChallengeEntity();
    c.setLifecycleStatus("voting_open");
    c.setStartsAt(Instant.parse("2026-11-01T00:00:00Z"));
    c.setSubmissionEndsAt(Instant.parse("2026-12-05T00:00:00Z"));
    assertTrue(ChallengeLifecycle.takesEntries(c, NOW), "voting alongside does not stop entries");
    c.setSubmissionEndsAt(Instant.parse("2026-12-01T00:00:00Z"));
    assertEquals(false, ChallengeLifecycle.takesEntries(c, NOW));
    c.setSubmissionEndsAt(Instant.parse("2026-12-05T00:00:00Z"));
    c.setLifecycleStatus("draft");
    assertEquals(false, ChallengeLifecycle.takesEntries(c, NOW), "a draft is not public");
  }

  @Test
  void anAdminCanSuspendPostponeOrCancelWhateverTheDates() {
    ObjectNode c = challenge("active", "2026-11-01T00:00:00Z", null, "2026-11-25T00:00:00Z", "2026-12-10T00:00:00Z");
    c.putObject("availability").put("state", "suspended").put("message", "Back on Friday.");
    var l = lifecycle.resolve(c);
    assertEquals("suspended", l.get("stage"));
    assertEquals("Back on Friday.", l.get("message"));
    assertFalse((Boolean) voting(l).get("open"));
    ((ObjectNode) c.path("availability")).put("state", "cancelled");
    assertEquals("cancelled", lifecycle.resolve(c).get("stage"));
    ((ObjectNode) c.path("availability")).put("state", "postponed");
    assertEquals("postponed", lifecycle.resolve(c).get("stage"));
  }

  @Test
  void theComplianceGateHoldsVoting() {
    when(gates.isVoteBlocked("c1")).thenReturn(true);
    var l = lifecycle.resolve(challenge("active", "2026-11-01T00:00:00Z", null, "2026-11-25T00:00:00Z", null));
    assertEquals("on_hold", l.get("stage"));
    assertFalse((Boolean) voting(l).get("open"));
  }

  @Test
  void afterVotingTheStagesFollowFinalistsAndResults() {
    ObjectNode c = challenge("active", "2026-10-01T00:00:00Z", "2026-10-20T00:00:00Z",
        "2026-10-21T00:00:00Z", "2026-11-30T00:00:00Z");
    assertEquals("voting_closed", lifecycle.resolve(c).get("stage"));
    assertEquals("read_only", lifecycle.resolve(c).get("gallery"));

    c.putObject("stage_gates").put("finalists_confirmed", true);
    assertEquals("finalists", lifecycle.resolve(c).get("stage"));
    assertEquals("finalists", lifecycle.resolve(c).get("gallery"));

    resultsStatus = "awaiting_approval";
    assertEquals("results_pending", lifecycle.resolve(c).get("stage"));
    assertEquals(false, lifecycle.resolve(c).get("show_scores"), "nothing unpublished is shown");

    resultsStatus = "published";
    var l = lifecycle.resolve(c);
    assertEquals("results_published", l.get("stage"));
    assertEquals(true, l.get("show_scores"));
  }

  @Test
  void aFinalRoundOnlyLetsFinalistsBeVotedFor() {
    ObjectNode c = challenge("voting", "2026-10-01T00:00:00Z", "2026-10-20T00:00:00Z",
        "2026-10-21T00:00:00Z", "2026-12-10T00:00:00Z");
    c.putObject("stage_gates").put("finalists_confirmed", true).put("final_round_opened", true);
    var l = lifecycle.resolve(c);
    assertEquals("voting_open", l.get("stage"));
    assertEquals(true, voting(l).get("finalists_only"));
  }

  @Test
  void aDraftIsNotPublic() {
    var l = lifecycle.resolve(challenge("draft", null, null, null, null));
    assertEquals("unavailable", l.get("stage"));
    assertEquals("hidden", l.get("gallery"));
  }
}
