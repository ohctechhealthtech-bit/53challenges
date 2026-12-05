package com.fiftythree.challenges.automation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.catalog.ChallengeSettingsEntity;
import com.fiftythree.challenges.catalog.ChallengeSettingsRepository;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.entity.ChallengeRepository;
import com.fiftythree.challenges.readiness.StageGateGuard;
import com.fiftythree.challenges.vote.VoteRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Automatic status through the real catalogue: moves, holds, exceptions and migration. */
class StatusAutomationServiceTest {

  private final Map<String, ChallengeEntity> rows = new HashMap<>();
  private final Map<String, ChallengeSettingsEntity> sets = new HashMap<>();
  private final List<String> blockers = new ArrayList<>();
  private final List<String> signOffs = new ArrayList<>();
  private ChallengeCatalog catalog;
  private StatusAutomationService svc;
  private Instant now;

  @BeforeEach
  void setUp() {
    ChallengeRepository challenges = mock(ChallengeRepository.class);
    ChallengeSettingsRepository settings = mock(ChallengeSettingsRepository.class);
    VoteRepository votes = mock(VoteRepository.class);
    when(challenges.save(any())).thenAnswer(i -> { ChallengeEntity c = i.getArgument(0); rows.put(c.getId(), c); return c; });
    when(challenges.findById(any())).thenAnswer(i -> Optional.ofNullable(rows.get(i.<String>getArgument(0))));
    when(challenges.findAll()).thenAnswer(i -> new ArrayList<>(rows.values()));
    when(settings.save(any())).thenAnswer(i -> { ChallengeSettingsEntity s = i.getArgument(0); sets.put(s.getChallengeId(), s); return s; });
    when(settings.findById(any())).thenAnswer(i -> Optional.ofNullable(sets.get(i.<String>getArgument(0))));
    when(settings.findAllById(anyIterable())).thenAnswer(i -> new ArrayList<>(sets.values()));
    when(settings.entryCounts(anyCollection())).thenReturn(List.of());
    when(votes.totalsByChallenge(anyCollection())).thenReturn(List.of());
    catalog = new ChallengeCatalog(challenges, settings, votes, new ObjectMapper());

    // Readiness: blocks whatever is in `blockers`.
    StageGateGuard guard = mock(StageGateGuard.class);
    when(guard.wouldBlock(any(JsonNode.class), anyString(), anyString(), org.mockito.ArgumentMatchers.anyBoolean()))
        .thenAnswer(i -> {
          String to = i.getArgument(2);
          boolean approvals = i.getArgument(3);
          if (!"active".equals(to) && !"voting".equals(to)) return List.<String>of();
          List<String> out = new ArrayList<>(blockers);
          if (approvals) out.addAll(signOffs);   // approval-gated also waits for human sign-offs
          return out;
        });
    now = Instant.parse("2027-03-05T00:00:00Z");
    Clock clock = new Clock() {
      @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
      @Override public Clock withZone(java.time.ZoneId z) { return this; }
      @Override public Instant instant() { return now; }
    };
    svc = new StatusAutomationService(catalog, clock);
    svc.setGuard(guard);
  }

  private String create(boolean auto) {
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("title", "Open Experimental");
    d.put("description", "Break the rules.");
    d.put("category", "open-experimental");
    d.put("start_date", "2027-03-01T00:00:00Z");
    d.put("end_date", "2027-03-15T00:00:00Z");
    d.put("voting_end_date", "2027-03-31T13:00:00Z");
    if (auto) d.put("status_auto", Map.of("enabled", true));
    return catalog.create(d, "admin@x.au").path("id").asText();
  }

  private JsonNode get(String id) {
    return catalog.getFull(id).orElseThrow();
  }

  @Test
  void aNewAutomaticChallengeOpensAtItsStartThenMovesWithItsDates() {
    String id = create(true);
    assertEquals("draft", get(id).path("status").asText(), "a new challenge starts in Draft");
    assertEquals(1, svc.tick());
    assertEquals("active", get(id).path("status").asText());
    now = Instant.parse("2027-03-15T00:00:01Z");
    svc.tick();
    assertEquals("voting", get(id).path("status").asText());
    now = Instant.parse("2027-03-31T13:00:00Z");
    svc.tick();
    assertEquals("judging", get(id).path("status").asText(), "voting closed: the judges score");
    assertEquals(0, svc.tick(), "Finished comes with the results, not the dates");
    assertEquals("advanced", get(id).path("status_auto").path("history").get(0).path("event").asText());
  }

  @Test
  void automaticFollowsTheDatesEvenWithReadinessWarnings() {
    String id = create(true);
    blockers.add("Terms and conditions published");
    svc.tick();
    assertEquals("active", get(id).path("status").asText(), "readiness only warns");
  }

  @Test
  void approvalGatedHoldsAForwardMoveAndItGoesAheadOnceCleared() {
    String id = createIn("approval_gated");
    blockers.add("Terms and conditions published");
    svc.tick();
    JsonNode c = get(id);
    assertEquals("draft", c.path("status").asText());
    assertEquals("active", c.path("status_schedule").path("held").path("to").asText());
    blockers.clear();
    svc.tick();
    assertEquals("active", get(id).path("status").asText());
    assertTrue(get(id).path("status_schedule").path("held").isMissingNode());
  }

  @Test
  void finishingIsNeverHeldByReadiness() {
    String id = create(true);
    svc.tick();
    now = Instant.parse("2027-03-15T00:00:01Z");
    svc.tick();
    blockers.add("Judges confirmed");
    now = Instant.parse("2027-04-01T00:00:00Z");
    svc.tick();
    assertEquals("judging", get(id).path("status").asText());
    // Publishing the results finishes it.
    assertTrue(catalog.finishWithResults(id, "automation"));
    assertEquals("completed", get(id).path("status").asText());
  }

  @Test
  void handSetChallengesAreNeverMoved() {
    String id = create(false);
    assertEquals(0, svc.tick());
    assertEquals("draft", get(id).path("status").asText());
  }

  @Test
  void anAdminCanHoldItInDraftWithAReasonAndRelease() {
    String id = create(true);
    svc.tick();
    assertThrows(IllegalArgumentException.class, () -> catalog.update(id, Map.of("status", "draft"), "admin@x.au"));
    catalog.update(id, Map.of("status", "draft", "status_reason", "Sponsor asked us to wait"), "admin@x.au");
    assertEquals("draft", get(id).path("status").asText());
    assertEquals(0, svc.tick(), "a held challenge stays in Draft");
    catalog.update(id, Map.of("status_auto", Map.of("enabled", true), "status_auto_resume", true), "admin@x.au");
    assertEquals(1, svc.tick());
    assertEquals("active", get(id).path("status").asText());
  }

  @Test
  void anAutomaticChallengesStatusCannotBePickedByHand() {
    String id = create(true);
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
        () -> catalog.update(id, Map.of("status", "voting"), "admin@x.au"));
    assertTrue(e.getMessage().contains("automatically"));
    catalog.update(id, Map.of("status", "archived", "status_reason", "Duplicate of another challenge"), "admin@x.au");
    assertEquals("archived", get(id).path("status").asText());
    now = Instant.parse("2027-04-01T00:00:00Z");
    assertEquals(0, svc.tick(), "archived is never touched");
  }

  @Test
  void aPausedChallengeDoesNotMove() {
    String id = create(true);
    catalog.update(id, Map.of("availability", Map.of("state", "suspended")), "admin@x.au");
    assertEquals(0, svc.tick());
    assertEquals("draft", get(id).path("status").asText());
  }

  @Test
  void migrationNeverMovesALiveChallengeBackward() {
    String id = create(false);
    catalog.update(id, Map.of("status", "completed"), "admin@x.au");   // finished early by hand
    now = Instant.parse("2027-03-20T00:00:00Z");                         // the dates still say voting
    Map<String, Object> row = svc.migrationReport().get(0);
    assertEquals("voting", row.get("by_dates"));
    assertNull(row.get("would_move_to"));
    assertEquals(true, row.get("ahead_of_dates"));
    catalog.update(id, Map.of("status_auto", Map.of("enabled", true)), "admin@x.au");
    assertEquals(0, svc.tick());
    assertEquals("completed", get(id).path("status").asText());
  }

  @Test
  void theReportSaysWhenSwitchingOnWouldMoveAChallengeNow() {
    create(false);   // dates say Open, status is Draft
    Map<String, Object> row = svc.migrationReport().get(0);
    assertEquals("active", row.get("would_move_to"));
    assertFalse((Boolean) row.get("safe"));
  }

  @Test
  void theDialogIsToldWhatHappensNext() {
    String id = create(true);
    svc.tick();
    JsonNode s = get(id).path("status_schedule");
    assertTrue(s.path("auto").asBoolean());
    assertEquals("voting", s.path("next_status").asText());
    assertEquals("2027-03-15T00:00:00Z", s.path("next_at").asText());
  }

  @Test
  void theScheduleIsKeptOffPublicPages() {
    String id = create(true);
    JsonNode pub = catalog.get(id).orElseThrow();
    assertTrue(pub.path("status_auto").isMissingNode());
    assertTrue(pub.path("status_schedule").isMissingNode());
  }

  @Test
  void editingTheDatesMovesTheStatusBothWays() {
    Instant t = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
    java.util.function.LongFunction<String> in = h -> t.plusSeconds(h * 3600).toString();
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("title", "Dates");
    d.put("description", "Follow them.");
    d.put("category", "open-experimental");
    d.put("start_date", in.apply(-48));
    d.put("end_date", in.apply(-24));
    d.put("voting_end_date", in.apply(120));
    d.put("status_auto", Map.of("mode", "automatic"));
    String id = catalog.create(d, "admin@x.au").path("id").asText();
    // Deadline moved later: open for entries now.
    catalog.update(id, Map.of("end_date", in.apply(72)), "admin@x.au");
    assertEquals("active", get(id).path("status").asText());
    // Deadline moved back into the past: voting.
    catalog.update(id, Map.of("end_date", in.apply(-1)), "admin@x.au");
    assertEquals("voting", get(id).path("status").asText());
    // Extended again: entries reopen (backward move).
    catalog.update(id, Map.of("end_date", in.apply(24)), "admin@x.au");
    assertEquals("active", get(id).path("status").asText());
    // Start moved into the future: back to Draft.
    catalog.update(id, Map.of("start_date", in.apply(10)), "admin@x.au");
    assertEquals("draft", get(id).path("status").asText());
    assertEquals("dates_changed", get(id).path("status_auto").path("history").get(0).path("event").asText());
  }

  private String createIn(String mode) {
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("title", "Six-Word Stories");
    d.put("description", "Tell it short.");
    d.put("category", "open-experimental");
    d.put("start_date", "2027-03-01T00:00:00Z");
    d.put("end_date", "2027-03-15T00:00:00Z");
    d.put("voting_end_date", "2027-03-31T13:00:00Z");
    if (mode != null) d.put("status_auto", Map.of("mode", mode));
    return catalog.create(d, "admin@x.au").path("id").asText();
  }

  @Test
  void approvalGatedWaitsForHumanSignOffsThatAutomaticDoesNot() {
    signOffs.add("Marketing copy approved");
    String gated = createIn("approval_gated");
    String auto = createIn("automatic");
    svc.tick();
    assertEquals("draft", get(gated).path("status").asText());
    assertEquals("approval_gated", get(gated).path("status_schedule").path("mode").asText());
    assertEquals("active", get(auto).path("status").asText());
    signOffs.clear();
    svc.tick();
    assertEquals("active", get(gated).path("status").asText(), "it carries on once the sign-off is recorded");
  }

  @Test
  void withoutAModeAChallengeIsManualAsImportsAndConversionsExpect() {
    String id = createIn(null);
    assertEquals("manual", get(id).path("status_schedule").path("mode").asText());
    assertEquals(0, svc.tick());
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("title", "Imported");
    d.put("status", "active");
    d.put("start_date", "2027-03-01T00:00:00Z");
    assertTrue(catalog.importChallenge("imp1", d, "import"));
    assertEquals("manual", get("imp1").path("status_schedule").path("mode").asText());
    assertEquals(0, svc.tick());
    assertEquals("active", get("imp1").path("status").asText());
  }

  @Test
  void switchingToManualNeedsAReasonAndIsRecorded() {
    String id = createIn("automatic");
    assertThrows(IllegalArgumentException.class,
        () -> catalog.update(id, Map.of("status_auto", Map.of("mode", "manual")), "admin@x.au"));
    catalog.update(id, Map.of("status_auto", Map.of("mode", "manual"), "status_reason", "Venue change, dates unknown"),
        "admin@x.au");
    JsonNode h = get(id).path("status_auto").path("history").get(0);
    assertEquals("automatic_off", h.path("event").asText());
    assertEquals("Venue change, dates unknown", h.path("reason").asText());
    assertEquals(0, svc.tick());
  }

  @Test
  void aConversionIsRecordedWithWhatItFoundAndRepeatsNothing() {
    String id = createIn(null);
    catalog.update(id, Map.of("status", "voting"), "admin@x.au");
    now = Instant.parse("2027-03-20T00:00:00Z");
    catalog.update(id, Map.of("status_auto", Map.of("mode", "approval_gated")), "admin@x.au");
    JsonNode h = get(id).path("status_auto").path("history").get(0);
    assertEquals("automatic_on", h.path("event").asText());
    assertTrue(h.path("reason").asText().contains("Approval-gated"));
    assertEquals(0, svc.tick(), "already where its dates say: nothing to redo");
    assertEquals("voting", get(id).path("status").asText());
  }

  @Test
  void eachHoldIsAnnouncedOnceNotEveryMinute() {
    AutomationNotifier notifier = org.mockito.Mockito.mock(AutomationNotifier.class);
    svc.setNotifier(notifier);
    String id = createIn("approval_gated");
    blockers.add("Insurance verified");
    svc.tick();
    svc.tick();
    svc.tick();
    org.mockito.Mockito.verify(notifier, org.mockito.Mockito.times(1))
        .lifecycleHeld(any(), org.mockito.ArgumentMatchers.eq("active"), any(), any());
    blockers.add("Child safety officer named");
    svc.tick();
    org.mockito.Mockito.verify(notifier, org.mockito.Mockito.times(2))
        .lifecycleHeld(any(), org.mockito.ArgumentMatchers.eq("active"), any(), any());
    assertEquals("draft", get(id).path("status").asText());
  }

  @Test
  void anUnknownModeIsRefused() {
    String id = createIn(null);
    assertThrows(IllegalArgumentException.class,
        () -> catalog.update(id, Map.of("status_auto", Map.of("mode", "whenever")), "admin@x.au"));
  }
}
