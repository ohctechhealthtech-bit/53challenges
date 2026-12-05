package com.fiftythree.challenges.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.judging.local.JudgingExtraRepository;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.payments.StripeClient;
import com.fiftythree.challenges.results.ResultsService;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Funds, exclusions and stages on in-memory data. */
class OperationsTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private final Map<String, ObjectNode> extras = new LinkedHashMap<>();
  private JudgingStore store;
  private ChallengeCatalog catalog;
  private EntryQueryRepository entries;
  private ObjectNode challenge;
  private final Map<String, EntryEntity> entryRows = new HashMap<>();

  @BeforeEach
  void setUp() {
    store = mock(JudgingStore.class);
    when(store.newNode()).thenAnswer(i -> mapper.createObjectNode());
    when(store.extra(anyString(), anyString())).thenAnswer(i ->
        extras.getOrDefault(i.getArgument(0) + "|" + i.getArgument(1), mapper.createObjectNode()).deepCopy());
    org.mockito.Mockito.doAnswer(i -> {
      extras.put(i.getArgument(0) + "|" + i.getArgument(1), ((ObjectNode) i.getArgument(2)).deepCopy());
      return null;
    }).when(store).putExtra(anyString(), anyString(), any(), any());
    org.mockito.Mockito.doAnswer(i -> {
      extras.remove(i.getArgument(0) + "|" + i.getArgument(1));
      return null;
    }).when(store).removeExtra(anyString(), anyString());
    when(store.all(anyString())).thenAnswer(i -> {
      Map<String, ObjectNode> out = new LinkedHashMap<>();
      String prefix = i.getArgument(0) + "|";
      extras.forEach((k, v) -> { if (k.startsWith(prefix)) out.put(k.substring(prefix.length()), v.deepCopy()); });
      return out;
    });
    catalog = mock(ChallengeCatalog.class);
    challenge = mapper.createObjectNode().put("id", "c1").put("title", "T").put("season", "2027")
        .put("status", "draft").put("entry_fee", 10).put("judge_weight", 70).put("public_weight", 30);
    challenge.putArray("age_divisions").add("adults");
    when(catalog.get("c1")).thenAnswer(i -> Optional.of(challenge));
    when(catalog.list(any(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(List.of());
    entries = mock(EntryQueryRepository.class);
    when(entries.findById(anyString())).thenAnswer(i -> Optional.ofNullable(entryRows.get(i.<String>getArgument(0))));
  }

  private FundsService funds() {
    FundsService f = new FundsService(store, catalog, entries);
    return f;
  }

  @Test
  void entryFeesAreSplitBetweenThePoolsByTheSeasonSplit() {
    FundsService f = funds();
    f.update("update_split", Map.of("season", "2027", "sponsorshipPoolPercent", 25), "admin");
    f.recordEntryFee("c1", "e1", 1000, "pi_1"); // $10
    f.recordEntryFee("c1", "e2", 1000, "pi_2");
    Map<String, Object> v = f.view("c1");
    @SuppressWarnings("unchecked")
    Map<String, Object> balances = (Map<String, Object>) v.get("balances");
    assertEquals(5.0, balances.get("sponsorship_pool"));
    assertEquals(15.0, balances.get("competition_fund"));
    // Once money has been split, the split is fixed.
    assertThrows(IllegalArgumentException.class,
        () -> f.update("update_split", Map.of("season", "2027", "sponsorshipPoolPercent", 50), "admin"));
  }

  @Test
  void aDisbursementCannotExceedItsPool() {
    FundsService f = funds();
    f.update("add_contribution", Map.of("season", "2027", "source", "donation", "amount", 100,
        "allocation", "competition_fund"), "admin");
    assertThrows(IllegalArgumentException.class, () -> f.update("record_disbursement", Map.of("season", "2027",
        "pool", "competition_fund", "purpose", "prize_paid", "amount", 150, "recipient", "Ann"), "admin"));
    f.update("record_disbursement", Map.of("season", "2027", "pool", "competition_fund", "purpose", "prize_paid",
        "amount", 60, "recipient", "Ann"), "admin");
    assertEquals(40.0, FundsService.round(f.poolBalance("2027", "competition_fund")));
  }

  @Test
  void aRejectedPaidEntryIsRefundedOnceThroughStripe() throws Exception {
    FundsService f = funds();
    StripeClient stripe = mock(StripeClient.class);
    when(stripe.isConfigured()).thenReturn(true);
    when(stripe.refund(eq("pi_1"), anyString())).thenReturn(mapper.createObjectNode().put("id", "re_1"));
    f.setStripe(stripe);
    EntryEntity e = new EntryEntity();
    e.setId("e1");
    e.setStatus("approved");
    entryRows.put("e1", e);
    f.recordEntryFee("c1", "e1", 1000, "pi_1");
    // Not rejected: no refund.
    assertThrows(IllegalArgumentException.class, () -> f.update("process_refund", Map.of("entryId", "e1"), "admin"));
    e.setStatus("rejected");
    assertEquals(1, ((List<?>) f.view("c1").get("refund_queue")).size());
    f.update("process_refund", Map.of("entryId", "e1"), "admin");
    assertEquals(0, ((List<?>) f.view("c1").get("refund_queue")).size());
    assertThrows(IllegalArgumentException.class, () -> f.update("process_refund", Map.of("entryId", "e1"), "admin"),
        "never twice");
    verify(stripe, org.mockito.Mockito.times(1)).refund(eq("pi_1"), eq("refund-e1"));
  }

  @Test
  void exclusionsBlockAndCanBeRemoved() {
    ExclusionService x = new ExclusionService(mock(JudgingExtraRepository.class), store);
    x.add("Judge@Example.com", "judge", "admin");
    assertTrue(x.isExcluded("judge@example.com"));
    assertEquals("judge", x.reasonFor("judge@example.com"));
    assertThrows(IllegalArgumentException.class, () -> x.add("judge@example.com", "judge", "admin"));
    assertThrows(IllegalArgumentException.class, () -> x.add("other@example.com", "friend", "admin"));
    x.remove(String.valueOf(x.list().get(0).get("id")));
    assertFalse(x.isExcluded("judge@example.com"));
  }

  @Test
  void stagesOnlyMoveForwardInOrder() {
    SeasonService s = new SeasonService(catalog, entries, store, mock(ResultsService.class));
    assertThrows(IllegalArgumentException.class, () -> s.setStage("c1", "voting", "admin"), "draft cannot jump to voting");
    s.setStage("c1", "active", "admin");
    // Sent as an explicit admin move, so an automatic challenge accepts it too.
    verify(catalog).update(eq("c1"), org.mockito.ArgumentMatchers.argThat(d -> "active".equals(d.get("status"))
        && Boolean.TRUE.equals(d.get("status_explicit"))), eq("admin"));
  }

  @Test
  void influenceMustAddUpAndLocksAfterDraft() {
    SeasonService s = new SeasonService(catalog, entries, store, mock(ResultsService.class));
    assertThrows(IllegalArgumentException.class, () -> s.updateInfluence("c1", Map.of("judge_weight", 80), "a"),
        "80 + 30 is not 100");
    assertThrows(IllegalArgumentException.class, () -> s.updateInfluence("c1",
        Map.of("finalist_positions", 12), "a"), "places must add up");
    s.updateInfluence("c1", Map.of("judge_weight", 60, "public_weight", 40), "a");
    verify(catalog).updateSetting(eq("c1"), eq("influence"), any(), eq("a"));
    challenge.put("status", "active");
    assertThrows(IllegalArgumentException.class, () -> s.updateInfluence("c1", Map.of("judge_weight", 70,
        "public_weight", 30), "a"));
  }

  @Test
  void aSeasonPlanHasOneChallengePerCategoryPerStage() {
    SeasonService s = new SeasonService(catalog, entries, store, mock(ResultsService.class));
    var plan = s.planSeason(Map.of("season", "2027", "categories", List.of("art", "music"),
        "state_start", "2027-02-01", "state_end", "2027-03-01", "national_start", "2027-04-01",
        "national_end", "2027-05-01"));
    assertEquals(4, plan.size());
    assertThrows(IllegalArgumentException.class, () -> s.planSeason(Map.of("season", "2027", "categories",
        List.of("art"), "state_start", "2027-03-01", "state_end", "2027-02-01")));
  }

  @Test
  void theScrutineerOnlyAppliesToGrandFinals() {
    SeasonService s = new SeasonService(catalog, entries, store, mock(ResultsService.class));
    assertThrows(IllegalArgumentException.class, () -> s.scrutineer("c1"));
    verify(catalog, never()).updateSetting(anyString(), anyString(), any(), anyString());
  }
}
