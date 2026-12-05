package com.fiftythree.challenges.readiness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.catalog.ChallengeSettingsEntity;
import com.fiftythree.challenges.catalog.ChallengeSettingsRepository;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.entity.ChallengeRepository;
import com.fiftythree.challenges.vote.VoteRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/**
 * The stage gates wired end to end: the real catalogue, the real readiness
 * service and guard, over in-memory repositories. Covers the scenarios that
 * are about enforcement rather than evaluation: an API bypass attempt,
 * migrating existing competitions, idempotent recording and sign-off rules.
 */
class ReadinessGateIntegrationTest {
  private StageGateGuard guard;

  private final Map<String, ChallengeEntity> rows = new HashMap<>();
  private final Map<String, ChallengeSettingsEntity> sets = new HashMap<>();
  private final Map<String, ReadinessRecordEntity> recs = new TreeMap<>();
  private final List<ReadinessAuditEntity> audit = new ArrayList<>();
  private final ObjectMapper mapper = new ObjectMapper();
  private ChallengeCatalog catalog;
  private ReadinessService readiness;
  private ChallengeRepository challenges;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    challenges = mock(ChallengeRepository.class);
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
    when(settings.findAllById(anyIterable())).thenAnswer(i -> {
      List<ChallengeSettingsEntity> out = new ArrayList<>();
      for (Object id : (Iterable<Object>) i.getArgument(0)) if (sets.containsKey(id)) out.add(sets.get(id));
      return out;
    });
    when(settings.entryCounts(anyCollection())).thenReturn(List.of());
    when(votes.totalsByChallenge(anyCollection())).thenReturn(List.of());
    catalog = new ChallengeCatalog(challenges, settings, votes, mapper);

    ReadinessRecordRepository records = mock(ReadinessRecordRepository.class);
    when(records.save(any())).thenAnswer(i -> {
      ReadinessRecordEntity e = i.getArgument(0);
      recs.put(e.getId(), e);
      return e;
    });
    when(records.findById(anyString())).thenAnswer(i -> Optional.ofNullable(recs.get(i.<String>getArgument(0))));
    when(records.existsById(anyString())).thenAnswer(i -> recs.containsKey(i.<String>getArgument(0)));
    org.mockito.Mockito.doAnswer(i -> recs.remove(i.<String>getArgument(0))).when(records).deleteById(anyString());
    when(records.findByKind(anyString())).thenAnswer(i -> recs.values().stream()
        .filter(r -> r.getKind().equals(i.getArgument(0))).toList());
    when(records.findByKindAndChallenge(anyString(), anyString())).thenAnswer(i -> recs.values().stream()
        .filter(r -> r.getKind().equals(i.getArgument(0)) && i.getArgument(1).equals(r.getChallengeId())).toList());
    ReadinessAuditRepository audits = mock(ReadinessAuditRepository.class);
    when(audits.save(any())).thenAnswer(i -> {
      audit.add(i.getArgument(0));
      return i.getArgument(0);
    });
    readiness = new ReadinessService(catalog, records, audits, mapper);

    guard = new StageGateGuard(readiness, Runnable::run);
    ObjectProvider<StageGateGuard> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(guard);
    catalog.setGateGuard(provider);
  }

  private static String in(int days) {
    return Instant.now().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
  }

  private Map<String, Object> form() {
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("title", "Golden Hour");
    d.put("description", "Photograph the light.");
    d.put("category", "photography");
    d.put("start_date", in(40));
    d.put("end_date", in(70));
    d.put("age_divisions", List.of("adults"));
    return d;
  }

  private long events(String name) {
    return audit.stream().filter(a -> name.equals(a.getEvent())).count();
  }

  @Test
  void readinessPlanningDataIsNeverInThePublicChallengeJson() {
    Map<String, Object> d = form();
    d.put("readiness", Map.of("finance", Map.of("budget_cents", 500000), "legal", Map.of("risks", List.of("x"))));
    String id = catalog.create(d, "admin@53.com").path("id").asText();
    assertTrue(catalog.get(id).orElseThrow().path("readiness").isMissingNode(), "public read strips it");
    assertTrue(catalog.list(Map.of("id", id), true).get(0).path("readiness").isMissingNode());
    assertEquals(500000, catalog.getFull(id).orElseThrow().path("readiness").path("finance").path("budget_cents").asInt(),
        "admin/readiness read keeps it");
  }

  // ─────────────────────────────── scenario 15 ────────────────────────────

  @Test
  void s15_adminMayCreateActive_readinessOnlyWarns() {
    Map<String, Object> d = form();
    d.put("status", "active");
    String id = catalog.create(d, "admin@53.com").path("id").asText();
    assertEquals("active", rows.get(id).getStatus());
    assertEquals(1, events("transition_warned"));
    assertEquals(0, events("transition_refused"));
  }

  @Test
  void s15_adminMaySetAnyStatus_butTheSchedulerWaitsForReadiness() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    catalog.update(id, Map.of("status", "active"), "admin@53.com");
    assertEquals("active", rows.get(id).getStatus());
    rows.get(id).setStatus("draft");
    catalog.update(id, Map.of("status", "voting"), "admin@53.com");
    assertEquals("voting", rows.get(id).getStatus());
    assertEquals(2, events("transition_warned"));
    // The date-driven status follows the dates too (readiness only warns);
    // lifecycle gates still hold while something blocks.
    rows.get(id).setStatus("draft");
    assertTrue(guard.allows(id, "active", "system", "status.schedule"));
    assertFalse(guard.allows(id, "active", "system", "lifecycle.open"));
  }

  @Test
  void s15_apiBypass_namingTheStageDirectlyIsRefused() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
        () -> catalog.update(id, Map.of("readiness_stage", "registration_open"), "admin@53.com"));
    assertTrue(e.getMessage().contains("readiness stage gates"));
    assertThrows(IllegalArgumentException.class, () -> catalog.updateSetting(id, "readiness_stage",
        mapper.getNodeFactory().textNode("registration_open"), "admin@53.com"));
  }

  @Test
  void s15_prelaunchStage_adminMaySetIt() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    readiness.setPrelaunchStage(id, "registration_open", "admin@53.com");
    // Moving back (or staying at Draft) is always allowed.
    readiness.setPrelaunchStage(id, "draft", "admin@53.com");
    assertThrows(IllegalArgumentException.class, () -> readiness.setPrelaunchStage(id, "submissions_open", "admin@53.com"));
  }

  @Test
  void aDraftSetBackByHand_isNotPushedForwardAgain() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    readiness.setPrelaunchStage(id, "registration_open", "admin@53.com");
    readiness.setPrelaunchStage(id, "draft", "admin@53.com");
    readiness.record(id, "admin@53.com", "challenge_changed");
    assertEquals("draft", catalog.getFull(id).orElseThrow().path("readiness_stage").asText("draft"));
    // Moving it forward by hand releases the hold.
    readiness.setPrelaunchStage(id, "coming_soon", "admin@53.com");
    assertFalse(recs.containsKey("stage_hold:" + id));
  }

  @Test
  void closingAndArchivingAreNeverGated() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    catalog.update(id, Map.of("status", "archived"), "admin@53.com");
    assertEquals("archived", rows.get(id).getStatus());
  }

  // ─────────────────────────────── sign-off rules ─────────────────────────

  @Test
  void autoItemsCannotBeSignedOffByHand_andRestrictedNeedAnAdmin() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    // Worked out from the data, never ticked by hand.
    assertThrows(IllegalArgumentException.class,
        () -> readiness.verify(id, "details.dates", "verified", "", "", "admin@53.com", true));
    // Restricted consent: only an administrator may tick it.
    assertThrows(SecurityException.class,
        () -> readiness.verify(id, "legal.compliance_review", "verified", "", "", "host@x.com", false));
  }

  @Test
  void aHostCannotApproveTheirOwnRestrictedItems() {
    Map<String, Object> d = form();
    d.put("content_type", "host_managed");
    d.put("readiness", Map.of("host_emails", List.of("host@x.com")));
    String id = catalog.create(d, "host@x.com").path("id").asText();
    // Even an admin account listed as this challenge's host may not.
    assertThrows(SecurityException.class,
        () -> readiness.verify(id, "legal.compliance_review", "verified", "", "REF", "host@x.com", true));
  }

  @Test
  void policyItemsAreAConsentTick_noReferenceOrRegisterNeeded() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    // A tick with no reference number is accepted.
    Map<String, Object> rep = readiness.verify(id, "legal.compliance_review", "verified", "", "", "admin@53.com", true);
    assertEquals("manually_verified", ReadinessEngineTest.status(rep, "legal.compliance_review"));
    // Insurance: nothing in the register, the tick is enough.
    rep = readiness.verify(id, "legal.insurance", "verified", "", "", "admin@53.com", true);
    assertEquals("manually_verified", ReadinessEngineTest.status(rep, "legal.insurance"));
  }

  @Test
  void theTickedChecklistConfirmsWhatItMayAndReportsTheRest() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    Map<String, Object> out = readiness.verifyMany(id, List.of(
        Map.of("code", "legal.compliance_review", "evidence_ref", "LEGAL-7"),
        Map.of("code", "legal.insurance", "evidence_ref", ""),        // a consent tick: accepted
        Map.of("code", "details.dates", "evidence_ref", "")),          // automatic item: refused
        "admin@53.com", true);
    assertEquals(2, out.get("confirmed"));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> failed = (List<Map<String, Object>>) out.get("failed");
    assertEquals(List.of("details.dates"), failed.stream().map(f -> f.get("code")).toList());
    @SuppressWarnings("unchecked")
    Map<String, Object> rep = (Map<String, Object>) out.get("report");
    assertEquals("manually_verified", ReadinessEngineTest.status(rep, "legal.compliance_review"));
  }

  // ─────────────────────────────── platform → challenges ──────────────────

  @Test
  void platformRecordChangesReassessUpcomingChallenges() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    JsonNodeAssert.status(readiness.evaluate(id), "legal.insurance", "pending_review");
    var rec = readiness.savePlatform(new LinkedHashMap<>(Map.of("type", "insurance", "policy_type", "public_liability",
        "policy_number", "PL-9", "expires_on", in(400).substring(0, 10), "covers_minors", true)), "admin@53.com");
    readiness.approvePlatform(rec.path("id").asText(), "legal@53.com");
    // The register is optional; the tick is what confirms it.
    JsonNodeAssert.status(readiness.evaluate(id), "legal.insurance", "pending_review");
    readiness.verify(id, "legal.insurance", "verified", "", "", "legal@53.com", true);
    JsonNodeAssert.status(readiness.evaluate(id), "legal.insurance", "manually_verified");
    Map<String, Object> patch = new LinkedHashMap<>(Map.of("id", rec.path("id").asText(), "type", "insurance",
        "expires_on", in(500).substring(0, 10)));
    readiness.savePlatform(patch, "admin@53.com");
    assertTrue(events("evaluation_changed") >= 2, "each platform change re-evaluated the challenge");
  }

  // ─────────────────────────────── idempotency ────────────────────────────

  @Test
  void recordingTwiceWritesNothingNewTheSecondTime() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    readiness.record(id, "admin@53.com", "test");
    int records = recs.size();
    long changes = events("evaluation_changed");
    String tasks = recs.values().stream().filter(r -> "task".equals(r.getKind())).map(ReadinessRecordEntity::getContent).toList().toString();
    readiness.record(id, "admin@53.com", "test");
    assertEquals(records, recs.size());
    assertEquals(changes, events("evaluation_changed"));
    assertEquals(tasks, recs.values().stream().filter(r -> "task".equals(r.getKind())).map(ReadinessRecordEntity::getContent).toList().toString());
    assertTrue(recs.containsKey("task:" + id + ":legal.promoter"), "an open task per unmet requirement");
  }

  @Test
  void tasksCloseThemselvesWhenResolved() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    readiness.record(id, "admin@53.com", "test");
    assertTrue(recs.get("task:" + id + ":details.cover").getContent().contains("\"status\":\"open\""));
    catalog.update(id, Map.of("cover_image", "https://x/c.jpg"), "admin@53.com");
    readiness.record(id, "admin@53.com", "test");
    assertTrue(recs.get("task:" + id + ":details.cover").getContent().contains("\"status\":\"closed\""));
  }

  // ─────────────────────────────── scenario 16 ────────────────────────────

  @Test
  @SuppressWarnings("unchecked")
  void s16_migratingExistingCompetitions_grandfathersLiveOnesWithoutChangingThem() {
    // A challenge that went live before readiness existed (no gate then).
    ObjectProvider<StageGateGuard> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(new StageGateGuard(readiness, Runnable::run));
    catalog.setGateGuard(null);
    Map<String, Object> live = form();
    live.put("status", "active");
    live.put("start_date", in(-5));
    String liveId = catalog.create(live, "admin@53.com").path("id").asText();
    String draftId = catalog.create(form(), "admin@53.com").path("id").asText();
    catalog.setGateGuard(provider); // the readiness system arrives

    Map<String, Object> report = readiness.migrate("admin@53.com");
    assertEquals(1, ((List<?>) report.get("grandfathered")).size());
    assertEquals(1, ((List<?>) report.get("drafts_evaluated")).size());
    assertEquals("active", rows.get(liveId).getStatus(), "a live competition is never paused or cancelled");
    // The grandfathered challenge may still move on (advisory gates, audit-logged) ...
    catalog.update(liveId, Map.of("status", "voting"), "admin@53.com");
    assertEquals("voting", rows.get(liveId).getStatus());
    assertEquals(1, events("transition_grandfathered"));
    // ... and an admin may move the draft too (readiness only warns).
    catalog.update(draftId, Map.of("status", "active"), "admin@53.com");
    assertEquals(1, events("transition_warned"));
  }

  @Test
  void aChallengeOpenedThroughTheGateIsNotLaterMistakenForGrandfathered() {
    String id = catalog.create(form(), "admin@53.com").path("id").asText();
    ObjectNode c = catalog.get(id).orElseThrow();
    readiness.requireStage(c, Stage.DRAFT, "admin@53.com", "test");
    assertTrue(recs.containsKey("snapshot:" + id));
    rows.get(id).setStatus("active"); // as if it had passed
    assertFalse(readiness.ensureGrandfather(catalog.get(id).orElseThrow(), "admin@53.com"));
  }

  /** Small assertion helper over report maps. */
  static final class JsonNodeAssert {
    static void status(Map<String, Object> report, String code, String expected) {
      assertEquals(expected, ReadinessEngineTest.status(report, code), code);
    }
  }
}
