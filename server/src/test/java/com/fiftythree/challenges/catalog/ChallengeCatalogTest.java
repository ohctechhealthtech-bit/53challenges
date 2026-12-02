package com.fiftythree.challenges.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.entity.ChallengeRepository;
import com.fiftythree.challenges.vote.VoteRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The local challenge catalogue that replaced the parent platform. */
class ChallengeCatalogTest {

  private final Map<String, ChallengeEntity> rows = new HashMap<>();
  private final Map<String, ChallengeSettingsEntity> sets = new HashMap<>();
  private ChallengeCatalog catalog;

  @BeforeEach
  void setUp() {
    ChallengeRepository challenges = mock(ChallengeRepository.class);
    ChallengeSettingsRepository settings = mock(ChallengeSettingsRepository.class);
    VoteRepository votes = mock(VoteRepository.class);
    when(challenges.save(any())).thenAnswer(i -> {
      ChallengeEntity c = i.getArgument(0);
      rows.put(c.getId(), c);
      return c;
    });
    when(challenges.findById(any())).thenAnswer(i -> Optional.ofNullable(rows.get(i.<String>getArgument(0))));
    when(challenges.findAll()).thenAnswer(i -> new ArrayList<>(rows.values()));
    when(settings.save(any())).thenAnswer(i -> {
      ChallengeSettingsEntity s = i.getArgument(0);
      sets.put(s.getChallengeId(), s);
      return s;
    });
    when(settings.findById(any())).thenAnswer(i -> Optional.ofNullable(sets.get(i.<String>getArgument(0))));
    when(settings.findAllById(anyIterable())).thenAnswer(i -> new ArrayList<>(sets.values()));
    when(settings.entryCounts(anyCollection())).thenReturn(List.of());
    when(votes.totalsByChallenge(anyCollection())).thenReturn(List.of());
    catalog = new ChallengeCatalog(challenges, settings, votes, new ObjectMapper());
  }

  private static Map<String, Object> form() {
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("title", "Digital Landscapes");
    d.put("description", "Show us the future.");
    d.put("category", "outdoor_adventure");
    d.put("season", "2026");
    d.put("start_date", "2026-11-30T09:17:00.000Z");
    d.put("end_date", "2026-12-07T09:17:00.000Z");
    d.put("accepted_entry_types", List.of("image", "video"));
    d.put("age_divisions", List.of("children", "teens", "adults", "ndis"));
    d.put("judge_weight", 70);
    d.put("public_weight", 30);
    return d;
  }

  @Test
  void createsADraftInTheParentShape() {
    ObjectNode c = catalog.create(form(), "admin@example.com");
    assertEquals("draft", c.path("status").asText());
    assertEquals("outdoor-adventure", c.path("category").asText());
    assertEquals("2026-11-30T09:17:00Z", c.path("start_date").asText());
    assertEquals(2, c.path("accepted_entry_types").size());
    assertEquals(4, c.path("age_divisions").size());
    assertEquals(70, c.path("judge_weight").asInt());
    assertFalse(catalog.isPublic(c));
  }

  @Test
  void anArchivedSeasonChallengeCanStillChangeStatus() {
    String id = catalog.create(form(), "a").path("id").asText();
    catalog.update(id, Map.of("status", "archived"), "a");
    ObjectNode back = catalog.update(id, Map.of("status", "active"), "a").orElseThrow();
    assertEquals("active", back.path("status").asText());
    assertEquals("entry_open", back.path("lifecycle_status").asText());
    assertTrue(catalog.isPublic(back));
    assertTrue(catalog.isAdminManaged(id));
  }

  @Test
  void weightsLockOnceTheChallengeLeavesDraft() {
    String id = catalog.create(form(), "a").path("id").asText();
    catalog.update(id, Map.of("status", "active"), "a");
    assertThrows(IllegalArgumentException.class,
        () -> catalog.update(id, Map.of("judge_weight", 50), "a"));
    // Re-sending the same value is not a change.
    catalog.update(id, Map.of("judge_weight", 70), "a");
  }

  @Test
  void publicListsLeaveOutDraftsAndFilterByStatus() {
    catalog.create(form(), "a");
    String live = catalog.create(form(), "a").path("id").asText();
    catalog.update(live, Map.of("status", "voting"), "a");
    assertEquals(1, catalog.list(Map.of(), false).size());
    assertEquals(2, catalog.list(Map.of(), true).size());
    assertEquals(1, catalog.list(Map.of("status", "draft"), true).size());
  }

  @Test
  void refusesMissingDatesAndBackwardsDates() {
    Map<String, Object> d = form();
    d.remove("end_date");
    assertThrows(IllegalArgumentException.class, () -> catalog.create(d, "a"));
    Map<String, Object> e = form();
    e.put("end_date", "2026-11-01");
    assertThrows(IllegalArgumentException.class, () -> catalog.create(e, "a"));
  }

  @Test
  void votingOpensWithTheChallengeUnlessAnAdminPicksATime() {
    ObjectNode c = catalog.create(form(), "a");
    assertEquals(c.path("start_date").asText(), c.path("voting_start_date").asText());
    Map<String, Object> d = form();
    d.put("voting_start_date", "2026-12-03T10:00:00Z");
    d.put("voting_end_date", "2026-12-10T10:00:00Z");
    assertEquals("2026-12-03T10:00:00Z", catalog.create(d, "a").path("voting_start_date").asText());
  }

  @Test
  void votingCannotOpenBeforeTheStartOrAfterItCloses() {
    Map<String, Object> early = form();
    early.put("voting_start_date", "2026-11-01T00:00:00Z");
    assertThrows(IllegalArgumentException.class, () -> catalog.create(early, "a"));
    Map<String, Object> late = form();
    late.put("voting_end_date", "2026-12-10T00:00:00Z");
    late.put("voting_start_date", "2026-12-11T00:00:00Z");
    assertThrows(IllegalArgumentException.class, () -> catalog.create(late, "a"));
  }

  @Test
  void votesAreRefusedBeforeVotingOpensAndAfterItCloses() {
    java.time.Instant now = java.time.Instant.now();
    Map<String, Object> d = form();
    d.put("start_date", now.minusSeconds(3600).toString());
    d.put("end_date", now.plusSeconds(7 * 86400).toString());
    d.put("voting_start_date", now.plusSeconds(86400).toString());
    d.put("voting_end_date", now.plusSeconds(14 * 86400).toString());
    String id = catalog.create(d, "a").path("id").asText();
    // A draft never takes votes.
    assertTrue(catalog.votingClosedReason(id) != null);
    catalog.update(id, Map.of("status", "active"), "a");
    assertTrue(catalog.votingClosedReason(id).contains("not opened"));
    catalog.update(id, Map.of("voting_start_date", now.minusSeconds(60).toString()), "a");
    assertEquals(null, catalog.votingClosedReason(id));
  }

  @Test
  void competitionRulesAreValidatedThenLockedAndVersionedOnPublish() {
    com.fiftythree.challenges.results.RulesVersionRepository versions =
        org.mockito.Mockito.mock(com.fiftythree.challenges.results.RulesVersionRepository.class);
    catalog.setRulesVersions(versions);
    Map<String, Object> d = form();
    d.put("results_rules", Map.of("awards", List.of(Map.of("key", "official", "places", 0))));
    assertThrows(IllegalArgumentException.class, () -> catalog.create(d, "a"), "0 places is invalid");
    d.put("results_rules", Map.of("awards", List.of(Map.of("key", "official", "basis", "judges", "places", 3)),
        "tie_break_primary", "public_votes", "joint_winners_allowed", true, "unresolved_tie_method", "joint_winners"));
    ObjectNode c = catalog.create(d, "a");
    assertEquals(3, c.path("results_rules").path("awards").get(0).path("places").asInt());
    assertEquals(false, c.path("rules_locked").asBoolean());
    // Still a draft: the rules can change.
    catalog.update(c.path("id").asText(), Map.of("results_rules",
        Map.of("awards", List.of(Map.of("key", "official", "places", 2)))), "a");
    // Published: locked at version 1, recorded once.
    ObjectNode live = catalog.update(c.path("id").asText(), Map.of("status", "active"), "a").orElseThrow();
    assertTrue(live.path("rules_locked").asBoolean());
    assertEquals(1, live.path("rules_version").asInt());
    org.mockito.Mockito.verify(versions).save(org.mockito.ArgumentMatchers.any());
    assertThrows(IllegalArgumentException.class, () -> catalog.update(c.path("id").asText(),
        Map.of("results_rules", Map.of("awards", List.of(Map.of("key", "official", "places", 5)))), "a"));
    // Participants can read them.
    assertTrue(live.path("results_rules_text").size() > 0);
  }
}
