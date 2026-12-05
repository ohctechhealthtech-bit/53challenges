package com.fiftythree.challenges.readiness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The readiness engine against the scenarios in the build spec. Each test
 * starts from a fully-ready free, adults-only photo competition and changes
 * the one thing the scenario is about.
 */
class ReadinessEngineTest {

  static final ObjectMapper M = new ObjectMapper();
  static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  ReadinessFacts f;

  @BeforeEach
  void setUp() {
    f = readyFacts();
  }

  // ─────────────────────────────── fixtures ───────────────────────────────

  static String day(int offset) {
    return TODAY.plusDays(offset) + "T00:00:00Z";
  }

  static ObjectNode challenge() {
    ObjectNode c = M.createObjectNode();
    c.put("id", "c1");
    c.put("title", "Golden Hour");
    c.put("description", "Photograph the light.");
    c.put("category", "photography");
    c.put("status", "draft");
    c.put("start_date", day(60));
    c.put("end_date", day(90));
    c.put("voting_end_date", day(100));
    c.put("cover_image", "https://x/cover.jpg");
    c.putArray("age_divisions").add("adults");
    c.putArray("accepted_entry_types").add("image");
    c.put("entry_fee", 0);
    c.put("judge_weight", 100);
    c.put("public_weight", 0);
    c.put("judges_required", 3);
    c.put("content_type", "admin_managed");
    ObjectNode rules = c.putObject("results_rules");
    ObjectNode award = rules.putArray("awards").addObject();
    award.put("key", "official");
    award.put("label", "Winner");
    award.put("basis", "judges");
    award.put("places", 3);
    rules.put("tie_break_primary", "judge_score");
    rules.put("tie_break_secondary", "earliest_submission");
    rules.put("joint_winners_allowed", false);
    rules.put("unresolved_tie_method", "additional_judging");

    ObjectNode r = c.putObject("readiness");
    r.putObject("structure").put("expected_entries", 200).put("venue_type", "virtual");
    r.putObject("judging").put("conflict_policy", "recuse_and_replace").put("results_approver", "approver@53.com")
        .put("assessments_per_entry", 3).put("minutes_per_assessment", 5).put("contingency_pct", 20)
        .put("hours_per_judge", 30);
    ArrayNode staff = r.putObject("staffing").putArray("assignments");
    staff.addObject().put("role", "moderator").put("email", "mod@53.com").put("hours", 10).put("confirmed", true);
    staff.addObject().put("role", "support").put("email", "help@53.com").put("hours", 5).put("confirmed", true);
    staff.addObject().put("role", "results_approver").put("email", "approver@53.com").put("hours", 2).put("confirmed", true);
    r.putObject("legal").putArray("risks").addObject().put("title", "Late judging").put("likelihood", 2).put("impact", 2);
    ObjectNode mk = r.putObject("marketing");
    mk.putArray("items").addObject().put("title", "Save the date").put("scheduled_for", TODAY.plusDays(10).toString())
        .put("status", "approved");
    mk.putObject("preview").put("headline", "Golden Hour is coming");
    return c;
  }

  static ObjectNode platform(String type, Object... kv) {
    ObjectNode n = M.createObjectNode();
    n.put("type", type);
    n.put("id", "platform:" + type + ":" + kv.length + ":" + (kv.length > 1 ? kv[1] : ""));
    for (int i = 0; i < kv.length; i += 2) n.set((String) kv[i], M.valueToTree(kv[i + 1]));
    return n;
  }

  static JudgeMatcher.Candidate judge(String name, String email, String status) {
    return new JudgeMatcher.Candidate("j-" + name, name, email, "active", "state", "NSW",
        List.of("photography"), List.of(), List.of("any time"), "verified", TODAY.plusYears(2), true, "",
        null, 0, 0, 2, 0, status);
  }

  static ReadinessFacts readyFacts() {
    ReadinessFacts f = new ReadinessFacts();
    f.today = TODAY;
    f.challenge = challenge();
    f.platform.add(platform("policy", "policy_key", "privacy", "version", "3", "approved_by", "legal@53.com"));
    f.platform.add(platform("policy", "policy_key", "terms_of_use", "version", "2", "approved_by", "legal@53.com"));
    f.platform.add(platform("policy", "policy_key", "complaints", "version", "1", "approved_by", "legal@53.com"));
    f.platform.add(platform("policy", "policy_key", "child_safety", "version", "1", "approved_by", "legal@53.com"));
    f.platform.add(platform("policy", "policy_key", "refund", "version", "1", "approved_by", "legal@53.com"));
    f.platform.add(platform("insurance", "policy_type", "public_liability", "policy_number", "PL-1", "insurer", "QBE",
        "expires_on", TODAY.plusYears(1).toString(), "covers_minors", true, "approved_by", "legal@53.com"));
    f.platform.add(platform("child_safety_config", "adult_minor_private_messaging", "disabled",
        "minor_public_display", "first_name_state"));
    f.platform.add(platform("payment_config", "provider", "stripe", "fee_bps", 175, "fee_fixed_cents", 30,
        "approved_by", "finance@53.com"));
    f.platform.add(platform("tax_config", "registered", true, "rate_bps", 1000, "prices_include_tax", true));
    f.panel.add(judge("Ana", "ana@x.com", "accepted"));
    f.panel.add(judge("Ben", "ben@x.com", "accepted"));
    f.panel.add(judge("Cy", "cy@x.com", "accepted"));
    f.promoterAppointed = true;
    f.termsStatus = "published";
    f.complianceGateBlocked = false;
    f.consentWorkflowActive = true;
    passChecks(f);
    approve(f, "marketing.preview");
    approve(f, "legal.insurance");
    return f;
  }

  static void passChecks(ReadinessFacts f) {
    for (String k : List.of("database", "storage", "entry_flow", "email", "payments", "video_storage", "voting_window")) {
      ObjectNode e = M.createObjectNode();
      e.put("check", k);
      e.put("passed", true);
      e.put("checked_at", f.today + "T01:00:00Z");
      e.put("config_hash", ReadinessEngine.techHash(f.challenge));
      f.evidence.put(k, e);
    }
  }

  /** Records a verification against the configuration as it is now. */
  static void approve(ReadinessFacts f, String code) {
    Map<String, Object> r = req(ReadinessEngine.evaluate(f), code);
    ObjectNode a = M.createObjectNode();
    a.put("code", code);
    a.put("status", "verified");
    a.put("by", "admin@53.com");
    a.put("at", f.today + "T02:00:00Z");
    a.put("evidence_ref", "DOC-1");
    a.put("config_hash", (String) r.get("config_hash"));
    f.approvals.put(code, a);
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> req(Map<String, Object> report, String code) {
    return ((List<Map<String, Object>>) report.get("requirements")).stream()
        .filter(m -> code.equals(m.get("code"))).findFirst().orElseThrow(() -> new AssertionError("no " + code));
  }

  static String status(Map<String, Object> report, String code) {
    return (String) req(report, code).get("status");
  }

  static ObjectNode r(ReadinessFacts f) {
    return (ObjectNode) f.challenge.path("readiness");
  }

  static ObjectNode c(ReadinessFacts f) {
    return (ObjectNode) f.challenge;
  }

  static List<Map<String, Object>> blockers(Map<String, Object> report, Stage s) {
    return ReadinessEngine.blockersFor(report, s);
  }

  static Set<String> codes(List<Map<String, Object>> rows) {
    return Set.copyOf(rows.stream().map(m -> (String) m.get("code")).toList());
  }

  // ═══════════════════════════════ scenarios ══════════════════════════════

  @Test
  void s01_freeAdultsOnlyPhotoCompetition_irrelevantItemsAreNotApplicable() {
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    for (String na : List.of("finance.payment_config", "finance.refund_policy", "finance.approval", "tech.payments",
        "details.venue", "child.guardian_consent", "child.messaging", "child.pii", "judging.screening",
        "staffing.child_safety_officer", "tech.video", "legal.copyright", "tech.voting_integrity",
        "structure.rounds", "finance.prize_funding")) {
      assertEquals("not_applicable", status(rep, na), na);
    }
    assertEquals(0, rep.get("blocker_count"), () -> String.valueOf(rep.get("blockers")));
    assertTrue((Boolean) rep.get("can_advance"));
  }

  @Test
  void s02_paidWithMinors_needsChildSafetyAndFinanceSignOff() {
    c(f).put("entry_fee", 20);
    ((ArrayNode) f.challenge.path("age_divisions")).add("teens");
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("auto_verified", status(rep, "child.guardian_consent"));
    // No child safety officer or WWCC per challenge: covered by policy.
    assertEquals("not_applicable", status(rep, "staffing.child_safety_officer"));
    assertEquals("not_applicable", status(rep, "staffing.wwcc"));
    assertEquals("not_applicable", status(rep, "judging.screening"));
    assertEquals("pending_review", status(rep, "finance.approval"));
    // The fee changed after the checks ran: the payment evidence is stale.
    assertEquals("expired", status(rep, "tech.payments"));
    Set<String> reg = codes(blockers(rep, Stage.REGISTRATION_OPEN));
    assertFalse(reg.contains("staffing.child_safety_officer"), reg::toString);
    // Financial approval is recommended, not required: shown, never blocking.
    assertFalse(reg.contains("finance.approval"), reg::toString);
    assertEquals(false, req(rep, "finance.approval").get("critical"));
    // A consent tick does not lapse when the challenge changes.
    assertEquals("manually_verified", status(rep, "legal.insurance"));
  }

  @Test
  void s03_multiRoundNational_needsPerRoundJudging() {
    c(f).put("stage", "national");
    ArrayNode rounds = r(f).with("structure").putArray("rounds");
    rounds.addObject().put("name", "State heats").put("expected_entries", 200).putArray("judges").add("ana@x.com").add("ben@x.com");
    rounds.addObject().put("name", "National final").put("expected_entries", 20);
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("action_required", status(rep, "structure.rounds"));
    assertTrue(((String) req(rep, "structure.rounds").get("detail")).contains("National final: 0 of 1"));
    // A per-round judging plan is recommended: flagged, but it does not block.
    assertFalse(codes(blockers(rep, Stage.SUBMISSIONS_OPEN)).contains("structure.rounds"));
    ((ObjectNode) rounds.get(1)).putArray("judges").add("cy@x.com");
    assertEquals("auto_verified", status(ReadinessEngine.evaluate(f), "structure.rounds"));
  }

  @Test
  void s04_publicVoting_needsIntegrityControlsAndLegalPosition() {
    c(f).put("judge_weight", 70).put("public_weight", 30);
    passChecks(f);
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    // No per-challenge configuration: the built-in voting rules apply.
    assertEquals("auto_verified", status(rep, "tech.voting_integrity"));
    assertTrue(((String) req(rep, "tech.voting_integrity").get("detail")).startsWith("Built-in"));
    // A consent tick, still to give.
    assertEquals("pending_review", status(rep, "legal.voting_opinion"));
    assertTrue(codes(blockers(rep, Stage.JUDGING_VOTING)).contains("legal.voting_opinion"));
    assertFalse(codes(blockers(rep, Stage.JUDGING_VOTING)).contains("tech.voting_integrity"));
    assertTrue(blockers(rep, Stage.SUBMISSIONS_OPEN).isEmpty(), "voting items do not block opening submissions");

    ObjectNode vc = M.createObjectNode();
    vc.put("voting_purpose", "weighted_component");
    vc.put("identity_verification", "account");
    vc.put("anti_bot_controls", "[\"rate_limit\",\"captcha\"]");
    vc.put("votes_per_person_per_account", 1);
    vc.put("legal_opinion_reference", "OP-22");
    f.votingConfig = vc;
    rep = ReadinessEngine.evaluate(f);
    assertEquals("auto_verified", status(rep, "tech.voting_integrity"));
    assertEquals("auto_verified", status(rep, "legal.voting_opinion"));
  }

  @Test
  void s05_insufficientJudges_fromTheWorkloadCalculator() {
    r(f).with("structure").put("expected_entries", 1000);
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    @SuppressWarnings("unchecked")
    Map<String, Object> w = (Map<String, Object>) ((Map<String, Object>) rep.get("calculators")).get("judge_workload");
    assertEquals(10L, w.get("min_judges"));
    assertEquals("action_required", status(rep, "judging.panel_size"));
    assertTrue(codes(blockers(rep, Stage.SUBMISSIONS_OPEN)).contains("judging.panel_size"));
  }

  @Test
  void s06_insuranceIsAConsentTick_noRegisterEntryNeeded() {
    f.platform.removeIf(p -> "insurance".equals(p.path("type").asText()));
    // Ticked (in the fixture): enough on its own, with nothing in the register.
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("manually_verified", status(rep, "legal.insurance"));
    assertFalse(codes(blockers(rep, Stage.REGISTRATION_OPEN)).contains("legal.insurance"));
    // Not ticked: it waits for the tick, with no reference number asked for.
    f.approvals.remove("legal.insurance");
    rep = ReadinessEngine.evaluate(f);
    assertEquals("pending_review", status(rep, "legal.insurance"));
    assertEquals("manual", req(rep, "legal.insurance").get("kind"));
    assertEquals(false, req(rep, "legal.insurance").get("statutory"));
  }

  @Test
  void s07_unconfirmedPrize_blocksRegistrationAndCannotBeAdvertised() {
    ObjectNode fin = r(f).putObject("finance");
    fin.putArray("prizes").addObject().put("label", "Cash prize").put("amount_cents", 100_000).put("type", "cash")
        .put("funding_status", "pending");
    ((ArrayNode) r(f).path("marketing").path("items")).addObject().put("title", "Win $1,000")
        .put("scheduled_for", TODAY.plusDays(20).toString()).put("status", "approved").putArray("claims").add("prize");
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("pending_review", status(rep, "finance.prize_funding"));
    assertEquals("failed", status(rep, "marketing.claims"));
    assertTrue(codes(blockers(rep, Stage.COMING_SOON)).contains("marketing.claims"));
    assertTrue(codes(blockers(rep, Stage.REGISTRATION_OPEN)).contains("finance.prize_funding"));

    // Confirmed, then verified by finance: both clear.
    ((ObjectNode) fin.path("prizes").get(0)).put("funding_status", "confirmed");
    assertEquals("pending_review", status(ReadinessEngine.evaluate(f), "finance.prize_funding"));
    approve(f, "finance.prize_funding");
    rep = ReadinessEngine.evaluate(f);
    assertEquals("manually_verified", status(rep, "finance.prize_funding"));
    assertEquals("auto_verified", status(rep, "marketing.claims"));
  }

  @Test
  void s08_missingGuardianConsent_blocksMinorsUntilTicked() {
    ((ArrayNode) f.challenge.path("age_divisions")).add("children");
    f.consentWorkflowActive = false;
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("pending_review", status(rep, "child.guardian_consent"));
    assertTrue(codes(blockers(rep, Stage.REGISTRATION_OPEN)).contains("child.guardian_consent"));
    approve(f, "child.guardian_consent");
    rep = ReadinessEngine.evaluate(f);
    assertEquals("manually_verified", status(rep, "child.guardian_consent"));
    assertFalse(codes(blockers(rep, Stage.REGISTRATION_OPEN)).contains("child.guardian_consent"));
  }

  @Test
  void s09_conflictingJudgeAssignment_isFlaggedAndNeverSuggested() {
    f.ownerEmails.add("ana@x.com");
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("failed", status(rep, "judging.conflicts"));
    assertTrue(((String) req(rep, "judging.conflicts").get("detail")).contains("Ana"));

    JudgeMatcher.Profile p = ReadinessEngine.profile(f);
    JudgeMatcher.Candidate ana = new JudgeMatcher.Candidate("j-Ana", "Ana", "ana@x.com", "active", "state", "NSW",
        List.of("photography"), List.of(), List.of("any time"), "verified", TODAY.plusYears(2), true, "", null,
        0, 0, 0, 0, null);
    JudgeMatcher.Candidate dee = new JudgeMatcher.Candidate("j-Dee", "Dee", "dee@x.com", "active", "state", "NSW",
        List.of("photography"), List.of(), List.of("weekends"), "", null, true,
        "I mentor entrants of Golden Hour", null, 0, 0, 0, 0, null);
    JudgeMatcher.Candidate eve = new JudgeMatcher.Candidate("j-Eve", "Eve", "eve@x.com", "active", "state", "VIC",
        List.of("photography"), List.of(), List.of("any time"), "", null, true, "", null, 1, 0, 3, 0, null);
    Map<String, Object> ranked = JudgeMatcher.rank(List.of(ana, dee, eve), p);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> eligible = (List<Map<String, Object>>) ranked.get("eligible");
    assertEquals(List.of("eve@x.com"), eligible.stream().map(m -> m.get("email")).toList());
  }

  @Test
  void s10_staffingIsNotCheckedPerChallenge() {
    ((ArrayNode) r(f).path("staffing").path("assignments")).remove(0);
    f.staffHoursElsewhere.put("help@53.com", 36.0);
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("not_applicable", status(rep, "staffing.moderation"));
    assertFalse(codes(blockers(rep, Stage.SUBMISSIONS_OPEN)).contains("staffing.moderation"));
    assertEquals("not_applicable", status(rep, "staffing.overallocation"));
  }

  @Test
  void s11_unresolvedTie_isTieBreakPendingAndBlocksResults() {
    c(f).put("status", "voting");
    f.resultStatus = "tie_break_pending";
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("failed", status(rep, "results.ties"));
    assertTrue(((String) req(rep, "results.ties").get("detail")).toLowerCase().contains("tie-break pending"));
    assertTrue(codes(blockers(rep, Stage.RESULTS)).contains("results.ties"));
    f.resultStatus = "finalized";
    rep = ReadinessEngine.evaluate(f);
    assertTrue(blockers(rep, Stage.RESULTS).isEmpty(), () -> blockers(ReadinessEngine.evaluate(f), Stage.RESULTS).toString());
  }

  @Test
  void s12_failedTechnicalCheck_fails() {
    ((ObjectNode) f.evidence.get("storage")).put("passed", false).put("detail", "disk full");
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("failed", status(rep, "tech.platform_health"));
    assertTrue(codes(blockers(rep, Stage.SUBMISSIONS_OPEN)).contains("tech.platform_health"));
    f.evidence.remove("entry_flow");
    assertEquals("action_required", status(ReadinessEngine.evaluate(f), "tech.entry_flow"));
  }

  @Test
  void s13_allVerified_is100PercentAndMayAdvance() {
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals(100, rep.get("overall_percent"));
    assertEquals(0, rep.get("blocker_count"));
    assertEquals(0, rep.get("warning_count"));
    assertEquals("results", rep.get("permitted_stage"));
  }

  @Test
  void s13b_aCriticalBlockerAlwaysBlocks_whateverThePercentage() {
    f.promoterAppointed = false;
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertTrue((Integer) rep.get("overall_percent") >= 90, "nearly everything is verified");
    assertTrue((Integer) rep.get("overall_percent") < 100);
    assertTrue(codes(blockers(rep, Stage.REGISTRATION_OPEN)).contains("legal.promoter"));
    assertEquals("eoi", rep.get("permitted_stage"));
  }

  @Test
  void s14_requirementsChangingAfterApproval_invalidateTheApprovalAndEvidence() {
    // The public preview needs no approval: it follows the challenge.
    c(f).put("title", "Golden Hour 2027");
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("auto_verified", status(rep, "marketing.preview"));

    c(f).put("end_date", day(95));
    rep = ReadinessEngine.evaluate(f);
    assertEquals("expired", status(rep, "tech.platform_health"));
    assertEquals("expired", status(rep, "tech.entry_flow"));
  }

  @Test
  void techHash_ignoresFormattingFromTheLiveForm() {
    ObjectNode saved = M.createObjectNode().put("entry_fee", "10.00").put("start_date", "2026-12-10T00:00:00Z")
        .put("end_date", "2027-01-10T00:00:00").put("public_weight", 30);
    saved.putArray("accepted_entry_types").add("video").add("photo");
    saved.putObject("division_fee_overrides");
    ObjectNode form = M.createObjectNode().put("entry_fee", 10).put("start_date", "2026-12-10T00:00:00.000Z")
        .put("end_date", "2027-01-10T00:00:00.000Z").put("public_weight", "30");
    form.putArray("accepted_entry_types").add("photo").add("video");
    assertEquals(ReadinessEngine.techHash(saved), ReadinessEngine.techHash(form));
    form.put("entry_fee", 12);
    assertNotEquals(ReadinessEngine.techHash(saved), ReadinessEngine.techHash(form));
  }

  @Test
  void s14b_evidenceOlderThanAWeekExpires() {
    f.today = TODAY.plusDays(8);
    assertEquals("expired", status(ReadinessEngine.evaluate(f), "tech.platform_health"));
  }

  @Test
  void oldRiskData_noLongerBlocks() {
    // The risk register was removed from the form; leftover data must not block invisibly.
    ((ArrayNode) r(f).path("legal").path("risks")).addObject().put("title", "Venue collapse")
        .put("likelihood", 4).put("impact", 5);
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals("not_applicable", status(rep, "legal.critical_risks"));
    assertEquals("not_applicable", status(rep, "legal.risk_register"));
    assertFalse(codes(blockers(rep, Stage.COMING_SOON)).contains("legal.critical_risks"));
  }

  @Test
  void pastOpeningDateNeverBlocks_andWeightsAreConfigurable() {
    c(f).put("start_date", day(-1));
    assertEquals("auto_verified", status(ReadinessEngine.evaluate(f), "details.dates"));
    c(f).put("end_date", day(-2));
    assertEquals("failed", status(ReadinessEngine.evaluate(f), "details.dates"), "deadline before opening still fails");
    f.weights.put("marketing", 0);
    assertNotEquals(null, ReadinessEngine.evaluate(f).get("overall_percent"));
  }

  @Test
  void grandfatheredLiveChallenge_isStillEvaluatedButNotForcedBack() {
    c(f).put("status", "active");
    f.grandfathered = true;
    f.promoterAppointed = false;
    Map<String, Object> rep = ReadinessEngine.evaluate(f);
    assertEquals(Boolean.TRUE, rep.get("grandfathered"));
    assertEquals("submissions_open", rep.get("current_stage"));
  }

  // ═══════════════════════════════ calculators ════════════════════════════

  @Nested
  class CalculatorTests {

    @Test
    void judgeWorkload_specExample() {
      Map<String, Object> w = Calculators.judgeWorkload(500, 3, 5, 20, 30);
      assertEquals(1500L, w.get("assessments"));
      assertEquals(150.0, w.get("hours"));
      assertEquals(5L, w.get("min_judges"));
    }

    @Test
    void judgeWorkload_roundsUp() {
      assertEquals(6L, Calculators.judgeWorkload(501, 3, 5, 20, 30).get("min_judges"));
      assertEquals(0L, Calculators.judgeWorkload(0, 3, 5, 20, 30).get("min_judges"));
    }

    @Test
    void finance_integerCents_onlyConfirmedSponsorshipCounts() {
      List<Map<String, Object>> exp = List.of(Map.of("label", "Hosting", "amount_cents", 50_000L));
      List<Map<String, Object>> prizes = List.of(Map.of("label", "1st", "amount_cents", 100_000L, "type", "cash",
          "funding_status", "confirmed"));
      List<Map<String, Object>> spons = List.of(
          Map.of("name", "Acme", "amount_cents", 60_000L, "status", "confirmed"),
          Map.of("name", "Maybe Co", "amount_cents", 500_000L, "status", "pending"));
      Map<String, Object> fin = Calculators.finance(2_000, 100, 175, 30, exp, prizes, spons, 1000, true);
      assertEquals(200_000L, fin.get("gross_fee_cents"));
      assertEquals(3_000L + 3_500L, fin.get("processing_cents"));
      assertEquals(193_500L, fin.get("net_fee_cents"));
      assertEquals(60_000L, fin.get("confirmed_sponsorship_cents"));
      assertEquals(500_000L, fin.get("pending_sponsorship_cents"));
      assertEquals(253_500L - 150_000L, fin.get("projected_net_cents"));
      // per-entry net = 2000 - 30 - 35 = 1935; shortfall 150000-60000 = 90000 → 47 entries
      assertEquals(47L, fin.get("break_even_entries"));
      assertEquals(18_181L, fin.get("tax_on_fees_cents"));
      assertEquals(true, fin.get("prize_funding_covered"));
    }

    @Test
    void finance_noTaxRateIsEverAssumed() {
      Map<String, Object> fin = Calculators.finance(2_000, 10, 0, 0, List.of(), List.of(), List.of(), null, true);
      assertEquals("unconfigured", fin.get("tax_status"));
      assertFalse(fin.containsKey("tax_on_fees_cents"));
    }

    @Test
    void marketing_compressedWhenShort_neverInThePast() {
      LocalDate open = TODAY.plusDays(20);
      List<Map<String, Object>> plan = Calculators.marketingPlan(open, TODAY);
      assertEquals(8, plan.size());
      LocalDate prev = TODAY;
      for (Map<String, Object> s : plan) {
        LocalDate d = LocalDate.parse((String) s.get("scheduled_for"));
        assertFalse(d.isBefore(TODAY));
        assertFalse(d.isBefore(prev));
        assertTrue((Boolean) s.get("compressed"));
        prev = d;
      }
      assertEquals(open.toString(), plan.get(7).get("scheduled_for"));
      List<Map<String, Object>> full = Calculators.marketingPlan(TODAY.plusDays(90), TODAY);
      assertEquals(TODAY.plusDays(30).toString(), full.get(0).get("scheduled_for"));
      assertTrue(Calculators.marketingPlan(TODAY.minusDays(1), TODAY).isEmpty());
    }

    @Test
    void forecast_isLabelledAsForecast() {
      Map<String, Object> fc = Calculators.forecast(300, 10, 60, TODAY, TODAY.plusDays(30), 12);
      assertEquals("forecast", fc.get("kind"));
      assertTrue(((String) fc.get("label")).startsWith("Forecast"));
      assertEquals(500L, fc.get("forecast_registrations"));
      assertEquals(12L, fc.get("actual_submissions"));
    }

    @Test
    void staffing_suggestedHoursDoNotCountAsConfirmed() {
      Map<String, Object> s = Calculators.staffing(600, 1000, 2, 5, 10, 0, false, false,
          List.of(Map.of("role", "moderator", "hours", 20, "confirmed", false)));
      @SuppressWarnings("unchecked")
      Map<String, Object> mod = ((List<Map<String, Object>>) s.get("roles")).get(0);
      assertEquals(20.0, mod.get("hours_needed"));
      assertEquals(0.0, mod.get("hours_confirmed"));
      assertEquals(20.0, mod.get("hours_suggested"));
      assertEquals(false, mod.get("covered"));
    }
  }

  @Test
  void statusesHaveTheSpecLabels() {
    assertEquals(List.of("Auto Verified", "Manually Verified", "Pending Review", "Action Required", "Failed",
        "Expired", "N/A"), java.util.Arrays.stream(ReadinessStatus.values()).map(ReadinessStatus::label).toList());
    JsonNode unused = M.createObjectNode();
    assertTrue(unused.isObject());
  }
}
