package com.fiftythree.challenges.vote;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.VoteAuditLogEntity;
import com.fiftythree.challenges.entity.VoteAuditLogRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Vote decisions are made on the server, audited, and keep the entry's counter true (spec scenario 5). */
class VoteIntegrityServiceTest {

  private final List<VoteEntity> rows = new ArrayList<>();
  private final List<VoteAuditLogEntity> audit = new ArrayList<>();
  private final EntryEntity entry = new EntryEntity();
  private VoteIntegrityService svc;

  @BeforeEach
  void setUp() {
    VoteRepository votes = mock(VoteRepository.class);
    when(votes.findByChallengeId("c1")).thenReturn(rows);
    when(votes.findById(anyString())).thenAnswer(i -> rows.stream().filter(v -> v.getId().equals(i.getArgument(0))).findFirst());
    when(votes.countValidForEntry("e1")).thenAnswer(i -> rows.stream().filter(v -> !Boolean.TRUE.equals(v.getExcluded())).count());
    when(votes.countsByEntry("c1")).thenAnswer(i -> List.<Object[]>of(new Object[] {"e1",
        rows.stream().filter(v -> !Boolean.TRUE.equals(v.getExcluded())).count()}));
    VoteAuditLogRepository log = mock(VoteAuditLogRepository.class);
    when(log.save(any())).thenAnswer(i -> { audit.add(i.getArgument(0)); return i.getArgument(0); });
    when(log.saveAll(any())).thenAnswer(i -> { ((Iterable<VoteAuditLogEntity>) i.getArgument(0)).forEach(audit::add); return null; });
    EntryQueryRepository entries = mock(EntryQueryRepository.class);
    entry.setId("e1");
    entry.setVoteCount(0d);
    when(entries.findById("e1")).thenReturn(Optional.of(entry));
    when(entries.findByChallengeIdOrderByCreatedDateDesc("c1")).thenReturn(List.of(entry));
    svc = new VoteIntegrityService(votes, log, entries);
  }

  private VoteEntity vote(String id, String email, Instant at) {
    VoteEntity v = new VoteEntity();
    v.setId(id);
    v.setEntryId("e1");
    v.setChallengeId("c1");
    v.setUserEmail(email);
    v.setCreatedDate(at);
    v.setExcluded(false);
    rows.add(v);
    return v;
  }

  @Test
  void duplicateInboxesAreFlaggedAsAwaitingReviewAndTheCounterIsRecounted() {
    Instant t = Instant.parse("2027-03-01T00:00:00Z");
    vote("1", "a.b@gmail.com", t);
    vote("2", "ab+x@gmail.com", t.plusSeconds(7200));
    vote("3", "someone@else.au", t.plusSeconds(9000));
    VoteIntegrityService.ScanResult r = svc.scan("c1");
    assertEquals(2, r.duplicates());
    assertTrue(VoteIntegrityService.awaitingReview(rows.get(0)));
    assertEquals(1d, entry.getVoteCount());
    assertEquals(2, audit.size());
  }

  @Test
  void anAdminRestoreClearsTheExclusionEntirelyAndIsAudited() {
    VoteEntity v = vote("1", "a@x.au", Instant.now());
    svc.exclude("1", "Bought votes, reported by host", "admin@x.au");
    assertTrue(v.getExcluded());
    assertEquals(0d, entry.getVoteCount());
    svc.restore("1", "Checked with the voter: genuine", "admin2@x.au");
    assertFalse(v.getExcluded());
    assertNull(v.getExcludedAt(), "a restored vote keeps no trace of the exclusion on the vote itself");
    assertNull(v.getExcludedBy());
    assertEquals(1d, entry.getVoteCount());
    assertEquals(List.of("manual_exclude", "restore"), audit.stream().map(VoteAuditLogEntity::getAction).toList());
    assertEquals("admin2@x.au", audit.get(1).getActor());
  }

  @Test
  void confirmingAnAutomaticExclusionEndsItsReview() {
    VoteEntity v = vote("1", "a@x.au", Instant.now());
    v.setExcluded(true);
    v.setExcludedBy("system");
    assertTrue(VoteIntegrityService.awaitingReview(v));
    svc.confirm("1", "admin@x.au");
    assertFalse(VoteIntegrityService.awaitingReview(v));
    assertTrue(v.getExcluded());
  }

  @Test
  void aDecisionWithoutAReasonIsRefused() {
    vote("1", "a@x.au", Instant.now());
    assertThrows(IllegalArgumentException.class, () -> svc.exclude("1", "", "admin@x.au"));
    assertThrows(IllegalArgumentException.class, () -> svc.restore("1", " ", "admin@x.au"));
  }
}
