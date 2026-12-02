package com.fiftythree.challenges.results;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How a challenge's winners are decided, as published to participants.
 *
 * <pre>
 * {
 *   "awards": [
 *     {"key":"official", "label":"Winner", "basis":"combined", "places":3},
 *     {"key":"peoples_choice", "label":"People's Choice", "basis":"public", "places":1},
 *     {"key":"best_teen", "label":"Best Teen Entry", "basis":"combined", "places":1, "division":"teens"}
 *   ],
 *   "tie_break_primary": "judge_score",
 *   "tie_break_secondary": "public_votes",
 *   "joint_winners_allowed": false,
 *   "unresolved_tie_method": "additional_judging"
 * }
 * </pre>
 *
 * Kept in the challenge's settings under {@code results_rules}; locked and
 * versioned ({@code competition_rules_version}) when the challenge is
 * published.
 */
public record CompetitionRules(
    List<Award> awards,
    String tieBreakPrimary,
    String tieBreakSecondary,
    boolean jointWinnersAllowed,
    String unresolvedTieMethod) {

  /** One award category. {@code basis}: combined (judges + public by the weights), judges, or public. */
  public record Award(String key, String label, String basis, int places, String division) {}

  public static final List<String> BASES = List.of("combined", "judges", "public");
  /** Tie-break methods, applied in the order primary then secondary. */
  public static final Map<String, String> TIE_BREAKS = tieBreakMethods();
  public static final Map<String, String> UNRESOLVED = Map.of(
      "additional_judging", "The judges score the tied entries again in a tie-break round.",
      "additional_voting", "A tie-break public vote is held between the tied entries.",
      "joint_winners", "The tied entries share the place as joint winners.",
      "manual_review", "A documented review decides, approved by two different administrators.");
  public static final int MAX_PLACES = 10;
  public static final int MAX_AWARDS = 8;
  static final Set<String> DIVISIONS = Set.of("children", "teens", "adults", "ndis");

  private static Map<String, String> tieBreakMethods() {
    Map<String, String> m = new LinkedHashMap<>();
    m.put("judge_score", "the higher average judges' score");
    m.put("public_votes", "more counted public votes");
    m.put("criterion_theme_interpretation", "the higher average judges' score for theme interpretation");
    m.put("criterion_originality_creativity", "the higher average judges' score for originality and creativity");
    m.put("criterion_technical_skill", "the higher average judges' score for technical skill");
    m.put("criterion_emotional_impact", "the higher average judges' score for emotional impact");
    m.put("earliest_submission", "the entry submitted first");
    m.put("none", "no automatic tie-break");
    return m;
  }

  /** The rules used when a challenge has none of its own: one winner, a People's Choice. */
  public static CompetitionRules defaults(int places) {
    return new CompetitionRules(List.of(
        new Award("official", "Winner", "combined", Math.max(1, Math.min(MAX_PLACES, places)), ""),
        new Award("peoples_choice", "People's Choice", "public", 1, "")),
        "judge_score", "public_votes", false, "manual_review");
  }

  /**
   * Reads rules from JSON, or the defaults when there are none. Throws
   * IllegalArgumentException naming the problem when they are invalid.
   */
  public static CompetitionRules from(JsonNode n) {
    if (n == null || n.isMissingNode() || n.isNull() || !n.isObject() || n.size() == 0) {
      return defaults(1);
    }
    List<Award> awards = new ArrayList<>();
    Set<String> keys = new LinkedHashSet<>();
    for (JsonNode a : n.path("awards")) {
      String key = a.path("key").asText("").trim().toLowerCase().replaceAll("[^a-z0-9_]", "_");
      if (key.isEmpty() || key.length() > 40) throw new IllegalArgumentException("Every award needs a short key.");
      if (!keys.add(key)) throw new IllegalArgumentException("Two awards have the key \"" + key + "\".");
      String basis = a.path("basis").asText("combined");
      if (!BASES.contains(basis)) throw new IllegalArgumentException("Unknown award basis: " + basis);
      int places = a.path("places").asInt(1);
      if (places < 1 || places > MAX_PLACES) {
        throw new IllegalArgumentException("An award has between 1 and " + MAX_PLACES + " places.");
      }
      String division = a.path("division").asText("").trim().toLowerCase();
      if (!division.isEmpty() && !DIVISIONS.contains(division)) {
        throw new IllegalArgumentException("Unknown division: " + division);
      }
      String label = a.path("label").asText("").trim();
      awards.add(new Award(key, label.isEmpty() ? key.replace('_', ' ') : label, basis, places, division));
    }
    if (awards.isEmpty()) throw new IllegalArgumentException("Configure at least one award.");
    if (awards.size() > MAX_AWARDS) throw new IllegalArgumentException("At most " + MAX_AWARDS + " awards.");
    String primary = n.path("tie_break_primary").asText("judge_score");
    String secondary = n.path("tie_break_secondary").asText("none");
    if (!TIE_BREAKS.containsKey(primary) || !TIE_BREAKS.containsKey(secondary)) {
      throw new IllegalArgumentException("Unknown tie-break method.");
    }
    if (!"none".equals(primary) && primary.equals(secondary)) {
      throw new IllegalArgumentException("The secondary tie-break must differ from the primary.");
    }
    boolean joint = n.path("joint_winners_allowed").asBoolean(false);
    String unresolved = n.path("unresolved_tie_method").asText(joint ? "joint_winners" : "manual_review");
    if (!UNRESOLVED.containsKey(unresolved)) throw new IllegalArgumentException("Unknown way to settle a tie.");
    if ("joint_winners".equals(unresolved) && !joint) {
      throw new IllegalArgumentException("Settling ties with joint winners needs joint winners to be allowed.");
    }
    return new CompetitionRules(List.copyOf(awards), primary, secondary, joint, unresolved);
  }

  public Award award(String key) {
    return awards.stream().filter(a -> a.key().equals(key)).findFirst().orElse(null);
  }

  /** The tie-break methods to apply, in order, skipping "none". */
  public List<String> tieBreaks() {
    List<String> out = new ArrayList<>();
    if (!"none".equals(tieBreakPrimary)) out.add(tieBreakPrimary);
    if (!"none".equals(tieBreakSecondary)) out.add(tieBreakSecondary);
    return out;
  }

  public ObjectNode toJson(ObjectMapper m) {
    ObjectNode o = m.createObjectNode();
    ArrayNode a = o.putArray("awards");
    for (Award w : awards) {
      ObjectNode x = a.addObject();
      x.put("key", w.key());
      x.put("label", w.label());
      x.put("basis", w.basis());
      x.put("places", w.places());
      x.put("division", w.division());
    }
    o.put("tie_break_primary", tieBreakPrimary);
    o.put("tie_break_secondary", tieBreakSecondary);
    o.put("joint_winners_allowed", jointWinnersAllowed);
    o.put("unresolved_tie_method", unresolvedTieMethod);
    return o;
  }

  /** The rules in plain words, as shown to participants before they enter. */
  public List<String> describe() {
    List<String> out = new ArrayList<>();
    for (Award a : awards) {
      String basis = switch (a.basis()) {
        case "judges" -> "the judges' scores";
        case "public" -> "counted public votes";
        default -> "the judges' scores and public votes combined by the published weighting";
      };
      out.add(a.label() + ": " + (a.places() == 1 ? "one winner" : a.places() + " places")
          + (a.division().isEmpty() ? "" : " (" + a.division() + " division)") + ", decided by " + basis + ".");
    }
    out.add("Equal scores share a place. A tie is broken by " + TIE_BREAKS.get(tieBreakPrimary)
        + ("none".equals(tieBreakSecondary) ? "" : ", then by " + TIE_BREAKS.get(tieBreakSecondary)) + ".");
    out.add("If entries are still tied: " + UNRESOLVED.get(unresolvedTieMethod)
        + (jointWinnersAllowed ? " Joint winners are allowed." : " Joint winners are not allowed."));
    out.add("Results are checked and approved before they are published; no winner is announced while a tie is unresolved.");
    return out;
  }
}
