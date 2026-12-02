package com.fiftythree.challenges.prize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.AuditReviewEntity;
import com.fiftythree.challenges.entity.ChallengeRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.PrizeLedgerEntity;
import com.fiftythree.challenges.entity.PrizePayoutEntity;
import com.fiftythree.challenges.results.ChallengeResultEntity;
import com.fiftythree.challenges.results.ChallengeWinnerEntity;
import com.fiftythree.challenges.results.ResultsService;
import com.fiftythree.challenges.security.CallerResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/** Prizes come only from published winner records; joint winners split; never paid twice. */
class PrizePayoutFromWinnersTest {

  private static final String C = "c1";
  private final PrizePayoutQueryRepository payouts = mock(PrizePayoutQueryRepository.class);
  private final ResultsService results = mock(ResultsService.class);
  private final List<PrizePayoutEntity> existing = new ArrayList<>();
  private final ChallengeResultEntity state = new ChallengeResultEntity();
  private PrizeLedgerController controller;

  @BeforeEach
  void setUp() {
    PrizeLedgerQueryRepository ledgers = mock(PrizeLedgerQueryRepository.class);
    PrizeLedgerEntity ledger = new PrizeLedgerEntity();
    ledger.setId("L1");
    ledger.setPlacings("[{\"placing\":1,\"amount\":1000,\"label\":\"1st Place\"},{\"placing\":2,\"amount\":500}]");
    when(ledgers.findById("L1")).thenReturn(Optional.of(ledger));
    AuditReviewQueryRepository reviews = mock(AuditReviewQueryRepository.class);
    AuditReviewEntity review = new AuditReviewEntity();
    review.setStatus("signed_off");
    when(reviews.findLatestFor(C)).thenReturn(List.of(review));
    when(payouts.findAll()).thenAnswer(i -> existing);
    when(payouts.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    state.setStatus("published");
    state.setResultVersion(1);
    when(results.state(C)).thenReturn(state);
    EntryQueryRepository entries = mock(EntryQueryRepository.class);
    EntryEntity a = new EntryEntity();
    a.setId("a");
    a.setCreatorName("Ann");
    EntryEntity b = new EntryEntity();
    b.setId("b");
    b.setCreatorName("Bob");
    b.setIsMinor(true);
    when(entries.findByChallengeIdOrderByCreatedDateDesc(C)).thenReturn(List.of(a, b));
    controller = new PrizeLedgerController(ledgers, payouts, reviews,
        mock(com.fiftythree.challenges.prize.CombinedResultQueryRepo.class), mock(ChallengeRepository.class),
        mock(CallerResolver.class), new ObjectMapper());
    controller.setResults(results, entries);
  }

  private static ChallengeWinnerEntity winner(String entry, int place, int joint) {
    ChallengeWinnerEntity w = new ChallengeWinnerEntity();
    w.setAwardKey("official");
    w.setEntryId(entry);
    w.setPlace(place);
    w.setJointIndex(joint);
    return w;
  }

  @SuppressWarnings("unchecked")
  private List<PrizePayoutEntity> paid(ResponseEntity<?> r) {
    return (List<PrizePayoutEntity>) ((Map<String, Object>) r.getBody()).get("payouts");
  }

  @Test
  void jointWinnersSplitTheirPlacesPrize() {
    when(results.winnersFor(C, 1)).thenReturn(List.of(winner("a", 1, 0), winner("b", 1, 1)));
    var out = paid(controller.generatePayouts(Map.of("ledger_id", "L1"), C));
    assertEquals(2, out.size(), "2nd place has no winner: the joint 1st took ranks 1 and 2");
    assertEquals(500d, out.get(0).getAmount());
    assertEquals(500d, out.get(1).getAmount());
    // The minor's prize is addressed to their guardian.
    assertEquals("guardian", out.stream().filter(p -> "b".equals(p.getEntryId())).findFirst().orElseThrow().getPayeeType());
  }

  @Test
  void nothingIsPaidUntilTheResultsArePublished() {
    state.setStatus("tie_break_pending");
    assertEquals(409, controller.generatePayouts(Map.of("ledger_id", "L1"), C).getStatusCode().value());
    verify(payouts, never()).saveAll(any());
  }

  @Test
  void payoutsAlreadyInProgressAreNeverRegenerated() {
    when(results.winnersFor(C, 1)).thenReturn(List.of(winner("a", 1, 0)));
    PrizePayoutEntity approved = new PrizePayoutEntity();
    approved.setLedgerId("L1");
    approved.setStatus("approved");
    existing.add(approved);
    assertEquals(409, controller.generatePayouts(Map.of("ledger_id", "L1"), C).getStatusCode().value());
    verify(payouts, never()).deleteByLedgerId(anyString());
  }
}
