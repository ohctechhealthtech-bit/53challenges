package com.fiftythree.challenges.results;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.user.UserRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Published results reach the winner, the judges, the challenge manager and the admins, once each. */
class ResultsAnnouncerTest {

  @Test
  void everyoneWithAStakeHearsOnce() {
    ObjectMapper mapper = new ObjectMapper();
    ObjectNode c = mapper.createObjectNode().put("id", "c1").put("title", "Pet Day").put("created_by", "creator@53.com");
    c.putObject("readiness").putArray("host_emails").add("host@org.com");
    ChallengeCatalog catalog = mock(ChallengeCatalog.class);
    when(catalog.getFull("c1")).thenReturn(Optional.of(c));

    EntryEntity e = new EntryEntity();
    e.setId("e1");
    e.setChallengeId("c1");
    e.setTitle("Rex at the wheel");
    e.setCreatorName("Sam Lee");
    e.setCreatorEmail("Sam@Example.com");
    EntryQueryRepository entries = mock(EntryQueryRepository.class);
    when(entries.findByChallengeIdOrderByCreatedDateDesc("c1")).thenReturn(List.of(e));
    ChallengeWinnerEntity w = new ChallengeWinnerEntity();
    w.setAwardKey("official");
    w.setPlace(1);
    w.setEntryId("e1");
    ChallengeWinnerRepository winners = mock(ChallengeWinnerRepository.class);
    when(winners.findFor("c1", 1)).thenReturn(List.of(w));

    CompetitionAssignmentEntity a = new CompetitionAssignmentEntity();
    a.setJudgeName("Raj Kumar");
    a.setJudgeEmail("raj@example.com");
    JudgingStore judging = mock(JudgingStore.class);
    when(judging.accepted("c1")).thenReturn(List.of(a));
    UserRepository users = mock(UserRepository.class);
    // The host is also an admin here: still one email.
    when(users.findAdminEmails(any())).thenReturn(List.of("admin@53.com", "host@org.com"));
    MailService mail = mock(MailService.class);
    when(mail.trySend(anyString(), anyString(), anyString())).thenReturn(null);

    int sent = new ResultsAnnouncer(mail, users, catalog, winners, entries, judging, "https://53challenges.com")
        .announce("c1", 1);

    assertEquals(5, sent, "winner, judge, host, creator, admin");
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).trySend(eq("sam@example.com"), eq("Congratulations! You're a winner in Pet Day"), body.capture());
    assertTrue(body.getValue().contains("1st place: Rex at the wheel"), body.getValue());
    verify(mail).trySend(eq("raj@example.com"), eq("Results published: Pet Day"), anyString());
    verify(mail).trySend(eq("host@org.com"), eq("Results published: Pet Day"), anyString());
    verify(mail).trySend(eq("creator@53.com"), anyString(), anyString());
    verify(mail).trySend(eq("admin@53.com"), anyString(), anyString());
    verify(mail, never()).trySend(eq("Sam@Example.com"), anyString(), anyString());
  }

  @Test
  void awardsReadNaturally() {
    assertEquals("1st place", ResultsAnnouncer.award("official", 1));
    assertEquals("3rd place", ResultsAnnouncer.award("official", 3));
    assertEquals("People's Choice", ResultsAnnouncer.award("peoples_choice", 1));
  }
}
