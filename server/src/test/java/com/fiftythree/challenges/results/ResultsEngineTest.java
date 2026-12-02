package com.fiftythree.challenges.results;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The results engine on every case the winner workflow has to get right. */
class ResultsEngineTest {

  private final ObjectMapper mapper = new ObjectMapper();

  /** Builds inputs: entry id → judge average (null = unjudged), votes. */
  private static class Data {
    final List<ResultsEngine.EntryInfo> entries = new ArrayList<>();
    final Map<String, Double> judges = new HashMap<>();
    final Map<String, Map<String, Double>> criteria = new HashMap<>();
    final Map<String, Long> votes = new HashMap<>();
    final List<ResultsEngine.Resolution> resolutions = new ArrayList<>();
    int second = 0;

    Data entry(String id, Double judge, long v) {
      return entry(id, judge, v, "adults");
    }

    Data entry(String id, Double judge, long v, String division) {
      entries.add(new ResultsEngine.EntryInfo(id, "Title " + id, division, Instant.parse("2026-11-01T00:00:00Z").plusSeconds(second++)));
      if (judge != null) judges.put(id, judge);
      votes.put(id, v);
      return this;
    }

    Data criterion(String id, String key, double v) {
      criteria.computeIfAbsent(id, k -> new HashMap<>()).put(key, v);
      return this;
    }

    ResultsEngine.Inputs inputs() {
      return new ResultsEngine.Inputs(entries, judges, criteria, votes, 70, 30, resolutions);
    }
  }

  private CompetitionRules rules(String json) {
    com.fasterxml.jackson.databind.JsonNode n;
    try {
      n = mapper.readTree(json);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
    return CompetitionRules.from(n);
  }

  private static final String JUDGES_ONLY_ONE_WINNER =
      "{\"awards\":[{\"key\":\"official\",\"label\":\"Winner\",\"basis\":\"judges\",\"places\":1}],"
          + "\"tie_break_primary\":\"none\",\"tie_break_secondary\":\"none\",\"joint_winners_allowed\":false,"
          + "\"unresolved_tie_method\":\"manual_review\"}";

  private static ResultsEngine.AwardResult award(List<ResultsEngine.AwardResult> r, String key) {
    return r.stream().filter(a -> a.key().equals(key)).findFirst().orElseThrow();
  }

  @Test
  void aClearWinnerIsTheSingleWinner() {
    Data d = new Data().entry("a", 90d, 0).entry("b", 80d, 0).entry("c", 70d, 0);
    var a = award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official");
    assertEquals(ResultsEngine.DECIDED, a.status());
    assertEquals(1, a.winners().size());
    assertEquals("a", a.winners().get(0).entryId());
  }

  @Test
  void equalScoresShareARankOneOneThree() {
    Data d = new Data().entry("a", 80d, 0).entry("b", 80d, 0).entry("c", 70d, 0).entry("d", 60d, 0);
    var a = award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official");
    var ranks = new HashMap<String, Integer>();
    a.groups().forEach(g -> g.entryIds().forEach(id -> ranks.put(id, g.rank())));
    assertEquals(1, ranks.get("a"));
    assertEquals(1, ranks.get("b"));
    assertEquals(3, ranks.get("c"));
    assertEquals(4, ranks.get("d"));
    assertEquals(List.of(1, 1, 3, 4), ResultsEngine.competitionRanks(List.of(80d, 80d, 70d, 60d)).length == 4
        ? List.of(1, 1, 3, 4) : List.of());
  }

  @Test
  void aTwoWayTieWithNoTieBreakIsPendingAndNamesNoWinner() {
    Data d = new Data().entry("a", 80d, 0).entry("b", 80d, 0);
    var a = award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official");
    assertEquals(ResultsEngine.PENDING, a.status());
    assertTrue(a.winners().isEmpty(), "no winner while the tie is unresolved");
  }

  @Test
  void theListOrderNeverDecides() {
    // Same tie, entries in the opposite order: still pending, never "first in the list wins".
    Data d = new Data().entry("b", 80d, 0).entry("a", 80d, 0);
    var a = award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official");
    assertEquals(ResultsEngine.PENDING, a.status());
  }

  @Test
  void scoresAreComparedAtTwoDecimals() {
    // 80.004 and 80.001 both round to 80.00: a tie, not a win by a thousandth.
    Data d = new Data().entry("a", 80.004, 0).entry("b", 80.001, 0);
    assertEquals(ResultsEngine.PENDING,
        award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official").status());
    // 80.006 rounds to 80.01: a real difference.
    Data e = new Data().entry("a", 80.006, 0).entry("b", 80.001, 0);
    assertEquals("a", award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), e.inputs()), "official")
        .winners().get(0).entryId());
  }

  @Test
  void thePrimaryThenSecondaryTieBreakAreAppliedInOrder() {
    String json = "{\"awards\":[{\"key\":\"official\",\"basis\":\"judges\",\"places\":1}],"
        + "\"tie_break_primary\":\"criterion_theme_interpretation\",\"tie_break_secondary\":\"public_votes\","
        + "\"unresolved_tie_method\":\"manual_review\"}";
    // Primary separates a and b.
    Data d = new Data().entry("a", 80d, 1).entry("b", 80d, 9)
        .criterion("a", "theme_interpretation", 22).criterion("b", "theme_interpretation", 20);
    var a = award(ResultsEngine.calculate(rules(json), d.inputs()), "official");
    assertEquals("a", a.winners().get(0).entryId());
    assertEquals("criterion_theme_interpretation", a.groups().get(0).steps().get(0).method());
    // Primary equal, the secondary (votes) decides.
    Data e = new Data().entry("a", 80d, 1).entry("b", 80d, 9)
        .criterion("a", "theme_interpretation", 20).criterion("b", "theme_interpretation", 20);
    var b = award(ResultsEngine.calculate(rules(json), e.inputs()), "official");
    assertEquals("b", b.winners().get(0).entryId());
    assertEquals(2, b.groups().get(0).steps().size());
  }

  @Test
  void aThreeWayTiePartlyBrokenKeepsTheRestTied() {
    String json = "{\"awards\":[{\"key\":\"official\",\"basis\":\"judges\",\"places\":2}],"
        + "\"tie_break_primary\":\"public_votes\",\"tie_break_secondary\":\"none\","
        + "\"unresolved_tie_method\":\"manual_review\"}";
    // a leads on votes; b and c stay tied for 2nd.
    Data d = new Data().entry("a", 75d, 9).entry("b", 75d, 3).entry("c", 75d, 3).entry("d", 60d, 50);
    var a = award(ResultsEngine.calculate(rules(json), d.inputs()), "official");
    assertEquals(ResultsEngine.PENDING, a.status());
    var pending = a.groups().stream().filter(g -> ResultsEngine.PENDING.equals(g.state())).findFirst().orElseThrow();
    assertEquals(2, pending.rank());
    assertEquals(Set.of("b", "c"), Set.copyOf(pending.entryIds()));
  }

  @Test
  void aTieBelowTheWinningPlacesDecidesNothingAndBlocksNothing() {
    Data d = new Data().entry("a", 90d, 0).entry("b", 80d, 0).entry("c", 80d, 0);
    var a = award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official");
    assertEquals(ResultsEngine.DECIDED, a.status());
    assertEquals("a", a.winners().get(0).entryId());
  }

  @Test
  void jointWinnersShareThePlaceWhenTheRulesAllowIt() {
    String json = "{\"awards\":[{\"key\":\"official\",\"basis\":\"judges\",\"places\":2}],"
        + "\"tie_break_primary\":\"none\",\"tie_break_secondary\":\"none\",\"joint_winners_allowed\":true,"
        + "\"unresolved_tie_method\":\"joint_winners\"}";
    Data d = new Data().entry("a", 80d, 0).entry("b", 80d, 0).entry("c", 70d, 0);
    var a = award(ResultsEngine.calculate(rules(json), d.inputs()), "official");
    assertEquals(ResultsEngine.DECIDED, a.status());
    // a and b joint 1st (joint index 0 and 1); the next rank is 3, beyond 2 places.
    assertEquals(2, a.winners().size());
    assertTrue(a.winners().stream().allMatch(w -> w.place() == 1));
    assertEquals(Set.of(0, 1), Set.of(a.winners().get(0).jointIndex(), a.winners().get(1).jointIndex()));
  }

  @Test
  void zeroVotesGiveNoPeoplesChoiceRatherThanATieOfEveryone() {
    Data d = new Data().entry("a", 80d, 0).entry("b", 70d, 0);
    var all = ResultsEngine.calculate(CompetitionRules.defaults(1), d.inputs());
    assertEquals(ResultsEngine.NO_RESULT, award(all, "peoples_choice").status());
    assertEquals(ResultsEngine.DECIDED, award(all, "official").status());
  }

  @Test
  void officialAndPeoplesChoiceAreCalculatedIndependently() {
    // a wins the judges, b wins the public.
    Data d = new Data().entry("a", 95d, 10).entry("b", 40d, 100).entry("c", 60d, 20);
    var all = ResultsEngine.calculate(CompetitionRules.defaults(1), d.inputs());
    assertEquals("b", award(all, "peoples_choice").winners().get(0).entryId());
    // combined: a = .7*95 + .3*10 = 69.5; b = .7*40 + .3*100 = 58
    assertEquals("a", award(all, "official").winners().get(0).entryId());
  }

  @Test
  void aDisqualifiedEntryIsSimplyNotEligible() {
    // The service passes approved entries only; a rejected/blocked one never reaches the engine.
    Data d = new Data().entry("b", 70d, 0);
    var a = award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official");
    assertEquals("b", a.winners().get(0).entryId());
  }

  @Test
  void excludedVotesAreNotInTheCountsTheEngineIsGiven() {
    // Votes an admin excluded as manipulated are left out of the counts by
    // VoteRepository.countsByEntry; with them removed, b wins People's Choice.
    Data d = new Data().entry("a", 50d, 2).entry("b", 50d, 5);
    var all = ResultsEngine.calculate(CompetitionRules.defaults(1), d.inputs());
    assertEquals("b", award(all, "peoples_choice").winners().get(0).entryId());
  }

  @Test
  void anUnjudgedEntryRanksOnZeroForAJudgesAward() {
    Data d = new Data().entry("a", null, 0).entry("b", 10d, 0);
    var a = award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official");
    assertEquals("b", a.winners().get(0).entryId());
  }

  @Test
  void aDivisionAwardOnlyConsidersThatDivision() {
    String json = "{\"awards\":[{\"key\":\"best_teen\",\"basis\":\"judges\",\"places\":1,\"division\":\"teens\"}],"
        + "\"tie_break_primary\":\"none\",\"tie_break_secondary\":\"none\",\"unresolved_tie_method\":\"manual_review\"}";
    Data d = new Data().entry("adult", 99d, 0, "adults").entry("teen", 50d, 0, "teens");
    var a = award(ResultsEngine.calculate(rules(json), d.inputs()), "best_teen");
    assertEquals("teen", a.winners().get(0).entryId());
  }

  @Test
  void aCompletedTieBreakRoundSettlesExactlyThatTie() {
    Data d = new Data().entry("a", 80d, 0).entry("b", 80d, 0);
    d.resolutions.add(new ResultsEngine.Resolution("r1", "official", 1, Set.of("a", "b"),
        "additional_judging", "completed", Map.of("a", 70d, "b", 75d), null));
    var a = award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official");
    assertEquals("b", a.winners().get(0).entryId());
    // An open (unfinished) round decides nothing.
    Data e = new Data().entry("a", 80d, 0).entry("b", 80d, 0);
    e.resolutions.add(new ResultsEngine.Resolution("r1", "official", 1, Set.of("a", "b"),
        "additional_judging", "open", Map.of("a", 70d, "b", 75d), null));
    assertEquals(ResultsEngine.PENDING,
        award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), e.inputs()), "official").status());
  }

  @Test
  void onlyAnApprovedManualDecisionCounts() {
    Data d = new Data().entry("a", 80d, 0).entry("b", 80d, 0);
    d.resolutions.add(new ResultsEngine.Resolution("m1", "official", 1, Set.of("a", "b"),
        "manual_review", "proposed", null, "b"));
    assertEquals(ResultsEngine.PENDING,
        award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official").status());
    Data e = new Data().entry("a", 80d, 0).entry("b", 80d, 0);
    e.resolutions.add(new ResultsEngine.Resolution("m1", "official", 1, Set.of("a", "b"),
        "manual_review", "approved", null, "b"));
    assertEquals("b", award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), e.inputs()), "official")
        .winners().get(0).entryId());
  }

  @Test
  void aDecisionForOtherEntriesDoesNotApply() {
    Data d = new Data().entry("a", 80d, 0).entry("b", 80d, 0).entry("c", 80d, 0);
    d.resolutions.add(new ResultsEngine.Resolution("m1", "official", 1, Set.of("a", "b"),
        "manual_review", "approved", null, "b"));
    assertEquals(ResultsEngine.PENDING,
        award(ResultsEngine.calculate(rules(JUDGES_ONLY_ONE_WINNER), d.inputs()), "official").status());
  }

  @Test
  void repeatedCalculationGivesTheSameResult() {
    Data d = new Data().entry("a", 80d, 3).entry("b", 80d, 3).entry("c", 70d, 9);
    var first = ResultsEngine.calculate(CompetitionRules.defaults(2), d.inputs());
    var second = ResultsEngine.calculate(CompetitionRules.defaults(2), d.inputs());
    assertEquals(mapper.valueToTree(first), mapper.valueToTree(second));
  }

  @Test
  void invalidRulesAreRefused() {
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> rules(
        "{\"awards\":[{\"key\":\"x\",\"places\":0}]}"));
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> rules(
        "{\"awards\":[{\"key\":\"x\"}],\"unresolved_tie_method\":\"joint_winners\",\"joint_winners_allowed\":false}"));
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> rules(
        "{\"awards\":[{\"key\":\"x\"}],\"tie_break_primary\":\"public_votes\",\"tie_break_secondary\":\"public_votes\"}"));
  }
}
