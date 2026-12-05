package com.fiftythree.challenges.readiness;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The readiness calculators. Pure functions: no Spring, no database, no clock
 * except the {@code today} passed in, so every figure is reproducible in a test.
 *
 * <p>Money is always integer cents ({@code long}); no floating point touches
 * an amount, and no tax rate is assumed — it comes from the platform's tax
 * configuration or is reported as unknown.
 */
public final class Calculators {

  private Calculators() {}

  // ───────────────────────────── judge workload ─────────────────────────────

  /**
   * assessments = entries × assessmentsPerEntry;
   * hours = assessments × minutesPerAssessment ÷ 60 × (1 + contingency);
   * minimum judges = ceil(hours ÷ hoursPerJudge).
   *
   * <p>Computed in integers: judges = ceil(a × m × (100 + c) ÷ (6000 × h)), so
   * 500 entries × 3 × 5 min at 20% with 30 h per judge is exactly 5.
   */
  public static Map<String, Object> judgeWorkload(long entries, int assessmentsPerEntry,
      int minutesPerAssessment, int contingencyPct, int hoursPerJudge) {
    long e = Math.max(0, entries);
    int a = Math.max(1, assessmentsPerEntry);
    int m = Math.max(1, minutesPerAssessment);
    int c = Math.max(0, contingencyPct);
    int h = Math.max(1, hoursPerJudge);
    long assessments = e * a;
    long minuteUnits = assessments * m * (100L + c); // minutes × 100
    long judges = ceilDiv(minuteUnits, 6000L * h);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("entries", e);
    out.put("assessments_per_entry", a);
    out.put("minutes_per_assessment", m);
    out.put("contingency_pct", c);
    out.put("hours_per_judge", h);
    out.put("assessments", assessments);
    // hours to one decimal place, for display only
    out.put("hours", Math.round(minuteUnits / 600.0) / 10.0);
    out.put("min_judges", judges);
    out.put("formula", "ceil(entries × assessments per entry × minutes ÷ 60 × (1 + contingency) ÷ hours per judge)");
    return out;
  }

  // ─────────────────────────────── staffing ────────────────────────────────

  public record StaffNeed(String role, double hoursNeeded, double hoursConfirmed,
      double hoursSuggested, boolean critical) {
    public boolean covered() {
      return hoursNeeded <= 0 ? hoursConfirmed > 0 || !critical : hoursConfirmed + 1e-9 >= hoursNeeded;
    }
  }

  /**
   * Moderation hours = entries × minutes per entry ÷ 60 × (1 + contingency);
   * support hours = registrations × tickets per 100 ÷ 100 × minutes per ticket
   * ÷ 60 × (1 + contingency). Roles with no hours (results approver, child
   * safety officer) need one confirmed person.
   */
  public static Map<String, Object> staffing(long entries, long registrations,
      int moderationMinutesPerEntry, int ticketsPer100, int minutesPerTicket, int contingencyPct,
      boolean minors, boolean video, List<Map<String, Object>> assignments) {
    int c = Math.max(0, contingencyPct);
    double moderation = entries * Math.max(0, moderationMinutesPerEntry) / 60.0 * (1 + c / 100.0);
    double support = registrations * Math.max(0, ticketsPer100) / 100.0
        * Math.max(0, minutesPerTicket) / 60.0 * (1 + c / 100.0);
    Map<String, double[]> byRole = new LinkedHashMap<>(); // confirmed, suggested, people
    for (Map<String, Object> a : assignments) {
      String role = String.valueOf(a.getOrDefault("role", ""));
      double hours = toDouble(a.get("hours"));
      boolean confirmed = Boolean.TRUE.equals(a.get("confirmed"));
      double[] t = byRole.computeIfAbsent(role, k -> new double[3]);
      if (confirmed) {
        t[0] += hours;
        t[2] += 1;
      } else {
        t[1] += hours;
      }
    }
    List<StaffNeed> needs = new ArrayList<>();
    needs.add(need("moderator", round1(moderation), byRole, true));
    needs.add(need("support", round1(support), byRole, false));
    needs.add(need("results_approver", 0, byRole, true));
    if (minors) needs.add(need("child_safety_officer", 0, byRole, true));
    if (video) needs.add(need("technical", 0, byRole, false));
    List<Map<String, Object>> rows = new ArrayList<>();
    for (StaffNeed n : needs) {
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("role", n.role());
      r.put("hours_needed", n.hoursNeeded());
      r.put("hours_confirmed", n.hoursConfirmed());
      r.put("hours_suggested", n.hoursSuggested());
      r.put("critical", n.critical());
      r.put("covered", n.covered());
      rows.add(r);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("moderation_hours", round1(moderation));
    out.put("support_hours", round1(support));
    out.put("roles", rows);
    out.put("formula", "moderation = entries × minutes per entry ÷ 60 × (1 + contingency); "
        + "support = registrations × tickets per 100 ÷ 100 × minutes per ticket ÷ 60 × (1 + contingency)");
    return out;
  }

  private static StaffNeed need(String role, double hours, Map<String, double[]> byRole, boolean critical) {
    double[] t = byRole.getOrDefault(role, new double[3]);
    double confirmed = hours <= 0 ? t[2] : t[0];
    return new StaffNeed(role, hours, round1(confirmed), round1(t[1]), critical);
  }

  // ──────────────────────────────── finance ────────────────────────────────

  /**
   * Revenue against expenses in integer cents.
   *
   * <ul>
   *   <li>gross fees = paid entries × fee
   *   <li>processing = paid entries × fixed + gross × bps ÷ 10 000 (rounded up)
   *   <li>net fees = gross − processing
   *   <li>secured income = net fees + <b>confirmed</b> sponsorship only
   *   <li>costs = expenses + every prize's value
   *   <li>break-even entries = ceil((costs − confirmed sponsorship) ÷ net fee per entry)
   *   <li>prize funding = confirmed prize funding ÷ cash prize total
   * </ul>
   *
   * <p>Tax is reported only when the platform tax configuration gives a rate;
   * otherwise {@code tax_status} is "unconfigured".
   */
  public static Map<String, Object> finance(long feeCents, long paidEntries, long feeBps, long feeFixedCents,
      List<Map<String, Object>> expenses, List<Map<String, Object>> prizes,
      List<Map<String, Object>> sponsorships, Integer taxRateBps, boolean pricesIncludeTax) {
    long fee = Math.max(0, feeCents);
    long n = Math.max(0, paidEntries);
    long gross = fee * n;
    long processing = fee == 0 ? 0 : n * Math.max(0, feeFixedCents) + ceilDiv(gross * Math.max(0, feeBps), 10_000);
    long net = gross - processing;
    long perEntryNet = fee == 0 ? 0 : fee - Math.max(0, feeFixedCents) - ceilDiv(fee * Math.max(0, feeBps), 10_000);
    long expenseTotal = sum(expenses, "amount_cents");
    long cashPrizes = 0;
    long nonCashPrizes = 0;
    long confirmedPrizeFunding = 0;
    List<String> unconfirmedPrizes = new ArrayList<>();
    for (Map<String, Object> p : prizes) {
      long amt = toLong(p.get("amount_cents"));
      boolean cash = !"non_cash".equals(String.valueOf(p.getOrDefault("type", "cash")));
      if (cash) cashPrizes += amt; else nonCashPrizes += amt;
      if ("confirmed".equals(String.valueOf(p.get("funding_status")))) {
        confirmedPrizeFunding += amt;
      } else {
        unconfirmedPrizes.add(String.valueOf(p.getOrDefault("label", "Prize")));
      }
    }
    long confirmedSponsorship = 0;
    long pendingSponsorship = 0;
    for (Map<String, Object> s : sponsorships) {
      long amt = toLong(s.get("amount_cents"));
      if ("confirmed".equals(String.valueOf(s.get("status")))) confirmedSponsorship += amt;
      else pendingSponsorship += amt;
    }
    long costs = expenseTotal + cashPrizes + nonCashPrizes;
    long secured = net + confirmedSponsorship;
    Long breakEven = null;
    long shortfall = costs - confirmedSponsorship;
    if (shortfall <= 0) breakEven = 0L;
    else if (perEntryNet > 0) breakEven = ceilDiv(shortfall, perEntryNet);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("currency", "AUD");
    out.put("fee_cents", fee);
    out.put("fee_bps", Math.max(0, feeBps));
    out.put("fee_fixed_cents", Math.max(0, feeFixedCents));
    out.put("paid_entries", n);
    out.put("gross_fee_cents", gross);
    out.put("processing_cents", processing);
    out.put("net_fee_cents", net);
    out.put("confirmed_sponsorship_cents", confirmedSponsorship);
    out.put("pending_sponsorship_cents", pendingSponsorship);
    out.put("expense_cents", expenseTotal);
    out.put("cash_prize_cents", cashPrizes);
    out.put("non_cash_prize_cents", nonCashPrizes);
    out.put("total_cost_cents", costs);
    out.put("secured_income_cents", secured);
    out.put("projected_net_cents", secured - costs);
    out.put("break_even_entries", breakEven);
    out.put("confirmed_prize_funding_cents", confirmedPrizeFunding);
    long prizeTotal = cashPrizes + nonCashPrizes;
    out.put("prize_total_cents", prizeTotal);
    out.put("prize_funding_covered", prizeTotal == 0 || confirmedPrizeFunding >= prizeTotal);
    out.put("unconfirmed_prizes", unconfirmedPrizes);
    if (taxRateBps == null) {
      out.put("tax_status", "unconfigured");
    } else {
      long tax = pricesIncludeTax
          ? gross * taxRateBps / (10_000L + taxRateBps)
          : gross * taxRateBps / 10_000L;
      out.put("tax_status", "configured");
      out.put("tax_rate_bps", taxRateBps);
      out.put("tax_on_fees_cents", tax);
    }
    out.put("note", "Only confirmed sponsorship and confirmed prize funding count as secured.");
    return out;
  }

  // ─────────────────────────────── marketing ───────────────────────────────

  /** Days before opening at which the standard campaign steps fall. */
  public static final int[] MARKETING_OFFSETS = {60, 45, 30, 21, 14, 7, 1, 0};
  private static final Map<Integer, String[]> MARKETING_STEPS = Map.of(
      60, new String[] {"Announce: save the date", "email"},
      45, new String[] {"Reveal the theme and judges (confirmed only)", "social"},
      30, new String[] {"Partner and community outreach", "outreach"},
      21, new String[] {"Feature story / how to enter", "blog"},
      14, new String[] {"Prize spotlight (confirmed prizes only)", "social"},
      7, new String[] {"One week to go reminder", "email"},
      1, new String[] {"Opens tomorrow", "social"},
      0, new String[] {"We're open — enter now", "email"});

  /**
   * The campaign schedule relative to the opening date. When fewer than 60
   * days remain the steps are compressed proportionally into the time left;
   * no step is ever scheduled in the past.
   */
  public static List<Map<String, Object>> marketingPlan(LocalDate opening, LocalDate today) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (opening == null) return out;
    long daysLeft = ChronoUnit.DAYS.between(today, opening);
    if (daysLeft < 0) return out;
    boolean compressed = daysLeft < MARKETING_OFFSETS[0];
    LocalDate last = null;
    for (int o : MARKETING_OFFSETS) {
      long offset = compressed ? Math.round((double) o * daysLeft / MARKETING_OFFSETS[0]) : o;
      LocalDate date = opening.minusDays(offset);
      if (date.isBefore(today)) date = today;
      if (last != null && date.isBefore(last)) date = last;
      last = date;
      String[] step = MARKETING_STEPS.get(o);
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("key", "t-" + o);
      m.put("standard_offset_days", o);
      m.put("scheduled_for", date.toString());
      m.put("title", step[0]);
      m.put("channel", step[1]);
      m.put("compressed", compressed);
      out.add(m);
    }
    return out;
  }

  // ─────────────────────────────── forecast ────────────────────────────────

  /**
   * A registration funnel and a weekly cumulative registration curve between
   * registration opening and the submission deadline. Every number here is a
   * FORECAST built from the stated assumptions; actuals are reported apart and
   * never blended in.
   */
  public static Map<String, Object> forecast(long targetEntries, int visitToRegistrationPct,
      int registrationToSubmissionPct, LocalDate opens, LocalDate closes, long actualSubmissions) {
    int r2s = Math.max(1, Math.min(100, registrationToSubmissionPct));
    int v2r = Math.max(1, Math.min(100, visitToRegistrationPct));
    long registrations = ceilDiv(Math.max(0, targetEntries) * 100, r2s);
    long visits = ceilDiv(registrations * 100, v2r);
    List<Map<String, Object>> curve = new ArrayList<>();
    if (opens != null && closes != null && !closes.isBefore(opens)) {
      long days = Math.max(1, ChronoUnit.DAYS.between(opens, closes));
      for (long d = 0; d <= days; d += 7) {
        curve.add(point(opens.plusDays(d), registrations, (double) d / days));
      }
      if (days % 7 != 0) curve.add(point(closes, registrations, 1.0));
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("kind", "forecast");
    out.put("label", "Forecast — based on the assumptions below, not historical data");
    out.put("target_entries", targetEntries);
    out.put("assumed_visit_to_registration_pct", v2r);
    out.put("assumed_registration_to_submission_pct", r2s);
    out.put("forecast_visits", visits);
    out.put("forecast_registrations", registrations);
    out.put("forecast_submissions", targetEntries);
    out.put("curve", curve);
    out.put("actual_submissions", actualSubmissions);
    return out;
  }

  /** A launch spike and a deadline rush: 40% in the first quarter, 35% in the last. */
  private static Map<String, Object> point(LocalDate date, long total, double t) {
    double share;
    if (t <= 0.25) share = 0.40 * (t / 0.25);
    else if (t <= 0.75) share = 0.40 + 0.25 * ((t - 0.25) / 0.5);
    else share = 0.65 + 0.35 * ((t - 0.75) / 0.25);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("date", date.toString());
    m.put("forecast_cumulative_registrations", Math.round(total * Math.min(1.0, share)));
    return m;
  }

  // ─────────────────────────────── helpers ─────────────────────────────────

  public static long ceilDiv(long a, long b) {
    if (b <= 0) return 0;
    return a <= 0 ? 0 : (a + b - 1) / b;
  }

  static long sum(List<Map<String, Object>> rows, String key) {
    long t = 0;
    for (Map<String, Object> r : rows) t += toLong(r.get(key));
    return t;
  }

  static long toLong(Object o) {
    if (o instanceof Number n) return n.longValue();
    try {
      return o == null ? 0 : Math.round(Double.parseDouble(String.valueOf(o).trim()));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  static double toDouble(Object o) {
    if (o instanceof Number n) return n.doubleValue();
    try {
      return o == null ? 0 : Double.parseDouble(String.valueOf(o).trim());
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  static double round1(double v) {
    return Math.round(v * 10) / 10.0;
  }
}
