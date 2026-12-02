package com.fiftythree.challenges.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.vote.VoteEntity;
import com.fiftythree.challenges.vote.VoteRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/** Admin entries, approvals and votes, answered from this site's own tables. */
class AdminEntryActionsTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private EntryQueryRepository entries;
  private VoteRepository votes;
  private ChallengeCatalog catalog;
  private AdminEntryActions actions;
  private final List<EntryEntity> rows = new ArrayList<>();

  @BeforeEach
  void setUp() {
    entries = mock(EntryQueryRepository.class);
    votes = mock(VoteRepository.class);
    catalog = mock(ChallengeCatalog.class);
    when(entries.findById(anyString())).thenAnswer(i -> rows.stream()
        .filter(e -> e.getId().equals(i.getArgument(0))).findFirst());
    when(entries.findByStatus("pending")).thenAnswer(i -> rows.stream()
        .filter(e -> "pending".equals(e.getStatus())).toList());
    when(entries.findByChallengeIdOrderByCreatedDateDesc(anyString())).thenAnswer(i -> rows.stream()
        .filter(e -> e.getChallengeId().equals(i.getArgument(0))).toList());
    when(votes.countsByEntry(anyString())).thenReturn(List.of());
    ObjectNode admin = mapper.createObjectNode().put("id", "c-admin").put("content_type", "admin_managed");
    ObjectNode host = mapper.createObjectNode().put("id", "c-host").put("content_type", "host_managed");
    when(catalog.list(any(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(List.of(admin, host));
    when(catalog.get("c-admin")).thenReturn(Optional.of(admin));
    when(catalog.get("c-host")).thenReturn(Optional.of(host));
    actions = new AdminEntryActions(entries, votes, catalog);
    rows.add(entry("e-admin", "c-admin", "adults"));
    rows.add(entry("e-host", "c-host", "adults"));
    rows.add(entry("e-kid", "c-admin", "children"));
  }

  private static EntryEntity entry(String id, String challengeId, String division) {
    EntryEntity e = new EntryEntity();
    e.setId(id);
    e.setChallengeId(challengeId);
    e.setTitle("Entry " + id);
    e.setCreatorEmail("someone@example.com");
    e.setDivision(division);
    e.setStatus("pending");
    return e;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> data(ResponseEntity<?> r) {
    return (Map<String, Object>) ((Map<String, Object>) r.getBody()).get("data");
  }

  @Test
  void theApprovalQueueLeavesHostManagedEntriesToTheirHost() {
    Map<String, Object> d = data(actions.handle("approvals.list", Map.of(), "admin@x.com"));
    List<?> list = (List<?>) d.get("entries");
    assertEquals(2, list.size());
    assertEquals(2, d.get("pending_count"));
    assertEquals(403, actions.handle("approvals.decide",
        Map.of("id", "e-host", "decision", "approve"), "admin@x.com").getStatusCode().value());
  }

  @Test
  void approvingRecordsWhoDecided() {
    ResponseEntity<?> r = actions.handle("approvals.decide",
        Map.of("id", "e-admin", "decision", "approve"), "admin@x.com");
    assertEquals(200, r.getStatusCode().value());
    assertEquals("approved", rows.get(0).getStatus());
    assertEquals("admin@x.com", rows.get(0).getReviewerEmail());
    // Already decided: a second decision is refused.
    assertEquals(409, actions.handle("approvals.decide",
        Map.of("id", "e-admin", "decision", "reject", "reason", "x"), "a").getStatusCode().value());
  }

  @Test
  void aChildsEntryWaitsForTheGuardian() {
    assertEquals(400, actions.handle("entries.update",
        Map.of("entryId", "e-kid", "decision", "approve"), "a").getStatusCode().value());
    assertEquals("pending", rows.get(2).getStatus());
  }

  @Test
  void rejectingNeedsAReasonAndBlockingHidesIt() {
    assertEquals(400, actions.handle("entries.update",
        Map.of("entryId", "e-admin", "decision", "reject"), "a").getStatusCode().value());
    actions.handle("entries.update",
        Map.of("entryId", "e-admin", "decision", "block", "reason", "spam"), "a");
    assertEquals("blocked", rows.get(0).getStatus());
    actions.handle("entries.update", Map.of("entryId", "e-admin", "decision", "unblock"), "a");
    assertEquals("pending", rows.get(0).getStatus());
  }

  @Test
  void blockingAVoteExcludesItAndRecounts() {
    VoteEntity v = new VoteEntity();
    v.setId("v1");
    v.setChallengeId("c-admin");
    v.setEntryId("e-admin");
    when(votes.findById("v1")).thenReturn(Optional.of(v));
    ResponseEntity<?> r = actions.handle("votes.setStatus",
        Map.of("voteId", "v1", "status", "blocked"), "admin@x.com");
    assertEquals(200, r.getStatusCode().value());
    assertEquals(Boolean.TRUE, v.getExcluded());
    assertEquals("admin@x.com", v.getExcludedBy());
    assertEquals(0L, data(r).get("entry_community_votes"));
    actions.handle("votes.setStatus", Map.of("voteId", "v1", "status", "valid"), "a");
    assertEquals(Boolean.FALSE, v.getExcluded());
    assertNull(v.getFlagType());
    verify(votes, never()).delete(any());
  }
}
