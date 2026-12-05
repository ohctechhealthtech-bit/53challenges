package com.fiftythree.challenges.readiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fiftythree.challenges.results.CompetitionRules;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The rules-based readiness engine. Pure: {@link ReadinessFacts} in, a report
 * out — no Spring, no database, no clock but {@code facts.today}.
 *
 * <p>Every requirement is one of three kinds:
 * <ul>
 *   <li><b>auto</b> — decided from data and real check evidence alone;
 *   <li><b>manual</b> — needs a person's recorded verification;
 *   <li><b>auto+manual</b> — the data must pass first, then a person signs off
 *       (insurance adequacy, prize funding, financial approval ...).
 * </ul>
 * A manual verification stores a fingerprint of the configuration it looked
 * at; when that configuration changes the verification lapses to EXPIRED, so
 * an approval never silently covers something it did not see.
 *
 * <p>Nothing here certifies legal compliance. Legal and safety items are only
 * ever satisfied by a human-cleared record (compliance gate, promoter
 * appointment, approved policy, insurance approval) — never by inference.
 */
public final class ReadinessEngine {

  /** Version of the rule set below; recorded with every evaluation. */
  public static final String RULES_VERSION = "2026.12-1";

  public static final Map<String, Integer> DEFAULT_WEIGHTS = defaultWeights();
  public static final Map<String, String> CATEGORY_LABELS = categoryLabels();
  /** Evidence older than this is expired. */
  public static final int EVIDENCE_MAX_AGE_DAYS = 7;
  /** likelihood × impact at or above this is a critical risk (5 × 5 scale). */
  public static final int CRITICAL_RISK_SCORE = 15;

  private static Map<String, Integer> defaultWeights() {
    Map<String, Integer> m = new LinkedHashMap<>();
    m.put("details", 10);
    m.put("structure", 15);
    m.put("judging", 10);
    m.put("staffing", 15);
    m.put("finance", 15);
    m.put("legal", 15);
    m.put("technical", 15);
    m.put("marketing", 5);
    return m;
  }

  private static Map<String, String> categoryLabels() {
    Map<String, String> m = new LinkedHashMap<>();
    m.put("details", "Details");
    m.put("structure", "Structure & Rules");
    m.put("judging", "Judges & Judging");
    m.put("staffing", "Staffing");
    m.put("finance", "Finance, Budget & Prizes");
    m.put("legal", "Legal, Insurance & Child Safety");
    m.put("technical", "Technical Readiness");
    m.put("marketing", "Marketing");
    return m;
  }

  /** One evaluated requirement. */
  public record Item(
      String code, String category, String title, ReadinessStatus status, boolean critical, Stage stage,
      String kind, boolean restricted, boolean statutory, String detail, String action, String owner,
      String configHash, LocalDate due) {

    public Map<String, Object> toMap() {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("code", code);
      m.put("category", category);
      m.put("title", title);
      m.put("status", status.code());
      m.put("status_label", status.label());
      m.put("colour", status.colour());
      m.put("critical", critical);
      m.put("stage", stage.code());
      m.put("stage_label", stage.label());
      m.put("kind", kind);
      m.put("restricted", restricted);
      m.put("statutory", statutory);
      m.put("detail", detail);
      m.put("action", action);
      m.put("owner", owner);
      m.put("config_hash", configHash);
      m.put("due", due == null ? null : due.toString());
      return m;
    }
  }

  private ReadinessEngine() {}

  // ═══════════════════════════════ evaluate ═══════════════════════════════

  public static Map<String, Object> evaluate(ReadinessFacts f) {
    Ctx x = new Ctx(f);
    List<Item> items = new ArrayList<>();
    details(x, items);
    structure(x, items);
    judging(x, items);
    staffing(x, items);
    finance(x, items);
    legal(x, items);
    technical(x, items);
    marketing(x, items);
    results(x, items);
    return report(x, items);
  }

  // ─────────────────────────────── details ────────────────────────────────

  private static void details(Ctx x, List<Item> out) {
    JsonNode c = x.c;
    List<String> missing = new ArrayList<>();
    if (blank(c.path("title").asText(""))) missing.add("title");
    if (blank(c.path("description").asText(""))) missing.add("description");
    if (blank(c.path("category").asText(""))) missing.add("category");
    out.add(x.auto("details.basics", "details", "Title, description and category", true, Stage.COMING_SOON,
        missing.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        missing.isEmpty() ? "Complete." : "Missing: " + String.join(", ", missing) + ".",
        "Fill in the challenge details.", "host"));

    LocalDate start = x.start;
    LocalDate end = x.end;
    ReadinessStatus ds;
    String dd;
    if (start == null || end == null) {
      ds = ReadinessStatus.ACTION_REQUIRED;
      dd = "Opening date and submission deadline are required.";
    } else if (end.isBefore(start)) {
      ds = ReadinessStatus.FAILED;
      dd = "The submission deadline is before the opening date.";
    } else if (x.stageNow == Stage.DRAFT || x.stageNow.ordinal() < Stage.SUBMISSIONS_OPEN.ordinal()) {
      if (start.isBefore(x.f.today) && !x.f.grandfathered) {
        // The admin decides the dates: a past opening date only means it
        // opens as soon as it is ready, so it never blocks.
        ds = ReadinessStatus.AUTO_VERIFIED;
        dd = "The opening date (" + start + ") has passed: it opens as soon as it is ready. Submissions close " + end + ".";
      } else {
        ds = ReadinessStatus.AUTO_VERIFIED;
        dd = "Opens " + start + ", submissions close " + end + ".";
      }
    } else {
      ds = ReadinessStatus.AUTO_VERIFIED;
      dd = "Opens " + start + ", submissions close " + end + ".";
    }
    out.add(x.auto("details.dates", "details", "Competition dates are valid", true, Stage.COMING_SOON,
        ds, dd, "Set valid future dates.", "host"));

    out.add(x.auto("details.eligibility", "details", "Eligibility and age divisions set", true,
        Stage.REGISTRATION_OPEN,
        x.divisions.isEmpty() ? ReadinessStatus.ACTION_REQUIRED : ReadinessStatus.AUTO_VERIFIED,
        x.divisions.isEmpty() ? "No age division chosen." : "Divisions: " + String.join(", ", x.divisions)
            + (x.minors ? " (minors may enter)." : " (adults only)."),
        "Choose who may enter.", "host"));

    boolean cover = !blank(c.path("cover_image").asText("")) || !blank(c.path("cover_video").asText(""));
    out.add(x.auto("details.cover", "details", "Cover image or video", false, Stage.COMING_SOON,
        cover ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        cover ? "Set." : "No cover yet.", "Add a cover image.", "host"));

    if (x.virtual) {
      out.add(x.na("details.venue", "details", "Venue booked and accessible", Stage.REGISTRATION_OPEN,
          "Virtual competition: no venue needed."));
    } else {
      JsonNode venue = x.r.path("structure").path("venue");
      ReadinessStatus pre = blank(venue.path("name").asText("")) ? ReadinessStatus.ACTION_REQUIRED : null;
      out.add(x.manual("details.venue", "details", "Venue booked and accessible", true, Stage.REGISTRATION_OPEN,
          false, false, pre, pre == null ? "Venue: " + venue.path("name").asText("") : "No venue recorded.",
          "Record the venue booking and have it verified.", "operations", venue));
    }
  }

  // ────────────────────────────── structure ───────────────────────────────

  private static void structure(Ctx x, List<Item> out) {
    CompetitionRules rules = null;
    String rulesError = null;
    try {
      rules = CompetitionRules.from(x.c.path("results_rules"));
    } catch (IllegalArgumentException e) {
      rulesError = e.getMessage();
    }
    out.add(x.auto("structure.rules", "structure", "Competition rules are valid", true, Stage.REGISTRATION_OPEN,
        rules == null ? ReadinessStatus.FAILED : ReadinessStatus.AUTO_VERIFIED,
        rules == null ? rulesError : rules.describe().toString(), "Fix the competition rules.", "host"));

    int jw = (int) Math.round(x.c.path("judge_weight").asDouble(70));
    int pw = (int) Math.round(x.c.path("public_weight").asDouble(30));
    out.add(x.auto("structure.weights", "structure", "Judge and public weights add up to 100", true,
        Stage.REGISTRATION_OPEN,
        jw + pw == 100 && jw >= 0 && pw >= 0 ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.FAILED,
        "Judges " + jw + "% + public " + pw + "% = " + (jw + pw) + "%.", "Make the weights add up to 100.", "host"));

    // Fixed: judges always score the standard four criteria at 25% each
    // (JudgingStore.RUBRIC); there is nothing for a creator to set.
    ReadinessStatus cs = ReadinessStatus.AUTO_VERIFIED;
    String cd = "Standard rubric: theme interpretation, originality & creativity, technical skill, emotional impact — 25% each.";
    out.add(x.auto("structure.criteria", "structure", "Judging criteria weights add up to 100", true,
        Stage.REGISTRATION_OPEN, cs, cd, "Adjust the criteria weights.", "host"));

    ReadinessStatus ts;
    String td;
    if (rules == null) {
      ts = ReadinessStatus.FAILED;
      td = "Rules are invalid.";
    } else if ("none".equals(rules.tieBreakPrimary())
        || !CompetitionRules.UNRESOLVED.containsKey(rules.unresolvedTieMethod())) {
      ts = ReadinessStatus.ACTION_REQUIRED;
      td = "No automatic tie-break is set. Ties would be marked \"tie-break pending\" and never decided arbitrarily, "
          + "but participants must be told the method in advance.";
    } else {
      ts = ReadinessStatus.AUTO_VERIFIED;
      td = "Ties: " + CompetitionRules.TIE_BREAKS.get(rules.tieBreakPrimary()) + ", then "
          + CompetitionRules.TIE_BREAKS.getOrDefault(rules.tieBreakSecondary(), "-") + "; unresolved → "
          + rules.unresolvedTieMethod().replace('_', ' ') + ".";
    }
    out.add(x.auto("structure.tie_break", "structure", "Tie-break rules defined", true, Stage.REGISTRATION_OPEN,
        ts, td, "Choose a tie-break method.", "host"));

    // Fixed rules, not settings: a judge can never enter or vote in a
    // challenge they judge (JudgeConflictService, JudgingStore.invite), and
    // results are sent for approval automatically and approved once by any
    // admin (ResultsService.autoSubmit).
    out.add(x.auto("structure.conflict_policy", "structure", "Conflict-of-interest handling defined", true,
        Stage.SUBMISSIONS_OPEN, ReadinessStatus.AUTO_VERIFIED,
        "Judges can't enter or vote in a challenge they judge, and someone who entered can't judge it.",
        "", "host"));
    out.add(x.auto("structure.results_approver", "structure", "Independent results approver assigned", true,
        Stage.JUDGING_VOTING, ReadinessStatus.AUTO_VERIFIED,
        "The system calculates the results and sends them once for approval; any admin approves them.",
        "", "admin"));

    JsonNode rounds = x.r.path("structure").path("rounds");
    if (!rounds.isArray() || rounds.size() <= 1) {
      out.add(x.na("structure.rounds", "structure", "Per-round judging plan", Stage.SUBMISSIONS_OPEN,
          "Single round."));
    } else {
      List<String> problems = new ArrayList<>();
      int i = 0;
      for (JsonNode rd : rounds) {
        i++;
        String name = rd.path("name").asText("Round " + i);
        long entries = rd.path("expected_entries").asLong(i == 1 ? x.expectedEntries : 0);
        Map<String, Object> w = Calculators.judgeWorkload(entries,
            rd.path("assessments_per_entry").asInt(x.assessments), rd.path("minutes_per_assessment").asInt(x.minutes),
            x.contingency, x.hoursPerJudge);
        long needJudges = Math.max(1, (Long) w.get("min_judges"));
        int have = rd.path("judges").isArray() ? rd.path("judges").size() : 0;
        if (entries <= 0) problems.add(name + ": expected entries not set");
        else if (have < needJudges) problems.add(name + ": " + have + " of " + needJudges + " judges assigned");
      }
      out.add(x.auto("structure.rounds", "structure", "Per-round judging plan", true, Stage.SUBMISSIONS_OPEN,
          problems.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          problems.isEmpty() ? rounds.size() + " rounds, each with enough judges." : String.join("; ", problems) + ".",
          "Plan judges for every round.", "admin"));
    }

    out.add(x.auto("structure.capacity", "structure", "Expected entries estimated", false, Stage.REGISTRATION_OPEN,
        x.expectedEntries > 0 ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        x.expectedEntries > 0 ? "Planning for " + x.expectedEntries + " entries." : "No entry estimate: "
            + "the judge, staffing and finance calculators need one.",
        "Estimate expected entries.", "host"));
  }

  // ─────────────────────────────── judging ────────────────────────────────

  private static void judging(Ctx x, List<Item> out) {
    long workloadMin = (Long) x.workload.get("min_judges");
    int required = (int) Math.max(Math.max(1, x.c.path("judges_required").asInt(3)), workloadMin);
    long accepted = x.f.panel.stream().filter(j -> "accepted".equals(j.panelStatusHere())).count();
    long pending = x.f.panel.stream().filter(j -> "pending".equals(j.panelStatusHere())).count();
    ReadinessStatus ps;
    if (accepted >= required) ps = ReadinessStatus.AUTO_VERIFIED;
    else if (accepted + pending >= required) ps = ReadinessStatus.PENDING_REVIEW;
    else ps = ReadinessStatus.ACTION_REQUIRED;
    out.add(x.auto("judging.panel_size", "judging", "Enough confirmed judges", true, Stage.SUBMISSIONS_OPEN, ps,
        accepted + " accepted, " + pending + " invited; " + required + " needed (workload calculator: "
            + workloadMin + ", challenge setting: " + x.c.path("judges_required").asInt(3) + ").",
        "Invite " + Math.max(0, required - accepted - pending) + " more eligible judges.", "admin"));

    List<String> conflicted = new ArrayList<>();
    for (JudgeMatcher.Candidate j : x.f.panel) {
      Map<String, Object> s = JudgeMatcher.score(j, x.profile, JudgeMatcher.needs(x.profile));
      @SuppressWarnings("unchecked")
      List<String> blocks = (List<String>) s.get("blocked_by");
      if (blocks.stream().anyMatch(b -> b.toLowerCase(Locale.ROOT).contains("conflict"))) {
        conflicted.add(firstNonBlank(j.name(), j.email()));
      }
    }
    out.add(x.auto("judging.conflicts", "judging", "No conflicting judge assignments", true, Stage.SUBMISSIONS_OPEN,
        conflicted.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.FAILED,
        conflicted.isEmpty() ? (x.f.panel.isEmpty() ? "No judges assigned yet." : "No conflicts found.")
            : "Conflict of interest: " + String.join(", ", conflicted) + ".",
        "Withdraw conflicted judges and invite replacements.", "admin"));

    List<String> unsigned = x.f.panel.stream().filter(j -> "accepted".equals(j.panelStatusHere()))
        .filter(j -> !j.agreementSigned()).map(j -> firstNonBlank(j.name(), j.email())).toList();
    out.add(x.auto("judging.agreements", "judging", "Judging agreements signed", true, Stage.SUBMISSIONS_OPEN,
        unsigned.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        unsigned.isEmpty() ? "All accepted judges have signed." : "Unsigned: " + String.join(", ", unsigned) + ".",
        "Get the judging agreement signed.", "admin"));

    if (!x.minors) {
      out.add(x.na("judging.screening", "judging", "Judges hold a Working With Children Check",
          Stage.SUBMISSIONS_OPEN, "Adults only."));
    } else {
      List<String> unscreened = x.f.panel.stream()
          .filter(j -> !JudgeMatcher.wwccValid(j.wwccStatus(), j.wwccExpiry(), x.judgingEnd))
          .map(j -> firstNonBlank(j.name(), j.email())).toList();
      out.add(x.statutory("judging.screening", "judging", "Judges hold a Working With Children Check",
          Stage.SUBMISSIONS_OPEN,
          unscreened.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.FAILED,
          unscreened.isEmpty() ? "Every judge on the panel holds a current WWCC."
              : "No current WWCC covering judging: " + String.join(", ", unscreened) + ".",
          "Replace or screen these judges.", "admin"));
    }

    if (!x.trainingRequired) {
      out.add(x.na("judging.training", "judging", "Judges trained", Stage.SUBMISSIONS_OPEN,
          "The platform does not require judge training."));
    } else {
      List<String> untrained = x.f.panel.stream().filter(j -> !Boolean.TRUE.equals(j.trainingCompleted()))
          .map(j -> firstNonBlank(j.name(), j.email())).toList();
      out.add(x.auto("judging.training", "judging", "Judges trained", false, Stage.SUBMISSIONS_OPEN,
          untrained.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          untrained.isEmpty() ? "All judges trained." : "Not trained: " + String.join(", ", untrained) + ".",
          "Assign the judge training.", "admin"));
    }
  }

  // ─────────────────────────────── staffing ───────────────────────────────

  @SuppressWarnings("unchecked")
  private static void staffing(Ctx x, List<Item> out) {
    List<Map<String, Object>> roles = (List<Map<String, Object>>) x.staffing.get("roles");
    Map<String, Map<String, Object>> byRole = new LinkedHashMap<>();
    for (Map<String, Object> r : roles) byRole.put((String) r.get("role"), r);

    Map<String, Object> mod = byRole.get("moderator");
    out.add(x.auto("staffing.moderation", "staffing", "Moderation hours covered", true, Stage.SUBMISSIONS_OPEN,
        Boolean.TRUE.equals(mod.get("covered")) ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        mod.get("hours_confirmed") + " of " + mod.get("hours_needed") + " moderation hours confirmed"
            + (((Number) mod.get("hours_suggested")).doubleValue() > 0
                ? " (" + mod.get("hours_suggested") + " suggested, not yet confirmed)." : "."),
        "Confirm moderators for the remaining hours.", "operations"));

    Map<String, Object> sup = byRole.get("support");
    out.add(x.auto("staffing.support", "staffing", "Participant support hours covered", false, Stage.SUBMISSIONS_OPEN,
        Boolean.TRUE.equals(sup.get("covered")) ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        sup.get("hours_confirmed") + " of " + sup.get("hours_needed") + " support hours confirmed.",
        "Roster support staff.", "operations"));

    if (!x.minors) {
      out.add(x.na("staffing.child_safety_officer", "staffing", "Child safety officer appointed",
          Stage.REGISTRATION_OPEN, "Adults only."));
      out.add(x.na("staffing.wwcc", "staffing", "Staff in contact with minors hold a WWCC",
          Stage.SUBMISSIONS_OPEN, "Adults only."));
    } else {
      List<JsonNode> cso = x.assignments.stream()
          .filter(a -> "child_safety_officer".equals(a.path("role").asText()) && a.path("confirmed").asBoolean(false))
          .toList();
      boolean csoOk = cso.stream().anyMatch(x::wwccOk);
      out.add(x.statutory("staffing.child_safety_officer", "staffing", "Child safety officer appointed",
          Stage.REGISTRATION_OPEN, csoOk ? ReadinessStatus.AUTO_VERIFIED
              : cso.isEmpty() ? ReadinessStatus.ACTION_REQUIRED : ReadinessStatus.FAILED,
          csoOk ? "Appointed with a current WWCC." : cso.isEmpty() ? "No confirmed child safety officer."
              : "The child safety officer has no current WWCC.",
          "Appoint a child safety officer with a current WWCC.", "admin"));
      List<String> missing = new ArrayList<>();
      for (JsonNode a : x.assignments) {
        if (!a.path("confirmed").asBoolean(false)) continue;
        if (!Set.of("moderator", "support", "child_safety_officer").contains(a.path("role").asText())) continue;
        if (!x.wwccOk(a)) missing.add(firstNonBlank(a.path("name").asText(""), a.path("email").asText("")));
      }
      out.add(x.statutory("staffing.wwcc", "staffing", "Staff in contact with minors hold a WWCC",
          Stage.SUBMISSIONS_OPEN, missing.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.FAILED,
          missing.isEmpty() ? "Every confirmed moderator, support and safety role is screened."
              : "No current WWCC: " + String.join(", ", missing) + ".",
          "Screen or replace these staff.", "admin"));
    }

    List<String> over = new ArrayList<>();
    Map<String, Double> hoursHere = new LinkedHashMap<>();
    for (JsonNode a : x.assignments) {
      if (!a.path("confirmed").asBoolean(false)) continue;
      String e = lower(a.path("email").asText(""));
      if (e.isEmpty()) continue;
      hoursHere.merge(e, a.path("hours").asDouble(0), Double::sum);
    }
    for (var e : hoursHere.entrySet()) {
      JsonNode staff = x.staffRecord(e.getKey());
      double cap = staff == null ? 38 : staff.path("capacity_hours").asDouble(38);
      double total = e.getValue() + x.f.staffHoursElsewhere.getOrDefault(e.getKey(), 0.0);
      if (total > cap + 1e-9) over.add(e.getKey() + " (" + Calculators.round1(total) + " h of " + cap + " h)");
    }
    out.add(x.auto("staffing.overallocation", "staffing", "No staff over-allocated", false, Stage.SUBMISSIONS_OPEN,
        over.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        over.isEmpty() ? "Within capacity across overlapping challenges." : "Over capacity: " + String.join(", ", over) + ".",
        "Rebalance staff hours.", "operations"));

    if (!x.video) {
      out.add(x.na("staffing.technical", "staffing", "Technical support for video", Stage.SUBMISSIONS_OPEN,
          "No video entries."));
    } else {
      Map<String, Object> tech = byRole.get("technical");
      out.add(x.auto("staffing.technical", "staffing", "Technical support for video", false, Stage.SUBMISSIONS_OPEN,
          Boolean.TRUE.equals(tech.get("covered")) ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          tech.get("hours_confirmed") + " technical staff confirmed.", "Confirm a technical contact.", "operations"));
    }
  }

  // ─────────────────────────────── finance ────────────────────────────────

  private static void finance(Ctx x, List<Item> out) {
    Map<String, Object> fin = x.finance;
    JsonNode finCfg = x.r.path("finance");
    if (!x.paid) {
      out.add(x.na("finance.payment_config", "finance", "Payment processing configured", Stage.REGISTRATION_OPEN,
          "Free to enter: no payments taken."));
      out.add(x.na("finance.refund_policy", "finance", "Refund policy current", Stage.REGISTRATION_OPEN,
          "Free to enter."));
      out.add(x.na("finance.approval", "finance", "Financial approval", Stage.REGISTRATION_OPEN, "Free to enter."));
      out.add(x.na("finance.tax", "finance", "Tax configuration", Stage.REGISTRATION_OPEN, "Free to enter."));
    } else {
      JsonNode pay = x.platformOne("payment_config");
      ReadinessStatus ps;
      String pd;
      if (pay == null) {
        // No separate record to fill in: payments go through the platform's
        // Stripe account, whose keys the "Payment flow dry run" check tests.
        ps = ReadinessStatus.AUTO_VERIFIED;
        pd = "Platform Stripe account (keys checked by the payment dry run).";
      } else if (blank(pay.path("approved_by").asText(""))) {
        ps = ReadinessStatus.PENDING_REVIEW;
        pd = "Platform payment configuration awaiting approval.";
      } else {
        ps = ReadinessStatus.AUTO_VERIFIED;
        pd = "Platform payment configuration approved (" + pay.path("provider").asText("stripe") + ").";
      }
      out.add(x.auto("finance.payment_config", "finance", "Payment processing configured", true,
          Stage.REGISTRATION_OPEN, ps, pd, "Record and approve the platform payment configuration.", "finance"));

      String refund = x.policyProblem("refund");
      out.add(x.auto("finance.refund_policy", "finance", "Refund policy current", true, Stage.REGISTRATION_OPEN,
          refund == null ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          refund == null ? "Refund policy approved and current." : refund, "Approve a current refund policy.",
          "finance"));

      ReadinessStatus pre = x.expectedEntries <= 0 ? ReadinessStatus.ACTION_REQUIRED : null;
      out.add(x.manual("finance.approval", "finance", "Financial approval", true, Stage.REGISTRATION_OPEN, true, false,
          pre, pre != null ? "Estimate expected entries so the budget can be assessed."
              : "Projected net " + money((Long) fin.get("projected_net_cents")) + "; break-even at "
                  + fin.get("break_even_entries") + " paid entries.",
          "A finance approver (not the host) must approve the budget.", "finance",
          finCfg, x.c.path("entry_fee"), x.c.path("division_fee_overrides")));

      out.add(x.auto("finance.tax", "finance", "Tax configuration", false, Stage.REGISTRATION_OPEN,
          "configured".equals(fin.get("tax_status")) ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          "configured".equals(fin.get("tax_status")) ? "Tax rate from platform configuration."
              : "No platform tax configuration: no tax rate is assumed.",
          "Record the platform tax configuration.", "finance"));
    }

    long prizeTotal = (Long) fin.get("prize_total_cents");
    if (prizeTotal <= 0) {
      out.add(x.na("finance.prize_funding", "finance", "Prize funding confirmed", Stage.REGISTRATION_OPEN,
          "No prizes with a value recorded."));
    } else {
      boolean covered = Boolean.TRUE.equals(fin.get("prize_funding_covered"));
      ReadinessStatus pre = covered ? null : ReadinessStatus.ACTION_REQUIRED;
      out.add(x.manual("finance.prize_funding", "finance", "Prize funding confirmed", true, Stage.REGISTRATION_OPEN,
          true, false, pre,
          covered ? "Prize pool " + money(prizeTotal) + " fully funded by confirmed sources."
              : "Unconfirmed prize funding: " + fin.get("unconfirmed_prizes") + " ("
                  + money((Long) fin.get("confirmed_prize_funding_cents")) + " of " + money(prizeTotal) + " confirmed).",
          "Confirm prize funding in writing, then have finance verify it.", "finance",
          finCfg.path("prizes"), finCfg.path("sponsorships")));
    }

    long net = (Long) fin.get("projected_net_cents");
    if ((Long) fin.get("fee_cents") <= 0) {
      // Free to enter: no entry income is expected, so 53 Challenges (or a
      // sponsor) covers the costs. The projection is information only.
      out.add(x.auto("finance.budget", "finance", "Budget breaks even", false, Stage.REGISTRATION_OPEN,
          ReadinessStatus.AUTO_VERIFIED, "Free to enter: 53 Challenges covers the costs ("
              + money((Long) fin.get("total_cost_cents")) + ").", "", "finance"));
    } else {
      ReadinessStatus bs = x.expectedEntries <= 0 ? ReadinessStatus.ACTION_REQUIRED
          : net >= 0 ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED;
      out.add(x.auto("finance.budget", "finance", "Budget breaks even", false, Stage.REGISTRATION_OPEN, bs,
          x.expectedEntries <= 0 ? "No entry estimate." : "Projected net " + money(net) + " (secured income "
              + money((Long) fin.get("secured_income_cents")) + " against costs " + money((Long) fin.get("total_cost_cents"))
              + "); break-even " + fin.get("break_even_entries") + " paid entries.",
          "Use \"Suggest prizes and costs with AI\" for a break-even entry fee, or lower the costs.", "finance"));
    }
  }

  // ──────────────────────────────── legal ─────────────────────────────────

  private static void legal(Ctx x, List<Item> out) {
    out.add(x.statutory("legal.promoter", "legal", "Promoter appointed", Stage.REGISTRATION_OPEN,
        x.f.promoterAppointed ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        x.f.promoterAppointed ? "Promoter appointment on record." : "No promoter appointment. The host is never assumed to be the promoter.",
        "Record the promoter appointment (Compliance).", "legal"));

    ReadinessStatus tPre = switch (x.f.termsStatus) {
      case "published" -> ReadinessStatus.AUTO_VERIFIED;
      default -> null;
    };
    if (tPre != null) {
      out.add(x.auto("legal.terms", "legal", "Terms and conditions approved", true, Stage.REGISTRATION_OPEN,
          tPre, "Published terms document on record.", "", "legal"));
    } else {
      out.add(x.manual("legal.terms", "legal", "Terms and conditions approved", true, Stage.REGISTRATION_OPEN, true,
          true, null, "draft".equals(x.f.termsStatus) ? "Draft terms assembled; legal approval needed."
              : "No terms document. A legal reviewer may verify externally approved terms with a reference.",
          "Publish the terms, or record legal approval with its reference.", "legal",
          x.c.path("results_rules"), x.c.path("entry_fee"), x.c.path("age_divisions")));
    }

    ReadinessStatus gPre;
    String gd;
    if (x.f.complianceGateBlocked == null) {
      gPre = null;
      gd = "No compliance gate record: a legal reviewer must record clearance.";
    } else if (x.f.complianceGateBlocked) {
      gPre = ReadinessStatus.ACTION_REQUIRED;
      gd = "The compliance gate still blocks launch.";
    } else {
      gPre = ReadinessStatus.AUTO_VERIFIED;
      gd = "Compliance gate cleared by a reviewer.";
    }
    if (gPre == ReadinessStatus.AUTO_VERIFIED) {
      out.add(x.auto("legal.compliance_review", "legal", "Legal compliance review cleared", true,
          Stage.SUBMISSIONS_OPEN, gPre, gd, "", "legal"));
    } else {
      out.add(x.manual("legal.compliance_review", "legal", "Legal compliance review cleared", true,
          Stage.SUBMISSIONS_OPEN, true, true, gPre, gd, "Complete the legal review (Compliance gate).", "legal",
          x.c.path("entry_fee"), x.c.path("age_divisions"), x.r.path("finance").path("prizes"),
          x.c.path("public_weight")));
    }

    insurance(x, out);

    List<String> keys = new ArrayList<>(List.of("privacy", "terms_of_use", "complaints"));
    if (x.minors) keys.add("child_safety");
    List<String> problems = new ArrayList<>();
    for (String k : keys) {
      String p = x.policyProblem(k);
      if (p != null) problems.add(p);
    }
    if (x.f.hostManaged) {
      JsonNode agreement = x.platformPolicy("host_agreement");
      String v = agreement == null ? null : agreement.path("version").asText("");
      if (agreement == null) problems.add("No host agreement policy.");
      else if (!v.equals(x.f.acceptances.get("host_agreement"))) problems.add("The host has not accepted host agreement v" + v + ".");
    }
    out.add(x.auto("legal.policies", "legal", "Platform policies current and accepted", true, Stage.REGISTRATION_OPEN,
        problems.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        problems.isEmpty() ? "Required policies (" + String.join(", ", keys) + ") current." : String.join(" ", problems),
        "Approve or renew the policies; record the host's acceptance.", "legal"));

    risks(x, out);

    boolean chance = x.r.path("structure").path("chance_element").asBoolean(false);
    if (!chance) {
      out.add(x.na("legal.permit", "legal", "Trade promotion permit", Stage.REGISTRATION_OPEN,
          "Game of skill: no element of chance recorded."));
    } else {
      out.add(x.manual("legal.permit", "legal", "Trade promotion permit", true, Stage.REGISTRATION_OPEN, true, true,
          null, "An element of chance needs permits in some states (rule " + RULES_VERSION + ").",
          "Record the permit numbers (Permit tracker) and have legal verify.", "legal",
          x.r.path("structure").path("chance_element"), x.c.path("state")));
    }

    JsonNode vc = x.f.votingConfig;
    String purpose = vc == null ? "" : vc.path("voting_purpose").asText("");
    boolean decides = Set.of("determines_winner", "weighted_component").contains(purpose)
        || (vc == null && x.publicVoting && x.c.path("public_weight").asInt(30) > 0);
    if (!x.publicVoting) {
      out.add(x.na("legal.voting_opinion", "legal", "Legal position on public voting", Stage.JUDGING_VOTING,
          "No public voting."));
    } else if (!decides) {
      out.add(x.na("legal.voting_opinion", "legal", "Legal position on public voting", Stage.JUDGING_VOTING,
          "Public votes do not decide prizes (" + purpose.replace('_', ' ') + ")."));
    } else {
      boolean has = vc != null && !blank(vc.path("legal_opinion_reference").asText(""));
      out.add(x.statutory("legal.voting_opinion", "legal", "Legal position on public voting", Stage.JUDGING_VOTING,
          has ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          has ? "Legal opinion " + vc.path("legal_opinion_reference").asText() + " on record."
              : "Public votes count towards the result: a legal opinion reference is required.",
          "Record the legal opinion on the voting configuration.", "legal"));
    }

    if (!x.video && !x.audio) {
      out.add(x.na("legal.copyright", "legal", "Copyright and music rights", Stage.REGISTRATION_OPEN,
          "No video or audio entries."));
    } else {
      out.add(x.auto("legal.copyright", "legal", "Copyright and music rights", true, Stage.REGISTRATION_OPEN,
          x.f.rightsConfigured ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          x.f.rightsConfigured ? "Rights configuration (music and third-party policy) on record."
              : "Video/audio entries need a music and third-party rights policy.",
          "Configure participant rights (Compliance > Rights).", "legal"));
    }

    // child safety
    if (!x.minors) {
      out.add(x.na("child.guardian_consent", "legal", "Guardian consent workflow active", Stage.REGISTRATION_OPEN, "Adults only."));
      out.add(x.na("child.messaging", "legal", "No private adult–minor messaging", Stage.REGISTRATION_OPEN, "Adults only."));
      out.add(x.na("child.pii", "legal", "Children's personal information protected", Stage.REGISTRATION_OPEN, "Adults only."));
    } else {
      out.add(x.statutory("child.guardian_consent", "legal", "Guardian consent workflow active", Stage.REGISTRATION_OPEN,
          x.f.consentWorkflowActive ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.FAILED,
          x.f.consentWorkflowActive ? "An active guardian consent requirement is configured."
              : "Minors may enter but no active guardian consent requirement exists.",
          "Activate a guardian consent requirement.", "legal"));
      JsonNode cs = x.platformOne("child_safety_config");
      boolean dmOff = cs != null && "disabled".equals(cs.path("adult_minor_private_messaging").asText(""));
      out.add(x.statutory("child.messaging", "legal", "No private adult–minor messaging", Stage.REGISTRATION_OPEN,
          dmOff ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          dmOff ? "Platform configuration disables private messaging between adults and minors."
              : "The platform child safety configuration must record that adult–minor private messaging is disabled.",
          "Record the child safety configuration.", "legal"));
      boolean floor = cs != null && "first_name_state".equals(cs.path("minor_public_display").asText(""));
      out.add(x.statutory("child.pii", "legal", "Children's personal information protected", Stage.REGISTRATION_OPEN,
          floor ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
          floor ? "Minors are shown by first name and state only; judges never see age or identity."
              : "The platform child safety configuration must set the public display floor (first name + state).",
          "Record the child safety configuration.", "legal"));
    }
  }

  private static void insurance(Ctx x, List<Item> out) {
    JsonNode best = null;
    String problem = "No public liability policy in the insurance register.";
    ReadinessStatus pre = ReadinessStatus.ACTION_REQUIRED;
    LocalDate until = x.results != null ? x.results : x.end;
    for (JsonNode p : x.platformAll("insurance")) {
      if (!"public_liability".equals(p.path("policy_type").asText(""))) continue;
      LocalDate exp = date(p.path("expires_on").asText(""));
      if (exp == null) continue;
      if (exp.isBefore(x.f.today)) {
        if (best == null) {
          pre = ReadinessStatus.EXPIRED;
          problem = "Public liability policy " + p.path("policy_number").asText("") + " expired on " + exp + ".";
        }
        continue;
      }
      if (until != null && exp.isBefore(until)) {
        if (best == null) {
          pre = ReadinessStatus.ACTION_REQUIRED;
          problem = "Public liability policy expires " + exp + ", before the competition ends (" + until + ").";
        }
        continue;
      }
      if (x.minors && !p.path("covers_minors").asBoolean(false)) {
        if (best == null) {
          pre = ReadinessStatus.FAILED;
          problem = "The public liability policy does not cover activities involving minors.";
        }
        continue;
      }
      if (best == null || date(best.path("expires_on").asText("")).isBefore(exp)) best = p;
    }
    if (best != null) {
      if (blank(best.path("approved_by").asText(""))) {
        pre = ReadinessStatus.PENDING_REVIEW;
        problem = "Policy " + best.path("policy_number").asText("") + " is in the register but its adequacy has not been approved.";
      } else {
        pre = null;
        problem = "Policy " + best.path("policy_number").asText("") + " (" + best.path("insurer").asText("")
            + ") valid until " + best.path("expires_on").asText("") + "; applicability to this challenge needs sign-off.";
      }
    }
    JsonNode ref = best == null ? JsonNodeFactory.instance.nullNode() : best;
    out.add(x.manual("legal.insurance", "legal", "Public liability insurance current and applicable", true,
        Stage.REGISTRATION_OPEN, true, true, pre, problem,
        "Renew or record the insurance, then have it approved for this challenge.", "legal",
        ref.path("id"), ref.path("expires_on"), ref.path("cover_amount_cents"), x.c.path("age_divisions"),
        x.r.path("structure").path("venue_type")));
  }

  private static void risks(Ctx x, List<Item> out) {
    JsonNode risks = x.r.path("legal").path("risks");
    int count = risks.isArray() ? risks.size() : 0;
    out.add(x.auto("legal.risk_register", "legal", "Risk register completed", false, Stage.REGISTRATION_OPEN,
        count > 0 ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        count > 0 ? count + " risks assessed." : "No risks recorded.",
        "Record the challenge's risks (likelihood × impact).", "host"));
    List<String> untreated = new ArrayList<>();
    List<String> treated = new ArrayList<>();
    for (JsonNode r : risks) {
      int score = r.path("likelihood").asInt(0) * r.path("impact").asInt(0);
      if (score < CRITICAL_RISK_SCORE) continue;
      int residual = r.path("residual_likelihood").asInt(0) * r.path("residual_impact").asInt(0);
      String name = r.path("title").asText("Risk");
      if (blank(r.path("mitigation").asText("")) || residual == 0 || residual >= CRITICAL_RISK_SCORE) {
        untreated.add(name + " (" + score + ")");
      } else {
        treated.add(name);
      }
    }
    if (!untreated.isEmpty()) {
      out.add(x.statutory("legal.critical_risks", "legal", "No untreated critical risks", Stage.COMING_SOON,
          ReadinessStatus.FAILED, "Critical risks without an effective mitigation: " + String.join(", ", untreated) + ".",
          "Mitigate each critical risk below a score of " + CRITICAL_RISK_SCORE + ".", "legal"));
    } else if (treated.isEmpty()) {
      out.add(x.auto("legal.critical_risks", "legal", "No untreated critical risks", true, Stage.COMING_SOON,
          ReadinessStatus.AUTO_VERIFIED, "No critical risks recorded.", "", "legal"));
    } else {
      out.add(x.manual("legal.critical_risks", "legal", "No untreated critical risks", true, Stage.COMING_SOON, true,
          true, null, "Mitigations recorded for: " + String.join(", ", treated) + "; an approver must accept them.",
          "Approve the risk treatments.", "legal", risks));
    }
  }

  // ────────────────────────────── technical ───────────────────────────────

  private static void technical(Ctx x, List<Item> out) {
    out.add(x.evidence("tech.platform_health", "Platform health checks pass", true, Stage.SUBMISSIONS_OPEN,
        List.of("database", "storage")));
    out.add(x.evidence("tech.entry_flow", "Entry submission dry run", true, Stage.SUBMISSIONS_OPEN,
        List.of("entry_flow")));
    if (x.paid) {
      out.add(x.evidence("tech.payments", "Payment flow dry run (no charge)", true, Stage.REGISTRATION_OPEN,
          List.of("payments")));
    } else {
      out.add(x.na("tech.payments", "technical", "Payment flow dry run (no charge)", Stage.REGISTRATION_OPEN,
          "Free to enter."));
    }
    out.add(x.evidence("tech.email", "Notification delivery configured", false, Stage.SUBMISSIONS_OPEN,
        List.of("email")));
    if (x.video) {
      out.add(x.evidence("tech.video", "Video upload, storage and playback", true, Stage.SUBMISSIONS_OPEN,
          List.of("video_storage")));
    } else {
      out.add(x.na("tech.video", "technical", "Video upload, storage and playback", Stage.SUBMISSIONS_OPEN,
          "No video entries."));
    }
    if (!x.publicVoting) {
      out.add(x.na("tech.voting_integrity", "technical", "Public voting integrity controls", Stage.JUDGING_VOTING,
          "No public voting."));
    } else {
      JsonNode vc = x.f.votingConfig;
      List<String> problems = new ArrayList<>();
      // No per-challenge configuration: the platform's built-in rules apply to
      // every vote (CastVoteController, VoteIntegrityService): signed-in
      // voters only, one vote per person per entry, judges cannot vote, and
      // duplicate-account and vote-spike checks before results.
      if (vc != null) {
        if ("none".equals(vc.path("identity_verification").asText("none"))) problems.add("Voters are not verified.");
        String anti = vc.path("anti_bot_controls").asText("");
        if (blank(anti) || "[]".equals(anti.trim())) problems.add("No anti-bot controls.");
        if (vc.path("votes_per_person_per_account").asDouble(0) <= 0
            && vc.path("votes_per_person_per_period").asDouble(0) <= 0) problems.add("No per-person vote limit.");
      }
      JsonNode ev = x.f.evidence.get("voting_window");
      String evProblem = x.evidenceProblem(ev);
      if (evProblem != null) problems.add("Voting window check: " + evProblem);
      ReadinessStatus st = problems.isEmpty() ? ReadinessStatus.AUTO_VERIFIED
          : evProblem != null && evProblem.startsWith("expired") && problems.size() == 1
              ? ReadinessStatus.EXPIRED : ReadinessStatus.ACTION_REQUIRED;
      out.add(x.auto("tech.voting_integrity", "technical", "Public voting integrity controls", true,
          Stage.JUDGING_VOTING, st, problems.isEmpty() ? (vc == null
              ? "Built-in: signed-in voters only, one vote per person per entry, judges cannot vote, and duplicate-account and vote-spike checks before results."
              : "Verified voters, anti-bot controls and vote limits configured.")
              : String.join(" ", problems), "Complete the voting configuration and re-run the checks.", "technical"));
    }
  }

  // ────────────────────────────── marketing ───────────────────────────────

  private static void marketing(Ctx x, List<Item> out) {
    JsonNode items = x.r.path("marketing").path("items");
    int n = items.isArray() ? items.size() : 0;
    List<String> past = new ArrayList<>();
    List<String> unapproved = new ArrayList<>();
    List<String> falseClaims = new ArrayList<>();
    // Prize funding is a consent tick: once ticked, prizes may be advertised.
    JsonNode pf = x.f.approvals.get("finance.prize_funding");
    boolean prizeFunded = pf != null && "verified".equals(pf.path("status").asText(""));
    Set<String> confirmedSponsors = new LinkedHashSet<>();
    for (JsonNode s : x.r.path("finance").path("sponsorships")) {
      if ("confirmed".equals(s.path("status").asText())) confirmedSponsors.add(lower(s.path("name").asText()));
    }
    Set<String> acceptedJudges = new LinkedHashSet<>();
    for (JudgeMatcher.Candidate j : x.f.panel) {
      if ("accepted".equals(j.panelStatusHere())) acceptedJudges.add(lower(j.email()));
    }
    for (JsonNode it : items) {
      String title = it.path("title").asText("item");
      String status = it.path("status").asText("draft");
      LocalDate when = date(it.path("scheduled_for").asText(""));
      if (!"published".equals(status) && when != null && when.isBefore(x.f.today)) past.add(title);
      if (it.path("ai_generated").asBoolean(false) && !Set.of("approved", "published").contains(status)) {
        unapproved.add(title);
      }
      if (!Set.of("approved", "published", "scheduled").contains(status)) continue;
      for (JsonNode claim : it.path("claims")) {
        String cl = claim.asText("");
        if (cl.equals("prize") && !prizeFunded) falseClaims.add(title + ": prize not confirmed");
        if (cl.startsWith("sponsor:") && !confirmedSponsors.contains(lower(cl.substring(8)))) {
          falseClaims.add(title + ": sponsor " + cl.substring(8) + " not confirmed");
        }
        if (cl.startsWith("judge:") && !acceptedJudges.contains(lower(cl.substring(6)))) {
          falseClaims.add(title + ": judge " + cl.substring(6) + " has not accepted");
        }
      }
    }
    // The Coming Soon page never shows a prize whose funding is not ticked
    // (ReadinessService.publicPreview), so it cannot make a false claim.
    out.add(x.auto("marketing.plan", "marketing", "Marketing plan scheduled", false, Stage.COMING_SOON,
        n == 0 ? ReadinessStatus.ACTION_REQUIRED : past.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        n == 0 ? "No campaign planned." : past.isEmpty() ? n + " campaign steps scheduled."
            : "Overdue, not published: " + String.join(", ", past) + ".",
        "Generate the plan from the opening date.", "marketing"));
    out.add(x.auto("marketing.approvals", "marketing", "AI-drafted content approved by a person", false,
        Stage.COMING_SOON, unapproved.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.PENDING_REVIEW,
        unapproved.isEmpty() ? "No unapproved AI drafts." : "Awaiting approval: " + String.join(", ", unapproved) + ".",
        "Review and approve the drafts.", "marketing"));
    out.add(x.auto("marketing.claims", "marketing", "Only confirmed claims advertised", true, Stage.COMING_SOON,
        falseClaims.isEmpty() ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.FAILED,
        falseClaims.isEmpty() ? "Every advertised prize, sponsor and judge is confirmed."
            : String.join("; ", falseClaims) + ".", "Remove unconfirmed claims.", "marketing"));
    // The Coming Soon page is built from the challenge itself, with prizes and
    // judges shown by default: nothing to approve.
    boolean titled = !blank(x.c.path("title").asText("")) || !blank(x.c.path("theme").asText(""));
    out.add(x.auto("marketing.preview", "marketing", "Public pre-competition preview", false, Stage.COMING_SOON,
        titled ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        titled ? "Built from the title, theme and description; shows confirmed prizes and accepted judges."
            : "The challenge needs a title.", "Give the challenge a title.", "marketing"));
  }

  // ─────────────────────────────── results ────────────────────────────────

  private static void results(Ctx x, List<Item> out) {
    if (x.stageNow.ordinal() < Stage.JUDGING_VOTING.ordinal()) {
      out.add(x.na("results.ties", "structure", "No unresolved ties", Stage.RESULTS, "Judging has not started."));
      out.add(x.na("results.approved", "structure", "Results approved by an admin", Stage.RESULTS,
          "Judging has not started."));
      return;
    }
    String rs = x.f.resultStatus;
    boolean tie = "tie_break_pending".equals(rs);
    out.add(x.auto("results.ties", "structure", "No unresolved ties", true, Stage.RESULTS,
        tie ? ReadinessStatus.FAILED : blank(rs) ? ReadinessStatus.PENDING_REVIEW : ReadinessStatus.AUTO_VERIFIED,
        tie ? "Tie-break pending: settle it by the published method before results are approved."
            : blank(rs) ? "Results not yet calculated." : "No pending ties.",
        "Settle the tie by the published method.", "admin"));
    boolean approved = Set.of("finalized", "published").contains(rs);
    out.add(x.auto("results.approved", "structure", "Results approved by an admin", true, Stage.RESULTS,
        approved ? ReadinessStatus.AUTO_VERIFIED : ReadinessStatus.ACTION_REQUIRED,
        approved ? "Results approved (" + rs + ")." : "Results are " + (blank(rs) ? "not calculated" : rs) + ".",
        "Approve the results (they are sent for approval automatically once judging is complete).", "admin"));
  }

  // ═══════════════════════════════ report ═════════════════════════════════

  private static Map<String, Object> report(Ctx x, List<Item> items) {
    Map<String, Integer> weights = new LinkedHashMap<>(DEFAULT_WEIGHTS);
    x.f.weights.forEach((k, v) -> {
      if (weights.containsKey(k) && v != null && v >= 0) weights.put(k, v);
    });
    Map<String, double[]> cat = new LinkedHashMap<>();
    for (String k : weights.keySet()) cat.put(k, new double[4]); // credit, weight, verified, applicable
    int verified = 0;
    int pending = 0;
    int applicable = 0;
    for (Item i : items) {
      if (i.status() == ReadinessStatus.NOT_APPLICABLE) continue;
      double w = i.critical() ? 2 : 1;
      double[] t = cat.get(i.category());
      t[0] += i.status().credit() * w;
      t[1] += w;
      t[3] += 1;
      if (i.status().verified()) {
        t[2] += 1;
        verified++;
      }
      if (i.status() == ReadinessStatus.PENDING_REVIEW) pending++;
      applicable++;
    }
    double num = 0;
    double den = 0;
    List<Map<String, Object>> categories = new ArrayList<>();
    for (var e : cat.entrySet()) {
      double[] t = e.getValue();
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("key", e.getKey());
      m.put("label", CATEGORY_LABELS.get(e.getKey()));
      m.put("weight", weights.get(e.getKey()));
      m.put("applicable", (int) t[3]);
      m.put("verified", (int) t[2]);
      Integer pct = t[1] == 0 ? null : (int) Math.round(100 * t[0] / t[1]);
      m.put("percent", pct);
      categories.add(m);
      if (t[1] > 0) {
        num += weights.get(e.getKey()) * (t[0] / t[1]);
        den += weights.get(e.getKey());
      }
    }
    int overall = den == 0 ? 0 : (int) Math.floor(100 * num / den);

    Stage permitted = Stage.RESULTS;
    for (Item i : items) {
      if (i.critical() && !i.status().satisfied()) {
        Stage before = Stage.values()[Math.max(0, i.stage().ordinal() - 1)];
        if (before.ordinal() < permitted.ordinal()) permitted = before;
      }
    }
    // Readiness never claims more than 100% ready while a critical blocker stands.
    boolean anyCritical = items.stream().anyMatch(i -> i.critical() && !i.status().satisfied());
    if (anyCritical && overall >= 100) overall = 99;

    Stage target = x.stageNow == Stage.RESULTS ? Stage.RESULTS : Stage.values()[x.stageNow.ordinal() + 1];
    List<Map<String, Object>> blockers = new ArrayList<>();
    List<Map<String, Object>> warnings = new ArrayList<>();
    List<Item> open = new ArrayList<>();
    for (Item i : items) {
      if (i.status().satisfied()) continue;
      open.add(i);
      if (i.critical()) blockers.add(i.toMap());
      else warnings.add(i.toMap());
    }
    open.sort(Comparator.comparing((Item i) -> i.stage().ordinal())
        .thenComparing(i -> !i.critical())
        .thenComparing(i -> i.due() == null ? LocalDate.MAX : i.due()));
    List<Map<String, Object>> next = new ArrayList<>();
    for (Item i : open.subList(0, Math.min(5, open.size()))) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("code", i.code());
      m.put("title", i.title());
      m.put("action", i.action());
      m.put("critical", i.critical());
      m.put("due", i.due() == null ? null : i.due().toString());
      next.add(m);
    }
    List<Map<String, Object>> deadlines = new ArrayList<>();
    for (Stage s : Stage.values()) {
      LocalDate d = x.stageDates.get(s);
      if (d == null || s == Stage.DRAFT) continue;
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("stage", s.code());
      m.put("label", s.label());
      m.put("date", d.toString());
      m.put("days_remaining", ChronoUnit.DAYS.between(x.f.today, d));
      deadlines.add(m);
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("challenge_id", x.c.path("id").asText(""));
    out.put("challenge_title", x.c.path("title").asText(""));
    out.put("rules_version", RULES_VERSION);
    out.put("evaluated_on", x.f.today.toString());
    out.put("overall_percent", overall);
    out.put("verified", verified);
    out.put("pending_review", pending);
    out.put("applicable", applicable);
    out.put("blocker_count", blockers.size());
    out.put("warning_count", warnings.size());
    out.put("current_stage", x.stageNow.code());
    out.put("current_stage_label", x.stageNow.label());
    out.put("permitted_stage", permitted.code());
    out.put("permitted_stage_label", permitted.label());
    out.put("next_stage", target.code());
    out.put("can_advance", permitted.ordinal() >= target.ordinal());
    out.put("grandfathered", x.f.grandfathered);
    out.put("attributes", x.attributes());
    out.put("categories", categories);
    out.put("weights", weights);
    out.put("blockers", blockers);
    out.put("warnings", warnings);
    out.put("next_actions", next);
    out.put("deadlines", deadlines);
    out.put("requirements", items.stream().map(Item::toMap).toList());
    Map<String, Object> calc = new LinkedHashMap<>();
    calc.put("judge_workload", x.workload);
    calc.put("staffing", x.staffing);
    calc.put("finance", x.finance);
    calc.put("marketing_plan", Calculators.marketingPlan(x.stageDates.get(Stage.REGISTRATION_OPEN), x.f.today));
    calc.put("forecast", Calculators.forecast(x.expectedEntries, x.r.path("forecast").path("visit_to_registration_pct").asInt(8),
        x.r.path("forecast").path("registration_to_submission_pct").asInt(60), x.stageDates.get(Stage.REGISTRATION_OPEN),
        x.end, x.c.path("submission_count").asLong(0)));
    out.put("calculators", calc);
    return out;
  }

  /** The stage a requirement must be satisfied by, for {@link StageGateGuard}. */
  public static List<Map<String, Object>> blockersFor(Map<String, Object> report, Stage stage) {
    List<Map<String, Object>> out = new ArrayList<>();
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> reqs = (List<Map<String, Object>>) report.get("requirements");
    for (Map<String, Object> r : reqs) {
      if (!Boolean.TRUE.equals(r.get("critical"))) continue;
      ReadinessStatus st = ReadinessStatus.valueOf(String.valueOf(r.get("status")).toUpperCase(Locale.ROOT));
      if (st.satisfied()) continue;
      if (Stage.parse(String.valueOf(r.get("stage"))).ordinal() <= stage.ordinal()) out.add(r);
    }
    return out;
  }

  // ═══════════════════════════════ context ════════════════════════════════

  /** Derived facts shared by every rule. */
  static final class Ctx {
    final ReadinessFacts f;
    final JsonNode c;
    final JsonNode r;
    final List<String> divisions = new ArrayList<>();
    final boolean minors;
    final boolean paid;
    final boolean virtual;
    final boolean video;
    final boolean audio;
    final boolean publicVoting;
    final boolean trainingRequired;
    final LocalDate start;
    final LocalDate end;
    final LocalDate results;
    final LocalDate judgingEnd;
    final Stage stageNow;
    final Map<Stage, LocalDate> stageDates = new EnumMap<>(Stage.class);
    final long expectedEntries;
    final int assessments;
    final int minutes;
    final int contingency;
    final int hoursPerJudge;
    final Map<String, Object> workload;
    final Map<String, Object> staffing;
    final Map<String, Object> finance;
    final List<JsonNode> assignments = new ArrayList<>();
    final Set<String> panelEmails = new LinkedHashSet<>();
    final JudgeMatcher.Profile profile;

    Ctx(ReadinessFacts f) {
      this.f = f;
      this.c = f.challenge;
      JsonNode rr = c.path("readiness");
      this.r = rr.isObject() ? rr : JsonNodeFactory.instance.objectNode();
      for (JsonNode d : c.path("age_divisions")) divisions.add(d.asText());
      this.minors = r.path("eligibility").path("minors_allowed").asBoolean(false)
          || divisions.stream().anyMatch(d -> Set.of("children", "teens").contains(d));
      boolean anyFee = c.path("entry_fee").asDouble(0) > 0;
      for (JsonNode o : c.path("division_fee_overrides")) if (o.path("amount").asDouble(0) > 0) anyFee = true;
      this.paid = anyFee;
      String venue = r.path("structure").path("venue_type").asText("virtual");
      this.virtual = venue.isBlank() || "virtual".equals(venue);
      List<String> types = new ArrayList<>();
      for (JsonNode t : c.path("accepted_entry_types")) types.add(t.asText());
      this.video = types.contains("video");
      this.audio = types.contains("audio");
      boolean publicAward = false;
      for (JsonNode a : c.path("results_rules").path("awards")) {
        if ("public".equals(a.path("basis").asText())) publicAward = true;
      }
      this.publicVoting = c.path("public_weight").asDouble(30) > 0 || publicAward;
      JsonNode cfg = platformOne("judge_policy");
      this.trainingRequired = cfg != null && cfg.path("training_required").asBoolean(false);
      this.start = date(c.path("start_date").asText(""));
      this.end = date(c.path("end_date").asText(""));
      LocalDate ve = date(c.path("voting_end_date").asText(""));
      this.results = ve != null ? ve : end == null ? null : end.plusDays(14);
      this.judgingEnd = results;
      this.stageNow = Stage.forStatus(c.path("status").asText("draft"), c.path("readiness_stage").asText(""));
      JsonNode dates = r.path("dates");
      LocalDate reg = date(dates.path("registration_opens_on").asText(""));
      if (reg == null) reg = start;
      if (start != null) {
        LocalDate cs = date(dates.path("coming_soon_on").asText(""));
        LocalDate eoi = date(dates.path("eoi_opens_on").asText(""));
        stageDates.put(Stage.COMING_SOON, cs != null ? cs : (reg != null ? reg : start).minusDays(45));
        stageDates.put(Stage.EOI, eoi != null ? eoi : (reg != null ? reg : start).minusDays(30));
      }
      if (reg != null) stageDates.put(Stage.REGISTRATION_OPEN, reg);
      if (start != null) stageDates.put(Stage.SUBMISSIONS_OPEN, start);
      if (end != null) stageDates.put(Stage.JUDGING_VOTING, end);
      if (results != null) stageDates.put(Stage.RESULTS, results);

      JsonNode jcfg = r.path("judging");
      this.expectedEntries = Math.max(0, r.path("structure").path("expected_entries").asLong(0));
      this.assessments = jcfg.path("assessments_per_entry").asInt(Math.max(1, c.path("judges_required").asInt(3)));
      this.minutes = jcfg.path("minutes_per_assessment").asInt(5);
      this.contingency = jcfg.path("contingency_pct").asInt(20);
      this.hoursPerJudge = jcfg.path("hours_per_judge").asInt(30);
      this.workload = Calculators.judgeWorkload(expectedEntries, assessments, minutes, contingency, hoursPerJudge);

      JsonNode scfg = r.path("staffing");
      for (JsonNode a : scfg.path("assignments")) assignments.add(a);
      List<Map<String, Object>> amaps = new ArrayList<>();
      for (JsonNode a : assignments) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", a.path("role").asText(""));
        m.put("hours", a.path("hours").asDouble(0));
        m.put("confirmed", a.path("confirmed").asBoolean(false));
        amaps.add(m);
      }
      long registrations = Calculators.ceilDiv(expectedEntries * 100,
          Math.max(1, r.path("forecast").path("registration_to_submission_pct").asInt(60)));
      this.staffing = Calculators.staffing(expectedEntries, registrations,
          scfg.path("moderation_minutes_per_entry").asInt(video ? 4 : 2),
          scfg.path("tickets_per_100").asInt(5), scfg.path("minutes_per_ticket").asInt(10),
          scfg.path("contingency_pct").asInt(20), minors, video, amaps);

      JsonNode fcfg = r.path("finance");
      JsonNode pay = platformOne("payment_config");
      JsonNode tax = platformOne("tax_config");
      Integer taxBps = tax == null || !tax.has("rate_bps") ? null : tax.path("rate_bps").asInt();
      if (tax != null && !tax.path("registered").asBoolean(true)) taxBps = 0;
      long feeCents = Math.round(c.path("entry_fee").asDouble(0) * 100);
      long paidEntries = fcfg.has("paid_entries") ? fcfg.path("paid_entries").asLong(0) : (paid ? expectedEntries : 0);
      this.finance = Calculators.finance(feeCents, paidEntries,
          pay == null ? 0 : pay.path("fee_bps").asLong(0), pay == null ? 0 : pay.path("fee_fixed_cents").asLong(0),
          list(fcfg.path("expenses")), list(fcfg.path("prizes")), list(fcfg.path("sponsorships")), taxBps,
          tax == null || tax.path("prices_include_tax").asBoolean(true));

      for (JudgeMatcher.Candidate j : f.panel) panelEmails.add(lower(j.email()));
      Set<String> conflicted = new LinkedHashSet<>(f.ownerEmails);
      for (JsonNode d : r.path("judging").path("declared_conflicts")) conflicted.add(lower(d.path("email").asText("")));
      Set<String> terms = new LinkedHashSet<>();
      if (!blank(c.path("title").asText(""))) terms.add(c.path("title").asText());
      String host = r.path("host_organisation_name").asText("");
      if (!blank(host)) terms.add(host);
      List<String> typesList = types;
      this.profile = new JudgeMatcher.Profile(c.path("id").asText(""), c.path("title").asText(""),
          c.path("category").asText(""), "", typesList, c.path("state").asText(""), c.path("stage").asText("state"),
          minors, end, judgingEnd, conflicted, terms, trainingRequired,
          platformOne("judge_policy") == null ? 0 : platformOne("judge_policy").path("max_concurrent_panels").asInt(0));
    }

    Map<String, Object> attributes() {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("minors", minors);
      m.put("paid", paid);
      m.put("virtual", virtual);
      m.put("video", video);
      m.put("public_voting", publicVoting);
      m.put("cash_prizes", (Long) finance.get("cash_prize_cents") > 0);
      JsonNode rounds = r.path("structure").path("rounds");
      m.put("multi_round", rounds.isArray() && rounds.size() > 1);
      m.put("expected_entries", expectedEntries);
      return m;
    }

    // ── item builders ──

    /**
     * Requirements that are recommended rather than required: they are still
     * shown and still count towards the percentage, but never block a stage.
     * Kept to good-practice paperwork; anything statutory (child safety, WWCC,
     * guardian consent, promoter, permits, the public-voting opinion) and the
     * core competition rules, judging panel, moderation cover, payments, terms,
     * advertised claims and results checks stay blocking. Builders below ignore this set for statutory items.
     */
    static final java.util.Set<String> RECOMMENDED = java.util.Set.of(
        "details.venue",
        "structure.conflict_policy", "structure.rounds", "structure.results_approver",
        "judging.agreements",
        "finance.refund_policy", "finance.approval",
        "legal.compliance_review", "legal.policies", "legal.copyright", "legal.insurance", "legal.critical_risks",
        "marketing.preview");

    private static boolean blocking(String code, boolean critical, boolean statutory) {
      return critical && (statutory || !RECOMMENDED.contains(code));
    }

    /**
     * Not checked per challenge. Judges accept the conduct, child-safety and
     * privacy policies when they apply to judge (the judge application
     * form), and staffing is not planned per challenge, so none of these is
     * shown as a requirement: no WWCC numbers, hours or agreements to enter.
     */
    static final Map<String, String> NOT_CHECKED = Map.ofEntries(
        Map.entry("judging.screening", "Judges accept the child-safety and conduct policies when they apply to judge."),
        Map.entry("judging.agreements", "Judges accept the judging terms when they apply to judge."),
        Map.entry("staffing.moderation", "Staffing is not planned per challenge."),
        Map.entry("staffing.support", "Staffing is not planned per challenge."),
        Map.entry("staffing.child_safety_officer", "Covered by the platform's child-safety policy."),
        Map.entry("staffing.wwcc", "Covered by the platform's child-safety policy."),
        Map.entry("staffing.overallocation", "Staffing is not planned per challenge."),
        Map.entry("staffing.technical", "Staffing is not planned per challenge."),
        Map.entry("marketing.plan", "No campaign plan is kept per challenge."),
        Map.entry("marketing.approvals", "No campaign drafts are kept per challenge."),
        Map.entry("legal.risk_register", "No risk register is kept per challenge; safety notes for entrants are optional."),
        Map.entry("legal.critical_risks", "No risk register is kept per challenge."));

    /**
     * Policy items a suitable person confirms with a single consent tick:
     * the tick is enough (no licence, permit, policy or reference number,
     * and no register entry needed). When the data already shows the item
     * is met, it passes on its own.
     */
    static final Set<String> CONSENT = Set.of(
        "legal.promoter", "legal.voting_opinion", "legal.permit", "legal.insurance",
        "legal.terms", "legal.compliance_review", "legal.policies", "legal.copyright",
        "child.guardian_consent", "child.messaging", "child.pii",
        "finance.prize_funding", "finance.approval", "finance.refund_policy");

    static final String CONSENT_HASH = "consent";

    /** A consent item not met by the data: ticked (verified) or still to tick. */
    private Item consent(String code, String cat, String title, Stage stage, boolean restricted, boolean blocks,
        String owner) {
      JsonNode a = f.approvals.get(code);
      boolean ticked = a != null && "verified".equals(a.path("status").asText(""));
      ReadinessStatus st = ticked ? ReadinessStatus.MANUALLY_VERIFIED : ReadinessStatus.PENDING_REVIEW;
      String d = ticked ? "Confirmed by " + a.path("by").asText("") + " on "
          + a.path("at").asText("").replaceAll("T.*", "") + "." : "Tick to confirm this is in place.";
      return new Item(code, cat, title, st, blocks, stage, "manual", restricted, false, d,
          "", owner, CONSENT_HASH, due(stage, blocks));
    }

    Item auto(String code, String cat, String title, boolean critical, Stage stage, ReadinessStatus st,
        String detail, String action, String owner) {
      if (NOT_CHECKED.containsKey(code)) return na(code, cat, title, stage, NOT_CHECKED.get(code));
      if (CONSENT.contains(code) && !st.satisfied()) return consent(code, cat, title, stage, false, blocking(code, critical, false), owner);
      boolean blocks = blocking(code, critical, false);
      return new Item(code, cat, title, st, blocks, stage, "auto", false, false, detail,
          st.satisfied() ? "" : action, owner, null, due(stage, blocks));
    }

    Item statutory(String code, String cat, String title, Stage stage, ReadinessStatus st, String detail,
        String action, String owner) {
      if (NOT_CHECKED.containsKey(code)) return na(code, cat, title, stage, NOT_CHECKED.get(code));
      if (CONSENT.contains(code) && !st.satisfied()) return consent(code, cat, title, stage, false, blocking(code, true, true), owner);
      return new Item(code, cat, title, st, true, stage, "auto", true, true, detail,
          st.satisfied() ? "" : action, owner, null, due(stage, true));
    }

    Item na(String code, String cat, String title, Stage stage, String why) {
      return new Item(code, cat, title, ReadinessStatus.NOT_APPLICABLE, false, stage, "auto", false, false, why,
          "", "", null, null);
    }

    /**
     * A requirement a person signs off. {@code pre} non-null means the data
     * does not yet allow sign-off and is the status reported. Otherwise the
     * recorded verification decides, provided it was made against the same
     * configuration ({@code parts}) as now.
     */
    Item manual(String code, String cat, String title, boolean critical, Stage stage, boolean restricted,
        boolean statutory, ReadinessStatus pre, String detail, String action, String owner, JsonNode... parts) {
      if (NOT_CHECKED.containsKey(code)) return na(code, cat, title, stage, NOT_CHECKED.get(code));
      if (CONSENT.contains(code)) {
        if (pre != null && pre.satisfied()) {
          return new Item(code, cat, title, pre, false, stage, "auto", restricted, false, detail, "", owner,
              CONSENT_HASH, null);
        }
        return consent(code, cat, title, stage, restricted, blocking(code, critical, statutory), owner);
      }
      String h = hash(parts);
      ReadinessStatus st;
      String d = detail;
      if (pre != null && !pre.satisfied()) {
        st = pre;
      } else {
        st = approvalStatus(code, h);
        JsonNode a = f.approvals.get(code);
        if (st == ReadinessStatus.MANUALLY_VERIFIED) {
          d = detail + " Verified by " + a.path("by").asText("") + " on " + a.path("at").asText("").replaceAll("T.*", "")
              + (blank(a.path("evidence_ref").asText("")) ? "" : " (ref " + a.path("evidence_ref").asText() + ")") + ".";
        } else if (st == ReadinessStatus.EXPIRED) {
          d = detail + " The configuration changed after it was verified on "
              + a.path("at").asText("").replaceAll("T.*", "") + "; it needs a fresh review.";
        } else if (st == ReadinessStatus.FAILED) {
          d = detail + " Rejected: " + a.path("note").asText("") + ".";
        }
      }
      boolean blocks = blocking(code, critical, statutory);
      return new Item(code, cat, title, st, blocks, stage, pre == null ? "manual" : "auto+manual",
          restricted, statutory, d, st.satisfied() ? "" : action, owner, h, due(stage, blocks));
    }

    ReadinessStatus approvalStatus(String code, String h) {
      JsonNode a = f.approvals.get(code);
      if (a == null || a.isNull()) return ReadinessStatus.PENDING_REVIEW;
      if ("rejected".equals(a.path("status").asText())) return ReadinessStatus.FAILED;
      if (!"verified".equals(a.path("status").asText())) return ReadinessStatus.PENDING_REVIEW;
      if (!h.equals(a.path("config_hash").asText(""))) return ReadinessStatus.EXPIRED;
      return ReadinessStatus.MANUALLY_VERIFIED;
    }

    Item evidence(String code, String title, boolean critical, Stage stage, List<String> checks) {
      List<String> problems = new ArrayList<>();
      boolean expired = false;
      boolean failed = false;
      for (String k : checks) {
        String p = evidenceProblem(f.evidence.get(k));
        if (p == null) continue;
        problems.add(k.replace('_', ' ') + ": " + p);
        if (p.startsWith("expired")) expired = true;
        if (p.startsWith("failed")) failed = true;
      }
      ReadinessStatus st = problems.isEmpty() ? ReadinessStatus.AUTO_VERIFIED
          : failed ? ReadinessStatus.FAILED : expired ? ReadinessStatus.EXPIRED : ReadinessStatus.ACTION_REQUIRED;
      return new Item(code, "technical", title, st, critical, stage, "auto", false, false,
          problems.isEmpty() ? "Passed on the last readiness check run." : String.join("; ", problems) + ".",
          st.satisfied() ? "" : "Run Readiness Checks.", "technical", techHash(), due(stage, critical));
    }

    /** null when the evidence is a current pass. */
    String evidenceProblem(JsonNode ev) {
      if (ev == null || ev.isNull()) return "not run yet";
      if (!ev.path("passed").asBoolean(false)) return "failed — " + ev.path("detail").asText("");
      if (!techHash().equals(ev.path("config_hash").asText(""))) return "expired — configuration changed since the check";
      LocalDate at = date(ev.path("checked_at").asText(""));
      if (at == null || ChronoUnit.DAYS.between(at, f.today) > EVIDENCE_MAX_AGE_DAYS) {
        return "expired — older than " + EVIDENCE_MAX_AGE_DAYS + " days";
      }
      return null;
    }

    /** What the technical checks depend on. */
    String techHash() {
      return ReadinessEngine.techHash(c);
    }

    LocalDate due(Stage stage, boolean critical) {
      LocalDate d = stageDates.get(stage);
      if (d == null) return null;
      return critical ? d.minusDays(7) : d;
    }

    // ── platform lookups ──

    List<JsonNode> platformAll(String type) {
      List<JsonNode> out = new ArrayList<>();
      for (JsonNode p : f.platform) {
        if (type.equals(p.path("type").asText("")) && !"retired".equals(p.path("status").asText(""))) out.add(p);
      }
      return out;
    }

    JsonNode platformOne(String type) {
      List<JsonNode> all = platformAll(type);
      return all.isEmpty() ? null : all.get(0);
    }

    JsonNode platformPolicy(String key) {
      for (JsonNode p : platformAll("policy")) if (key.equals(p.path("policy_key").asText(""))) return p;
      return null;
    }

    /** null when the policy is approved and not past its review date. */
    String policyProblem(String key) {
      JsonNode p = platformPolicy(key);
      String label = key.replace('_', ' ');
      if (p == null) return "No " + label + " policy.";
      if (blank(p.path("approved_by").asText(""))) return "The " + label + " policy is not approved.";
      LocalDate review = date(p.path("review_by").asText(""));
      if (review != null && review.isBefore(f.today)) return "The " + label + " policy was due for review on " + review + ".";
      return null;
    }

    JsonNode staffRecord(String email) {
      for (JsonNode s : platformAll("staff")) if (email.equals(lower(s.path("email").asText("")))) return s;
      return null;
    }

    /** A staff assignment's WWCC, from the staff directory or the assignment itself. */
    boolean wwccOk(JsonNode a) {
      JsonNode s = staffRecord(lower(a.path("email").asText("")));
      JsonNode src = s != null ? s : a;
      return JudgeMatcher.wwccValid(src.path("wwcc_status").asText(""), date(src.path("wwcc_expiry").asText("")),
          judgingEnd);
    }

    String hash(JsonNode... parts) {
      return ReadinessEngine.hash(parts);
    }
  }

  // ═══════════════════════════════ helpers ════════════════════════════════

  /**
   * Fingerprint of the configuration the technical checks exercise. Evidence
   * recorded against another fingerprint is expired: the checks must be re-run.
   */
  public static String techHash(JsonNode c) {
    // Compared by value, not by text: the live form sends 10 where the saved
    // challenge has 10.00, and dates with milliseconds, which must not
    // expire the checks.
    com.fasterxml.jackson.databind.node.JsonNodeFactory n = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance;
    JsonNode fee = n.numberNode(Math.round(c.path("entry_fee").asDouble(0) * 100));
    JsonNode ov = c.path("division_fee_overrides");
    if (ov.isNull() || ov.isMissingNode() || (ov.isContainerNode() && ov.isEmpty())
        || (ov.isTextual() && Set.of("", "{}", "[]", "null").contains(ov.asText().trim()))) {
      ov = n.nullNode();
    }
    List<String> types = new ArrayList<>();
    JsonNode t = c.path("accepted_entry_types");
    if (t.isArray()) t.forEach(v -> types.add(v.asText("").trim().toLowerCase(Locale.ROOT)));
    else if (t.isTextual()) for (String s : t.asText().split(",")) types.add(s.replaceAll("[\\[\\]\"]", "").trim().toLowerCase(Locale.ROOT));
    types.removeIf(String::isEmpty);
    Collections.sort(types);
    com.fasterxml.jackson.databind.node.ArrayNode ta = n.arrayNode();
    types.forEach(ta::add);
    return hash(fee, ov, ta, instantNode(c.path("start_date")), instantNode(c.path("end_date")),
        instantNode(c.path("voting_start_date")), instantNode(c.path("voting_end_date")),
        n.numberNode(c.path("public_weight").asInt(0)));
  }

  /** A date-time as epoch seconds (UTC when no zone is given); blank is null. */
  static JsonNode instantNode(JsonNode v) {
    com.fasterxml.jackson.databind.node.JsonNodeFactory n = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance;
    String s = v == null ? "" : v.asText("").trim();
    if (s.isEmpty() || "null".equals(s)) return n.nullNode();
    try { return n.numberNode(java.time.OffsetDateTime.parse(s).toEpochSecond()); } catch (Exception ignored) { /* next */ }
    try { return n.numberNode(java.time.LocalDateTime.parse(s).toEpochSecond(java.time.ZoneOffset.UTC)); } catch (Exception ignored) { /* next */ }
    try { return n.numberNode(LocalDate.parse(s.substring(0, Math.min(10, s.length()))).atStartOfDay().toEpochSecond(java.time.ZoneOffset.UTC)); } catch (Exception ignored) { /* raw */ }
    return n.textNode(s);
  }

  /** The judge-matching profile of a challenge, as the engine derives it. */
  public static JudgeMatcher.Profile profile(ReadinessFacts f) {
    return new Ctx(f).profile;
  }

  /** The judge workload calculation of a challenge, as the engine derives it. */
  public static Map<String, Object> workload(ReadinessFacts f) {
    return new Ctx(f).workload;
  }

  public static String hash(JsonNode... parts) {
    StringBuilder sb = new StringBuilder();
    for (JsonNode p : parts) sb.append(p == null || p.isMissingNode() ? "∅" : p.toString()).append('|');
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d, 0, 8);
    } catch (Exception e) {
      return Integer.toHexString(sb.toString().hashCode());
    }
  }

  static List<Map<String, Object>> list(JsonNode arr) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (!arr.isArray()) return out;
    for (JsonNode n : arr) {
      Map<String, Object> m = new LinkedHashMap<>();
      n.fields().forEachRemaining(e -> {
        JsonNode v = e.getValue();
        m.put(e.getKey(), v.isNumber() ? (Object) v.numberValue() : v.isBoolean() ? (Object) v.booleanValue() : v.asText());
      });
      out.add(m);
    }
    return out;
  }

  /** A date from YYYY-MM-DD or an ISO instant (taken in Australia/Sydney). */
  public static LocalDate date(String s) {
    if (s == null || s.isBlank() || "null".equals(s)) return null;
    try {
      if (s.length() == 10) return LocalDate.parse(s);
      return Instant.parse(s.endsWith("Z") || s.matches(".*[+-]\\d\\d:\\d\\d$") ? s : s + "Z")
          .atZone(ZoneId.of("Australia/Sydney")).toLocalDate();
    } catch (Exception e) {
      return null;
    }
  }

  static String money(long cents) {
    String sign = cents < 0 ? "-" : "";
    long a = Math.abs(cents);
    return sign + "$" + String.format(Locale.ROOT, "%,d.%02d", a / 100, a % 100);
  }

  static boolean blank(String s) {
    return s == null || s.isBlank();
  }

  static String lower(String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }

  static String firstNonBlank(String a, String b) {
    return blank(a) ? (b == null ? "" : b) : a;
  }
}
