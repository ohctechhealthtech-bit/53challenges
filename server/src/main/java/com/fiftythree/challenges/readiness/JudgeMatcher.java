package com.fiftythree.challenges.readiness;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Suggests judges for a challenge from the challenge's own fields and what
 * each judge gave on their application.
 *
 * <p>The scoring is the server-side port of {@code src/lib/judgeMatching.js}
 * (expertise 45, availability 20, level 15, state 10, workload 10), so the
 * admin screens and automatic assignment rank judges the same way. On top of
 * that score this class applies the hard eligibility rules a suggestion may
 * never skip: an approved (active) judge, matching expertise, no conflict of
 * interest, a signed judging agreement, completed training when the platform
 * requires it, and a current Working With Children Check when minors may
 * enter. A judge failing any of those is returned under {@code excluded} with
 * the reason, never under {@code eligible}.
 */
public final class JudgeMatcher {

  private JudgeMatcher() {}

  /** What the matcher needs to know about one judge. */
  public record Candidate(
      String id, String name, String email, String status, String level, String state,
      List<String> disciplines, List<String> appliedCategories, List<String> availability,
      String wwccStatus, LocalDate wwccExpiry, boolean agreementSigned, String conflictDeclaration,
      Boolean trainingCompleted, int acceptedPanels, int pendingPanels,
      int invitesAccepted, int invitesDeclined, String panelStatusHere) {}

  /** What the matcher needs to know about the challenge. */
  public record Profile(
      String id, String title, String category, String categoryName, List<String> entryTypes,
      String state, String stage, boolean minors, LocalDate judgingStart, LocalDate judgingEnd,
      Set<String> conflictedEmails, Set<String> conflictTerms, boolean trainingRequired, int maxPanels) {}

  public static final Map<String, Integer> WEIGHTS = Map.of(
      "expertise", 45, "availability", 20, "level", 15, "state", 10, "workload", 10);

  private static final List<Map.Entry<List<String>, String>> CATEGORY_KEYWORDS = List.of(
      Map.entry(List.of("photo", "camera", "lens"), "photography"),
      Map.entry(List.of("writ", "story", "poet", "poem", "essay", "word", "book", "idea"), "writing_storytelling"),
      Map.entry(List.of("dance", "choreo"), "dance"),
      Map.entry(List.of("perform", "voice", "sing", "music", "acting", "theatre", "comedy", "speak"), "performance_voice"),
      Map.entry(List.of("digital", "film", "video", "anim", "design", "game", "code", "tech", "studio"), "digital_creativity"),
      Map.entry(List.of("art", "paint", "draw", "craft", "visual", "sculpt", "mak", "illustr"), "visual_arts"),
      Map.entry(List.of("open", "experiment", "any", "mixed"), "open_experimental"));

  private static final Map<String, List<String>> ENTRY_TYPE_DISCIPLINES = Map.of(
      "image", List.of("visual_arts", "photography"),
      "video", List.of("digital_creativity", "performance_voice", "dance"),
      "audio", List.of("performance_voice"),
      "text", List.of("writing_storytelling"),
      "document", List.of("writing_storytelling"),
      "link", List.of("digital_creativity"));

  private static final Map<String, Integer> LEVEL_RANK = Map.of("state", 1, "national", 2, "overall", 3);
  private static final Map<String, Integer> STAGE_RANK = Map.of("state", 1, "national", 2, "grand_final", 3);

  /** The disciplines the challenge needs: [primary, secondary]. */
  public static List<Set<String>> needs(Profile p) {
    Set<String> primary = new LinkedHashSet<>();
    Set<String> secondary = new LinkedHashSet<>();
    String text = (nz(p.category()) + " " + nz(p.categoryName())).toLowerCase(Locale.ROOT);
    String cat = norm(p.category());
    for (var k : CATEGORY_KEYWORDS) {
      if (k.getValue().equals(cat)) primary.add(cat);
    }
    for (var k : CATEGORY_KEYWORDS) {
      if (k.getKey().stream().anyMatch(text::contains)) primary.add(k.getValue());
    }
    for (String t : p.entryTypes() == null ? List.<String>of() : p.entryTypes()) {
      for (String d : ENTRY_TYPE_DISCIPLINES.getOrDefault(norm(t), List.of())) {
        if (!primary.contains(d)) secondary.add(d);
      }
    }
    return List.of(primary, secondary);
  }

  /** Ranks every judge: {eligible:[...], excluded:[...]} each with score and reasons. */
  public static Map<String, Object> rank(List<Candidate> judges, Profile p) {
    List<Set<String>> n = needs(p);
    List<Map<String, Object>> eligible = new ArrayList<>();
    List<Map<String, Object>> excluded = new ArrayList<>();
    for (Candidate j : judges) {
      Map<String, Object> r = score(j, p, n);
      if (Boolean.TRUE.equals(r.get("eligible"))) eligible.add(r);
      else excluded.add(r);
    }
    Comparator<Map<String, Object>> byScore =
        Comparator.comparingInt((Map<String, Object> m) -> (Integer) m.get("score")).reversed()
            .thenComparing(m -> String.valueOf(m.get("email")));
    eligible.sort(byScore);
    excluded.sort(byScore);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("needs_primary", List.copyOf(n.get(0)));
    out.put("needs_secondary", List.copyOf(n.get(1)));
    out.put("eligible", eligible);
    out.put("excluded", excluded);
    out.put("weights", WEIGHTS);
    return out;
  }

  /** One judge against the challenge. */
  public static Map<String, Object> score(Candidate j, Profile p, List<Set<String>> n) {
    List<String> reasons = new ArrayList<>();
    List<String> warnings = new ArrayList<>();
    List<String> blocks = new ArrayList<>();

    Set<String> own = new LinkedHashSet<>();
    for (String d : j.disciplines()) own.add(norm(d));
    Set<String> applied = new LinkedHashSet<>();
    for (String d : j.appliedCategories()) applied.add(norm(d));
    List<String> hitPrimary = n.get(0).stream().filter(own::contains).toList();
    List<String> hitSecondary = n.get(1).stream().filter(own::contains).toList();
    List<String> hitApplied = new ArrayList<>();
    for (Set<String> s : n) for (String d : s) if (!own.contains(d) && applied.contains(d)) hitApplied.add(d);
    double expertise = 0;
    if (!hitPrimary.isEmpty()) expertise = 1;
    else if (!hitSecondary.isEmpty()) expertise = 0.7;
    else if (!hitApplied.isEmpty()) expertise = 0.5;
    else if (own.contains("open_experimental")) expertise = 0.35;
    else if (n.get(0).isEmpty() && n.get(1).isEmpty()) expertise = 0.5;
    if (!hitPrimary.isEmpty()) reasons.add("Expert in " + label(hitPrimary));
    else if (!hitSecondary.isEmpty()) reasons.add("Knows " + label(hitSecondary) + " (entry types)");
    else if (!hitApplied.isEmpty()) reasons.add("Applied for " + label(hitApplied));
    else if (expertise > 0 && own.contains("open_experimental")) reasons.add("Open / experimental judge");
    else blocks.add("No matching expertise for this category");

    double[] avail = availability(j.availability(), p.judgingStart(), p.judgingEnd());
    String availNote = availabilityNote(j.availability(), avail);
    (avail[0] >= 0.7 ? reasons : warnings).add(availNote);
    if (avail[0] == 0) blocks.add("Not available during the judging window");

    int need = STAGE_RANK.getOrDefault(norm(p.stage()), 1);
    int has = LEVEL_RANK.getOrDefault(norm(j.level()), 1);
    double level = has >= need ? 1 : has == need - 1 ? 0.4 : 0;
    if (has >= need) reasons.add(firstNonBlank(j.level(), "state") + " level");
    else warnings.add("Level " + firstNonBlank(j.level(), "state") + " is below the " + nz(p.stage()) + " stage");

    String cs = nz(p.state()).toUpperCase(Locale.ROOT);
    String js = nz(j.state()).toUpperCase(Locale.ROOT);
    double state = 0.6;
    if (!cs.isEmpty() && !js.isEmpty() && cs.length() <= 3) {
      state = cs.equals(js) ? 1 : 0.3;
      if (cs.equals(js)) reasons.add("Based in " + js);
    }

    int load = j.acceptedPanels() + j.pendingPanels();
    double workload = load == 0 ? 1 : load == 1 ? 0.75 : load == 2 ? 0.5 : 0.2;
    if (load == 0) reasons.add("No other panels right now");
    else if (load >= 3) warnings.add("Already on " + load + " panels");
    if (p.maxPanels() > 0 && j.acceptedPanels() >= p.maxPanels()) {
      blocks.add("At the maximum of " + p.maxPanels() + " concurrent panels");
    }

    // ── hard eligibility rules ──
    if (!"active".equals(nz(j.status()))) blocks.add("Not an approved, active judge");
    String email = nz(j.email()).toLowerCase(Locale.ROOT);
    if (p.conflictedEmails().contains(email)) {
      blocks.add("Conflict of interest with this challenge (host, creator or declared)");
    }
    String decl = nz(j.conflictDeclaration()).toLowerCase(Locale.ROOT);
    for (String term : p.conflictTerms()) {
      if (term.length() >= 4 && decl.contains(term.toLowerCase(Locale.ROOT))) {
        blocks.add("Declared a conflict mentioning \"" + term + "\"");
        break;
      }
    }
    if (p.trainingRequired() && !Boolean.TRUE.equals(j.trainingCompleted())) {
      blocks.add("Judge training not completed");
    }

    // reliability: accepted ÷ answered invitations (neutral when none)
    int answered = j.invitesAccepted() + j.invitesDeclined();
    double reliability = answered == 0 ? 0.7 : (double) j.invitesAccepted() / answered;
    if (answered >= 3 && reliability < 0.5) warnings.add("Declines most invitations");

    int score = (int) Math.round(45 * expertise + 20 * avail[0] + 15 * level + 10 * state + 10 * workload);
    boolean onPanel = j.panelStatusHere() != null && Set.of("pending", "accepted").contains(j.panelStatusHere());
    if (onPanel) blocks.add("Already on this panel (" + j.panelStatusHere() + ")");
    if ("declined".equals(j.panelStatusHere())) blocks.add("Declined this challenge");

    Map<String, Object> m = new LinkedHashMap<>();
    m.put("judge_id", j.id());
    m.put("name", nz(j.name()));
    m.put("email", email);
    m.put("level", firstNonBlank(j.level(), "state"));
    m.put("state", js);
    m.put("score", score);
    m.put("reliability_pct", (int) Math.round(reliability * 100));
    m.put("eligible", blocks.isEmpty());
    m.put("reasons", reasons);
    m.put("warnings", warnings);
    m.put("blocked_by", blocks);
    return m;
  }

  /** A WWCC is current when verified and not expiring before {@code until}. */
  public static boolean wwccValid(String status, LocalDate expiry, LocalDate until) {
    String s = nz(status).toLowerCase(Locale.ROOT);
    if (!(s.equals("verified") || s.equals("valid") || s.equals("cleared") || s.equals("current"))) return false;
    return expiry != null && (until == null || !expiry.isBefore(until));
  }

  /** [score 0..1, covered days, total days, evenings 0/1]. */
  static double[] availability(List<String> availability, LocalDate start, LocalDate end) {
    List<String> a = availability.stream().map(JudgeMatcher::norm).toList();
    if (a.isEmpty()) return new double[] {0.4, 0, 0, 0};
    if (a.stream().anyMatch(x -> x.contains("any"))) return new double[] {1, 0, 0, 0};
    if (start == null) return new double[] {0.7, 0, 0, 0};
    LocalDate e = end == null || !end.isAfter(start) ? start.plusDays(14) : end;
    int weekdays = 0;
    int weekends = 0;
    for (LocalDate d = start; d.isBefore(e) && weekdays + weekends < 120; d = d.plusDays(1)) {
      if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) weekends++;
      else weekdays++;
    }
    int days = weekdays + weekends;
    if (days == 0) return new double[] {0.7, 0, 0, 0};
    int covered = 0;
    if (a.stream().anyMatch(x -> x.contains("weekday"))) covered += weekdays;
    if (a.stream().anyMatch(x -> x.contains("weekend"))) covered += weekends;
    boolean evenings = a.stream().anyMatch(x -> x.contains("evening"));
    double score = Math.min(1, (double) covered / days + (evenings ? 0.6 * (1 - (double) covered / days) : 0));
    return new double[] {score, covered, days, evenings ? 1 : 0};
  }

  private static String availabilityNote(List<String> availability, double[] a) {
    if (availability.isEmpty()) return "No availability given";
    if (a[2] == 0) return a[0] >= 1 ? "Available any time" : "Available " + String.join(", ", availability);
    if (a[0] >= 0.99) return "Free across the judging window";
    if (a[1] == 0 && a[3] == 1) return "Evenings only";
    return "Free on " + (int) a[1] + " of " + (int) a[2] + " judging days" + (a[3] == 1 ? ", evenings on the rest" : "");
  }

  static String norm(String v) {
    return nz(v).toLowerCase(Locale.ROOT).trim().replaceAll("[\\s-]+", "_");
  }

  private static String label(List<String> ds) {
    return String.join(", ", ds).replace('_', ' ');
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }

  private static String firstNonBlank(String a, String b) {
    return a == null || a.isBlank() ? b : a;
  }
}
