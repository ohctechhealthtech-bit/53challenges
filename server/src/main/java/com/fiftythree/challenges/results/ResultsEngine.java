package com.fiftythree.challenges.results;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * The one place results are calculated (no database access: everything comes
 * in as {@link Inputs}, so every case can be tested directly).
 *
 * <p>Rules it applies, for each award separately:
 * <ol>
 *   <li>Only eligible entries count (approved, in the award's division);
 *       votes an admin excluded are already left out of the counts.
 *   <li>Scores are compared at two decimal places, rounded half-up
 *       ({@link #precise}). Votes are whole numbers.
 *   <li>Equal scores share a rank, standard competition style: 1, 1, 3, 4.
 *   <li>A tie that touches a winning place is broken by the published
 *       tie-break methods, primary then secondary, then by any completed
 *       tie-break round or approved manual decision for exactly those
 *       entries. Database order never decides anything.
 *   <li>What is still tied is shared as joint winners if the rules allow it;
 *       otherwise the award is {@code tie_break_pending} and names no winner.
 *   <li>An award where nobody scored anything (zero votes, nothing judged)
 *       has no result rather than an everybody-tied result.
 * </ol>
 */
public final class ResultsEngine {

  private ResultsEngine() {}

  // ─────────────────────────────── inputs ──────────────────────────────────

  public record EntryInfo(String id, String title, String division, Instant submittedAt) {}

  /** A tie settled outside the automatic methods, for exactly {@code entryIds} at {@code place}. */
  public record Resolution(String id, String awardKey, int place, Set<String> entryIds, String method,
      String status, Map<String, Double> roundScores, String winnerEntryId) {}

  public record Inputs(
      List<EntryInfo> entries,
      Map<String, Double> judgeAverage,
      Map<String, Map<String, Double>> criterionAverage,
      Map<String, Long> votes,
      double judgeWeight,
      double publicWeight,
      List<Resolution> resolutions) {}

  // ─────────────────────────────── output ──────────────────────────────────

  /** One step of a tie-break: the method used and each tied entry's value under it. */
  public record Step(String method, Map<String, Double> values) {}

  /** A run of entries at one rank. */
  public record Group(List<String> entryIds, int rank, String state, List<Step> steps, String resolutionId) {}

  public record Winner(String entryId, int place, int jointIndex, double score) {}

  public record AwardResult(String key, String label, String basis, int places, String division,
      String status, Map<String, Double> scores, List<Group> groups, List<Winner> winners) {}

  /** Group states. */
  public static final String SINGLE = "single";
  public static final String TIED = "tied";
  public static final String BROKEN = "broken";
  public static final String JOINT = "joint";
  public static final String PENDING = "tie_break_pending";

  /** Award states. */
  public static final String DECIDED = "decided";
  public static final String NO_RESULT = "no_result";

  // ─────────────────────────────── maths ───────────────────────────────────

  /** Two decimal places, half-up: the precision every comparison uses. */
  public static double precise(double v) {
    if (!Double.isFinite(v)) return 0;
    return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
  }

  /** Votes as a share of the most-voted eligible entry, 0–100. */
  static double publicScore(Inputs in, String id, long maxVotes) {
    return maxVotes <= 0 ? 0 : precise(100.0 * in.votes().getOrDefault(id, 0L) / maxVotes);
  }

  /**
   * Judges and public combined by the challenge's weights. With only one of
   * the two available it counts in full, so an unjudged entry is not ranked
   * below entries that did worse.
   */
  static double combined(Inputs in, String id, long maxVotes) {
    Double j = in.judgeAverage().get(id);
    boolean hasVotes = maxVotes > 0;
    if (j == null && !hasVotes) return 0;
    if (j == null) return publicScore(in, id, maxVotes);
    if (!hasVotes) return precise(j);
    double total = in.judgeWeight() + in.publicWeight();
    double jw = total <= 0 ? 0.5 : in.judgeWeight() / total;
    return precise(jw * j + (1 - jw) * publicScore(in, id, maxVotes));
  }

  // ─────────────────────────────── engine ──────────────────────────────────

  public static List<AwardResult> calculate(CompetitionRules rules, Inputs in) {
    long maxVotes = in.entries().stream().mapToLong(e -> in.votes().getOrDefault(e.id(), 0L)).max().orElse(0);
    List<AwardResult> out = new ArrayList<>();
    for (CompetitionRules.Award award : rules.awards()) {
      out.add(award(rules, award, in, maxVotes));
    }
    return out;
  }

  private static AwardResult award(CompetitionRules rules, CompetitionRules.Award award, Inputs in, long maxVotes) {
    List<EntryInfo> eligible = in.entries().stream()
        .filter(e -> award.division().isEmpty() || award.division().equalsIgnoreCase(e.division()))
        .toList();
    Map<String, Double> score = new LinkedHashMap<>();
    for (EntryInfo e : eligible) {
      double s = switch (award.basis()) {
        case "judges" -> precise(in.judgeAverage().getOrDefault(e.id(), 0d));
        case "public" -> in.votes().getOrDefault(e.id(), 0L);
        default -> combined(in, e.id(), maxVotes);
      };
      score.put(e.id(), s);
    }
    if (score.isEmpty() || score.values().stream().allMatch(v -> v <= 0)) {
      return new AwardResult(award.key(), award.label(), award.basis(), award.places(), award.division(),
          NO_RESULT, score, List.of(), List.of());
    }

    Map<String, EntryInfo> info = new HashMap<>();
    eligible.forEach(e -> info.put(e.id(), e));
    // Display order only (title, then id): never used to decide between equal scores.
    List<String> ordered = new ArrayList<>(score.keySet());
    ordered.sort(Comparator.comparingDouble((String id) -> score.get(id)).reversed()
        .thenComparing(id -> info.get(id).title() == null ? "" : info.get(id).title())
        .thenComparing(id -> id));

    List<Group> groups = new ArrayList<>();
    int i = 0;
    while (i < ordered.size()) {
      int j = i;
      while (j + 1 < ordered.size() && score.get(ordered.get(j + 1)).equals(score.get(ordered.get(i)))) j++;
      List<String> ids = new ArrayList<>(ordered.subList(i, j + 1));
      int rank = i + 1;
      if (ids.size() == 1) {
        groups.add(new Group(ids, rank, SINGLE, List.of(), null));
      } else if (rank > award.places()) {
        // A tie below the winning places decides nothing.
        groups.add(new Group(ids, rank, TIED, List.of(), null));
      } else {
        groups.addAll(settle(rules, award, in, info, ids, rank, new ArrayList<>()));
      }
      i = j + 1;
    }

    List<Winner> winners = new ArrayList<>();
    boolean pending = groups.stream().anyMatch(g -> PENDING.equals(g.state()) && g.rank() <= award.places());
    if (!pending) {
      for (Group g : groups) {
        if (g.rank() > award.places()) continue;
        int k = 0;
        for (String id : g.entryIds()) {
          winners.add(new Winner(id, g.rank(), JOINT.equals(g.state()) ? k++ : 0, score.get(id)));
          if (!JOINT.equals(g.state())) break;
        }
      }
    }
    return new AwardResult(award.key(), award.label(), award.basis(), award.places(), award.division(),
        pending ? PENDING : DECIDED, score, groups, winners);
  }

  /**
   * Breaks one tied group: the published methods in order, then completed
   * tie-break rounds and approved decisions for exactly these entries; what
   * remains is joint (if allowed) or pending.
   */
  private static List<Group> settle(CompetitionRules rules, CompetitionRules.Award award, Inputs in,
      Map<String, EntryInfo> info, List<String> ids, int rank, List<Step> history) {
    if (ids.size() == 1) {
      return List.of(new Group(ids, rank, history.isEmpty() ? SINGLE : BROKEN, List.copyOf(history), null));
    }
    // The published automatic methods not yet used on this group.
    for (String method : rules.tieBreaks()) {
      if (history.stream().anyMatch(s -> s.method().equals(method))) continue;
      if (method.equals(sameAsBasis(award.basis()))) continue;
      Map<String, Double> values = new LinkedHashMap<>();
      for (String id : ids) values.put(id, precise(value(method, id, in, info)));
      List<Step> next = new ArrayList<>(history);
      next.add(new Step(method, values));
      if (values.values().stream().distinct().count() > 1) {
        return split(rules, award, in, info, ids, rank, values, next, null);
      }
      history = next;
    }
    // A completed round or an approved decision for exactly this group.
    Set<String> set = new TreeSet<>(ids);
    for (Resolution r : in.resolutions()) {
      if (!r.awardKey().equals(award.key()) || r.place() != rank || !new TreeSet<>(r.entryIds()).equals(set)) {
        continue;
      }
      if ("approved".equals(r.status()) && r.winnerEntryId() != null && set.contains(r.winnerEntryId())) {
        Map<String, Double> values = new LinkedHashMap<>();
        for (String id : ids) values.put(id, id.equals(r.winnerEntryId()) ? 1d : 0d);
        List<Step> next = new ArrayList<>(history);
        next.add(new Step("manual_review", values));
        return split(rules, award, in, info, ids, rank, values, next, r.id());
      }
      if ("completed".equals(r.status()) && r.roundScores() != null) {
        Map<String, Double> values = new LinkedHashMap<>();
        for (String id : ids) values.put(id, precise(r.roundScores().getOrDefault(id, 0d)));
        List<Step> next = new ArrayList<>(history);
        next.add(new Step(r.method(), values));
        if (values.values().stream().distinct().count() > 1) {
          return split(rules, award, in, info, ids, rank, values, next, r.id());
        }
        history = next;
      }
    }
    String state = rules.jointWinnersAllowed() ? JOINT : PENDING;
    return List.of(new Group(ids, rank, state, List.copyOf(history), null));
  }

  /** Splits a group by a method's values (higher first) and settles each part. */
  private static List<Group> split(CompetitionRules rules, CompetitionRules.Award award, Inputs in,
      Map<String, EntryInfo> info, List<String> ids, int rank, Map<String, Double> values,
      List<Step> history, String resolutionId) {
    List<String> sorted = new ArrayList<>(ids);
    sorted.sort(Comparator.comparingDouble((String id) -> values.get(id)).reversed().thenComparing(id -> id));
    List<Group> out = new ArrayList<>();
    int i = 0;
    while (i < sorted.size()) {
      int j = i;
      while (j + 1 < sorted.size() && values.get(sorted.get(j + 1)).equals(values.get(sorted.get(i)))) j++;
      List<String> part = new ArrayList<>(sorted.subList(i, j + 1));
      int partRank = rank + i;
      if (part.size() > 1 && partRank > award.places()) {
        out.add(new Group(part, partRank, TIED, List.copyOf(history), resolutionId));
      } else if (part.size() == 1) {
        out.add(new Group(part, partRank, BROKEN, List.copyOf(history), resolutionId));
      } else {
        out.addAll(settle(rules, award, in, info, part, partRank, new ArrayList<>(history)));
      }
      i = j + 1;
    }
    return out;
  }

  /** The method that would only repeat the award's own score (e.g. votes for People's Choice). */
  private static String sameAsBasis(String basis) {
    return switch (basis) {
      case "public" -> "public_votes";
      case "judges" -> "judge_score";
      default -> "";
    };
  }

  private static double value(String method, String id, Inputs in, Map<String, EntryInfo> info) {
    return switch (method) {
      case "judge_score" -> in.judgeAverage().getOrDefault(id, -1d);
      case "public_votes" -> in.votes().getOrDefault(id, 0L);
      case "earliest_submission" -> {
        Instant at = info.get(id).submittedAt();
        // Earlier is better, so the earlier time must be the larger value.
        yield at == null ? -Double.MAX_VALUE : -at.toEpochMilli() / 1000.0;
      }
      default -> {
        if (method.startsWith("criterion_")) {
          String key = method.substring("criterion_".length());
          yield in.criterionAverage().getOrDefault(id, Map.of()).getOrDefault(key, -1d);
        }
        yield 0;
      }
    };
  }

  /** Function form of {@link #precise}, for callers ranking their own lists. */
  public static final Function<Double, Double> PRECISION = ResultsEngine::precise;

  /** Standard competition ranks (1, 1, 3, 4) for scores already sorted best first. */
  public static int[] competitionRanks(List<Double> sortedDesc) {
    int[] ranks = new int[sortedDesc.size()];
    for (int i = 0; i < ranks.length; i++) {
      ranks[i] = i > 0 && precise(sortedDesc.get(i)) == precise(sortedDesc.get(i - 1)) ? ranks[i - 1] : i + 1;
    }
    return ranks;
  }
}
