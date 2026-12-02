package com.fiftythree.challenges.judging.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.JudgingPanelEntity;
import com.fiftythree.challenges.entity.ScoreEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One challenge's judging, read once: entries, scores, votes, the panel, and
 * the rankings.
 *
 * <p>Ranking, ties and winners are not decided here: that is
 * {@link com.fiftythree.challenges.results.ResultsEngine}, the single place
 * results are calculated.
 */
public final class JudgingRound {

  private final String challengeId;
  private final JudgingPanelEntity panel;
  private final List<EntryEntity> entries;
  private final Map<String, Map<String, ScoreEntity>> scores;
  private final Map<String, Long> votes;
  private final List<CompetitionAssignmentEntity> accepted;
  private final JudgingStore store;
  private final long maxVotes;

  JudgingRound(String challengeId, JudgingPanelEntity panel, List<EntryEntity> entries,
      Map<String, Map<String, ScoreEntity>> scores, Map<String, Long> votes,
      List<CompetitionAssignmentEntity> accepted, JudgingStore store) {
    this.challengeId = challengeId;
    this.panel = panel;
    this.entries = entries;
    this.scores = scores;
    this.votes = votes;
    this.accepted = accepted;
    this.store = store;
    this.maxVotes = entries.stream().mapToLong(e -> votes.getOrDefault(e.getId(), 0L)).max().orElse(0);
  }

  public String challengeId() { return challengeId; }
  public JudgingPanelEntity panel() { return panel; }
  public List<EntryEntity> entries() { return entries; }
  public List<CompetitionAssignmentEntity> accepted() { return accepted; }

  /** Each judge's submitted score for an entry, by judge profile id. */
  public Map<String, ScoreEntity> scoresFor(String entryId) {
    return scores.getOrDefault(entryId, Map.of());
  }

  /** How many of this round's entries a judge has scored. */
  public int scoredBy(String judgeProfileId) {
    int n = 0;
    for (EntryEntity e : entries) {
      if (scoresFor(e.getId()).containsKey(judgeProfileId)) n++;
    }
    return n;
  }

  /** The criteria of one score, and their total out of 100. */
  public Map<String, Double> criteria(ScoreEntity s) {
    Map<String, Double> out = new LinkedHashMap<>();
    try {
      JsonNode n = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
          s.getScores() == null ? "{}" : s.getScores());
      for (String k : JudgingStore.CRITERIA) out.put(k, n.path(k).asDouble(0));
    } catch (Exception e) {
      for (String k : JudgingStore.CRITERIA) out.put(k, 0d);
    }
    return out;
  }

  public double total(ScoreEntity s) {
    return criteria(s).values().stream().mapToDouble(Double::doubleValue).sum();
  }

  /** The judges' average total (0–100), or null when nobody has scored it. */
  public Double judgeAverage(String entryId) {
    Map<String, ScoreEntity> m = scoresFor(entryId);
    if (m.isEmpty()) return null;
    return round(m.values().stream().mapToDouble(this::total).average().orElse(0));
  }

  public long votes(String entryId) {
    return votes.getOrDefault(entryId, 0L);
  }

  /** Votes scaled so the most-voted entry scores 100. */
  public double publicScore(String entryId) {
    return maxVotes == 0 ? 0 : round(100.0 * votes(entryId) / maxVotes);
  }

  public double judgeWeight() {
    return panel.getJudgeWeight() == null ? 70 : panel.getJudgeWeight();
  }

  public double publicWeight() {
    return panel.getPublicWeight() == null ? 30 : panel.getPublicWeight();
  }

  /**
   * The official score: judges and public combined by the challenge's
   * weights. With only one of the two available, that one counts in full, so
   * an unjudged entry is not ranked below entries that did worse.
   */
  public double combined(String entryId) {
    Double j = judgeAverage(entryId);
    boolean hasVotes = maxVotes > 0;
    if (j == null && !hasVotes) return 0;
    if (j == null) return publicScore(entryId);
    if (!hasVotes) return j;
    double total = judgeWeight() + publicWeight();
    double jw = total == 0 ? 0.5 : judgeWeight() / total;
    return round(jw * j + (1 - jw) * publicScore(entryId));
  }

  static double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }
}
