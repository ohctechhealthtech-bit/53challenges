package com.fiftythree.challenges.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.GuardianConsentEntity;
import com.fiftythree.challenges.guardian.GuardianConsentService;
import com.fiftythree.challenges.results.ChallengeResultEntity;
import com.fiftythree.challenges.results.ChallengeWinnerEntity;
import com.fiftythree.challenges.results.ResultsService;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.vote.VoteRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The public view of the winners recorded and published from the Results tab. */
class PublishedResultsTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private ResultsService results;
  private ChallengeCatalog catalog;
  private EntryQueryRepository entries;
  private ChallengeEngineController controller;
  private ChallengeResultEntity state;

  @BeforeEach
  void setUp() {
    results = mock(ResultsService.class);
    catalog = mock(ChallengeCatalog.class);
    entries = mock(EntryQueryRepository.class);
    controller = new ChallengeEngineController(entries, mock(VoteRepository.class), catalog,
        mock(CallerResolver.class), mapper);
    controller.setResultsService(results);

    ObjectNode challenge = mapper.createObjectNode().put("id", "c1").put("title", "Best Song").put("status", "active");
    when(catalog.get("c1")).thenReturn(Optional.of(challenge));

    state = new ChallengeResultEntity();
    state.setChallengeId("c1");
    state.setResultVersion(2);
    state.setCalculation("{\"awards\":[{\"key\":\"overall\",\"label\":\"Overall\"}]}");
    state.setPublishedAt(Instant.parse("2026-12-01T00:00:00Z"));
    when(results.state("c1")).thenReturn(state);
    when(results.parse(any())).thenAnswer(i -> {
      String raw = i.getArgument(0);
      return raw == null ? mapper.createObjectNode() : mapper.readTree(raw);
    });
    when(results.winnersFor("c1", 2)).thenReturn(List.of(
        winner("w1", "e1", 1), winner("w2", "e2", 2), winner("w3", "e3", 2)));

    EntryEntity adult = entry("e1", "Jane Citizen", null, null);
    EntryEntity adult2 = entry("e2", "Sam Smith", null, null);
    EntryEntity child = entry("e3", "Kid Name", "children", "pending");
    when(entries.findByIdIn(any())).thenReturn(List.of(adult, adult2, child));
  }

  @Test
  void nothingIsShownUntilPublished() {
    state.setStatus("finalized");
    Map<String, Object> out = controller.publishedResults("c1", false);
    assertEquals(false, out.get("published"));
    assertTrue(((List<?>) out.get("winners")).isEmpty());
  }

  @SuppressWarnings("unchecked")
  @Test
  void publishedWinnersComeWithPlaceAwardAndPublicEntry() {
    state.setStatus("published");
    Map<String, Object> out = controller.publishedResults("c1", false);
    assertEquals(true, out.get("published"));
    List<Map<String, Object>> w = (List<Map<String, Object>>) out.get("winners");
    assertEquals(3, w.size());
    assertEquals(1, w.get(0).get("place"));
    assertEquals("Overall", w.get(0).get("award_label"));
    assertFalse((Boolean) w.get(0).get("joint"));
    assertTrue((Boolean) w.get(1).get("joint"));
    assertEquals("Jane Citizen", ((Map<String, Object>) w.get(0).get("entry")).get("creator_name"));
    assertNull(w.get(2).get("entry"), "a child's entry without guardian approval must not be published");
  }

  @Test
  void hiddenOrDraftChallengesShowNothing() {
    state.setStatus("published");
    when(catalog.get("c1")).thenReturn(Optional.of(mapper.createObjectNode().put("id", "c1").put("status", "draft")));
    assertEquals(false, controller.publishedResults("c1", false).get("published"));
  }

  @SuppressWarnings("unchecked")
  @Test
  void championsAreFirstPlacesOfPublishedResults() {
    state.setStatus("published");
    when(results.publishedStates()).thenReturn(List.of(state));
    List<Map<String, Object>> champs = controller.champions(false);
    assertEquals(1, champs.size());
    assertEquals("Best Song", ((Map<String, Object>) champs.get(0).get("challenge")).get("title"));
  }

  @SuppressWarnings("unchecked")
  @Test
  void theBadgeComesFromTheVerificationServiceAndNamesNobody() {
    state.setStatus("published");
    state.setSubmittedBy("ann@53.com");
    state.setApprovedBy("bob@53.com");
    var verification = mock(com.fiftythree.challenges.results.ResultVerificationService.class);
    when(verification.forPublished(state)).thenReturn(new com.fiftythree.challenges.results.ResultVerification.Status(
        com.fiftythree.challenges.results.ResultVerification.Level.VERIFIED, Instant.parse("2026-11-30T00:00:00Z")));
    controller.setResultVerificationService(verification);
    Map<String, Object> badge = (Map<String, Object>) controller.publishedResults("c1", false).get("verification");
    assertEquals("verified", badge.get("level"));
    assertEquals(Set.of("level", "since"), badge.keySet(), "no administrator identities leave the server");
    assertFalse(controller.publishedResults("c1", false).toString().contains("53.com"));

    state.setStatus("finalized");
    assertNull(controller.publishedResults("c1", false).get("verification"), "unpublished results say nothing");
  }

  @SuppressWarnings("unchecked")
  @Test
  void historicalWinnersGetNoBadgeWithoutTheService() {
    Map<String, Object> out = controller.verificationFor(List.of("c1"), false);
    assertEquals("none", ((Map<String, Object>) out.get("c1")).get("level"));
  }

  @Test
  void aMinorsWinningEntryNeedsPublicationConsent() {
    EntryEntity child = entry("k1", "Mia Jones", "children", "approved");
    child.setIsMinor(true);
    GuardianConsentService svc = mock(GuardianConsentService.class);
    controller.setGuardianConsentService(svc);

    when(svc.forEntry(child)).thenReturn(null);
    assertNull(controller.winnerEntry(child), "no consent record: withheld");

    GuardianConsentEntity c = new GuardianConsentEntity();
    c.setStatus("granted");
    c.setScopesPublicationOfEntryMedia(false);
    when(svc.forEntry(child)).thenReturn(c);
    assertNull(controller.winnerEntry(child), "publication not granted: withheld");

    c.setScopesPublicationOfEntryMedia(true);
    c.setScopesPublicDisplayName(false);
    Map<String, Object> shown = controller.winnerEntry(child);
    assertEquals("Entry k1", shown.get("title"));
    assertEquals("", shown.get("creator_name"), "name not granted: work shown without a name");

    c.setScopesPublicDisplayName(true);
    assertEquals("Mia", controller.winnerEntry(child).get("creator_name"), "first name only");
  }

  @Test
  void aMinorsWinningEntryIsWithheldWithoutAConsentService() {
    EntryEntity child = entry("k2", "Mia Jones", "children", "approved");
    child.setIsMinor(true);
    assertNull(controller.winnerEntry(child));
  }

  private static ChallengeWinnerEntity winner(String id, String entryId, int place) {
    ChallengeWinnerEntity w = new ChallengeWinnerEntity();
    w.setId(id);
    w.setChallengeId("c1");
    w.setAwardKey("overall");
    w.setResultVersion(2);
    w.setEntryId(entryId);
    w.setPlace(place);
    w.setScore(90.0);
    return w;
  }

  private static EntryEntity entry(String id, String name, String division, String guardian) {
    EntryEntity e = new EntryEntity();
    e.setId(id);
    e.setTitle("Entry " + id);
    e.setCreatorName(name);
    e.setDivision(division);
    e.setGuardianApprovalStatus(guardian);
    return e;
  }
}
