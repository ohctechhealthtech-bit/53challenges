package com.fiftythree.challenges.automation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What the management screens say a challenge is waiting for (spec: transition monitoring). */
class LifecycleMonitorTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private ObjectNode c;
  private ResultsService results;
  private LifecycleMonitor monitor;
  private final ChallengeResultEntity state = new ChallengeResultEntity();

  @BeforeEach
  void setUp() {
    c = mapper.createObjectNode();
    c.put("id", "c1").put("title", "Best Song").put("status", "draft").put("time_zone", "Australia/Sydney")
        .put("starts_at", "2027-03-01T00:00:00Z").put("submission_ends_at", "2027-03-15T00:00:00Z")
        .put("voting_ends_at", "2027-03-31T13:00:00Z");
    c.putObject("status_schedule").put("mode", "automatic").put("auto", true);
    ChallengeCatalog catalog = mock(ChallengeCatalog.class);
    when(catalog.getFull("c1")).thenAnswer(i -> Optional.of(c));
    results = mock(ResultsService.class);
    when(results.state("c1")).thenReturn(state);
    monitor = new LifecycleMonitor(catalog, Clock.fixed(Instant.parse("2027-02-01T00:00:00Z"), ZoneOffset.UTC));
    monitor.setSources(null, null, null, null, results, null, null);
  }

  @SuppressWarnings("unchecked")
  private List<String> waiting() {
    return (List<String>) monitor.report("c1", false).get("waiting");
  }

  @Test
  void beforeTheStartItWaitsForTheOpeningDate() {
    assertTrue(waiting().get(0).startsWith("Waiting for registration opening date (Mon 1 Mar 2027, 11:00 AM AEDT"),
        waiting().get(0));
  }

  @Test
  void afterVotingItSaysWhichApprovalIsOutstanding() {
    c.put("status", "completed");
    c.putObject("stage_gates").put("finalists_confirmed", true);
    state.setStatus("provisional");
    assertTrue(waiting().contains("Waiting for first result approval (submit the provisional results)"));
    state.setStatus("awaiting_approval");
    state.setSubmittedBy("admin1@x.au");
    assertTrue(waiting().contains("Waiting for second independent administrator approval (submitted by admin1@x.au)"));
    state.setStatus("finalized");
    assertTrue(waiting().contains("Results approved and awaiting publication"));
    state.setStatus("published");
    assertTrue(waiting().isEmpty());
  }

  @Test
  void manualModeSaysAnAdministratorMustAct() {
    c.putObject("status_schedule").put("mode", "manual");
    assertTrue(waiting().contains("Manual mode: the next stage change needs an administrator."));
  }

  @Test
  void theConversionPreviewNeverPromisesAStepBackward() {
    c.put("status", "completed");
    c.put("starts_at", "2027-01-01T00:00:00Z");
    c.put("submission_ends_at", "2027-01-15T00:00:00Z");
    Map<String, Object> p = monitor.preview("c1", "automatic");
    assertEquals("voting", p.get("by_dates"));
    assertEquals(null, p.get("would_move_to"));
    assertEquals("Stays Finished: status never moves backward.", p.get("effect"));
  }

  @Test
  void theConversionPreviewNamesMissingSchedule() {
    c.remove("voting_ends_at");
    @SuppressWarnings("unchecked")
    List<String> problems = (List<String>) monitor.preview("c1", "automatic").get("schedule_problems");
    assertTrue(problems.contains("No voting close date: voting would never finish by itself."));
  }
}
