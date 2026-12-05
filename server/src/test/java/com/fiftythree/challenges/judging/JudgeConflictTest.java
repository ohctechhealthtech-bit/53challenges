package com.fiftythree.challenges.judging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.compliance.ComplianceAuditService;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.lifecycle.LifecycleGateService;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.vote.CastVoteController;
import com.fiftythree.challenges.vote.VoteRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/** A judge of a challenge cannot take part in it. */
class JudgeConflictTest {

  private static CompetitionAssignmentEntity assignment(String role, String status) {
    CompetitionAssignmentEntity a = new CompetitionAssignmentEntity();
    a.setCompetitionId("c1");
    a.setJudgeEmail("judge@x.com");
    a.setRole(role);
    a.setStatus(status);
    return a;
  }

  private static JudgeConflictService serviceWith(CompetitionAssignmentEntity... rows) {
    CompetitionAssignmentQueryRepository repo = mock(CompetitionAssignmentQueryRepository.class);
    when(repo.findAllFor(anyString(), anyString())).thenReturn(List.of());
    when(repo.findAllFor("c1", "judge@x.com")).thenReturn(List.of(rows));
    return new JudgeConflictService(repo);
  }

  @Test
  void invitedAcceptedOrActiveJudgesConflict() {
    assertTrue(serviceWith(assignment("judge", "pending")).judges("c1", "judge@x.com"));
    assertTrue(serviceWith(assignment("judge", "accepted")).judges("c1", "Judge@X.com "));
    assertTrue(serviceWith(assignment(null, "active")).judges("c1", "judge@x.com"));
  }

  @Test
  void declinedWithdrawnOrNonJudgeRolesDoNot() {
    assertFalse(serviceWith(assignment("judge", "declined")).judges("c1", "judge@x.com"));
    assertFalse(serviceWith(assignment("judge", "withdrawn")).judges("c1", "judge@x.com"));
    assertFalse(serviceWith(assignment("auditor", "active")).judges("c1", "judge@x.com"));
  }

  @Test
  void onlyTheChallengeTheyJudge() {
    JudgeConflictService s = serviceWith(assignment("judge", "accepted"));
    assertFalse(s.judges("c2", "judge@x.com"));
    assertFalse(s.judges("c1", "someone@x.com"));
    assertFalse(s.judges("c1", null));
  }

  @Test
  void aJudgeCannotVoteInTheirChallenge() {
    VoteRepository votes = mock(VoteRepository.class);
    CallerResolver caller = mock(CallerResolver.class);
    when(caller.email(any())).thenReturn("judge@x.com");
    CastVoteController c = new CastVoteController(votes, mock(EntryQueryRepository.class),
        mock(LifecycleGateService.class), mock(ComplianceAuditService.class),
        mock(ChallengeApiClient.class), caller);
    c.setJudgeConflict(serviceWith(assignment("judge", "accepted")));

    ResponseEntity<?> r = c.handle(Map.of("entry_id", "e1", "challenge_id", "c1", "session_token", "t"));

    assertEquals(403, r.getStatusCode().value());
    assertEquals(JudgeConflictService.MESSAGE, ((Map<?, ?>) r.getBody()).get("error"));
    verify(votes, never()).saveAndFlush(any());
  }
}
