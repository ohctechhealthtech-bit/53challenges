package com.fiftythree.challenges.misc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fiftythree.challenges.entity.AgeAttestationEntity;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** The one under-16 rule, shared by Create account and the entry form. */
class AgeAttestationServiceTest {

  private final AgeAttestationQueryRepository repository = mock(AgeAttestationQueryRepository.class);
  private final AgeAttestationService service = new AgeAttestationService(repository);

  private static String yearsAgo(int years) {
    return LocalDate.now(ZoneOffset.UTC).minusYears(years).minusDays(1).toString();
  }

  @Test
  void anAdultIsRecordedAsConfirmed() {
    AgeAttestationService.Result r = service.record("a@b.com", yearsAgo(20));
    assertEquals(20, r.age());
    assertFalse(r.blocked());
    ArgumentCaptor<AgeAttestationEntity> row = ArgumentCaptor.forClass(AgeAttestationEntity.class);
    verify(repository).save(row.capture());
    assertEquals("confirmed", row.getValue().getStatus());
  }

  @Test
  void underSixteenIsBlockedAndTheRefusalIsStillOnRecord() {
    AgeAttestationService.Result r = service.record("kid@b.com", yearsAgo(14));
    assertTrue(r.blocked());
    ArgumentCaptor<AgeAttestationEntity> row = ArgumentCaptor.forClass(AgeAttestationEntity.class);
    verify(repository).save(row.capture());
    assertEquals("blocked_underage", row.getValue().getStatus());
  }

  @Test
  void anImpossibleOrMissingDateRecordsNothing() {
    assertTrue(service.record("a@b.com", "2010-02-30").invalid());
    assertTrue(service.record("a@b.com", "").invalid());
    verify(repository, never()).save(any());
  }
}
