package com.fiftythree.challenges.judging.local;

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
import com.fiftythree.challenges.admin.JudgeRepo;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.entity.CompetitionAssignmentRepository;
import com.fiftythree.challenges.entity.JudgingPanelRepository;
import com.fiftythree.challenges.entity.ScoreRepository;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.vote.VoteRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** A judge is emailed when invited, and an admin can resend a pending invitation. */
class JudgeInviteEmailTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private MailService mail;
  private CompetitionAssignmentRepository assignments;
  private JudgingExtraRepository extras;
  private ChallengeCatalog catalog;
  private JudgingStore store;
  private CompetitionAssignmentEntity invite;

  @BeforeEach
  void setUp() {
    mail = mock(MailService.class);
    assignments = mock(CompetitionAssignmentRepository.class);
    extras = mock(JudgingExtraRepository.class);
    catalog = mock(ChallengeCatalog.class);
    store = new JudgingStore(mock(JudgeRepo.class), assignments, mock(JudgingPanelRepository.class),
        mock(ScoreRepository.class), extras, mock(EntryQueryRepository.class), mock(VoteRepository.class),
        catalog, mapper);
    store.setInviteMailer(new JudgeInviteMailer(mail, "https://53challenges.com/"));

    ObjectNode c = mapper.createObjectNode()
        .put("id", "c1").put("title", "Pet Day").put("category", "open-experimental").put("stage", "state")
        .put("voting_ends_at", "2026-12-20T07:00:00Z").put("time_zone", "Australia/Perth");
    when(catalog.get("c1")).thenReturn(Optional.of(c));
    when(extras.findById(any())).thenReturn(Optional.empty());

    invite = new CompetitionAssignmentEntity();
    invite.setId("a1");
    invite.setCompetitionId("c1");
    invite.setCompetitionTitle("Pet Day");
    invite.setJudgeName("Raj Kumar");
    invite.setJudgeEmail("raj@example.com");
    invite.setStatus("pending");
    when(assignments.findById("a1")).thenReturn(Optional.of(invite));
  }

  @Test
  void theEmailNamesTheChallengeLinksToTheControlRoomAndShowsLocalTime() {
    when(mail.trySend(anyString(), anyString(), anyString())).thenReturn(null);

    assertTrue(store.resendInvite("a1", "admin@53challenges.com"));

    ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).trySend(eq("raj@example.com"), subject.capture(), body.capture());
    assertEquals("You're invited to judge: Pet Day", subject.getValue());
    String text = body.getValue();
    assertTrue(text.startsWith("Hi Raj,"), text);
    assertTrue(text.contains("https://53challenges.com/judge\n"), "links to the control room on its own line (a button)");
    assertTrue(text.contains("Category: Open experimental"), text);
    // 07:00 UTC on 20 Dec is 3:00 pm in Perth (no daylight saving there).
    assertTrue(text.contains("Public voting closes: Sunday 20 December 2026, 3:00 pm"), text);
    assertTrue(text.contains("conflict of interest"), text);
  }

  @Test
  void aFailedSendIsRecordedNotThrown() {
    when(mail.trySend(anyString(), anyString(), anyString())).thenReturn("Mailbox unavailable");

    assertFalse(store.resendInvite("a1", "admin@53challenges.com"));

    ArgumentCaptor<JudgingExtraEntity> saved = ArgumentCaptor.forClass(JudgingExtraEntity.class);
    verify(extras).save(saved.capture());
    assertTrue(saved.getValue().getContent().contains("Mailbox unavailable"));
    assertFalse(saved.getValue().getContent().contains("invite_emailed_at"));
  }

  @Test
  void aReplacedJudgeIsToldTheInvitationWasWithdrawn() {
    when(mail.trySend(anyString(), anyString(), anyString())).thenReturn(null);

    store.withdraw("a1", "Replaced by an admin before accepting.", "admin@53challenges.com");

    assertEquals("cancelled", invite.getStatus());
    ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).trySend(eq("raj@example.com"), subject.capture(), body.capture());
    assertEquals("Judging invitation withdrawn: Pet Day", subject.getValue());
    assertTrue(body.getValue().startsWith("Hi Raj,\n\n"), body.getValue());
  }

  @Test
  void anAlreadyClosedInvitationSendsNoWithdrawalEmail() {
    invite.setStatus("declined");
    store.withdraw("a1", "", "admin@53challenges.com");
    verify(mail, never()).trySend(anyString(), anyString(), anyString());
  }

  @Test
  void anAnsweredInvitationIsNotResent() {
    invite.setStatus("accepted");
    assertThrows(IllegalArgumentException.class, () -> store.resendInvite("a1", "admin@53challenges.com"));
    verify(mail, never()).trySend(anyString(), anyString(), anyString());
  }
}
