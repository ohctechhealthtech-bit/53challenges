package com.fiftythree.challenges.host;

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
import com.fiftythree.challenges.admin.JudgeRepo;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.CompetitionAssignmentRepository;
import com.fiftythree.challenges.entity.JudgeProfileEntity;
import com.fiftythree.challenges.entity.JudgingPanelRepository;
import com.fiftythree.challenges.entity.ScoreRepository;
import com.fiftythree.challenges.judging.local.JudgingExtraEntity;
import com.fiftythree.challenges.judging.local.JudgingExtraRepository;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.support.InMemoryDocs;
import com.fiftythree.challenges.vote.VoteRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** A host's own judges are emailed a join link, and become judges by joining. */
class HostJudgeNominationsTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private final List<JudgeProfileEntity> people = new ArrayList<>();
  private final Map<JudgingExtraEntity.Key, JudgingExtraEntity> extraRows = new HashMap<>();
  private JudgingStore store;
  private HostRequestStore requests;
  private MailService mail;
  private HostJudgeNominations nominations;
  private String requestId;

  @BeforeEach
  void setUp() {
    JudgeRepo judges = mock(JudgeRepo.class);
    when(judges.findByEmail(anyString(), any())).thenAnswer(i ->
        people.stream().filter(p -> i.getArgument(0).equals(p.getEmail())).toList());
    when(judges.findById(anyString())).thenAnswer(i ->
        people.stream().filter(p -> i.getArgument(0).equals(p.getId())).findFirst());
    when(judges.save(any())).thenAnswer(i -> {
      JudgeProfileEntity p = i.getArgument(0);
      if (!people.contains(p)) people.add(p);
      return p;
    });
    JudgingExtraRepository extras = mock(JudgingExtraRepository.class);
    when(extras.findById(any())).thenAnswer(i -> {
      return Optional.ofNullable(extraRows.get(i.<JudgingExtraEntity.Key>getArgument(0)));
    });
    when(extras.save(any())).thenAnswer(i -> {
      JudgingExtraEntity e = i.getArgument(0);
      extraRows.put(new JudgingExtraEntity.Key(e.getKind(), e.getItemId()), e);
      return e;
    });
    store = new JudgingStore(judges, mock(CompetitionAssignmentRepository.class), mock(JudgingPanelRepository.class),
        mock(ScoreRepository.class), extras, mock(EntryQueryRepository.class), mock(VoteRepository.class),
        mock(ChallengeCatalog.class), mapper);
    // Raj is already a judge; Jo is new.
    store.upsertJudge("Raj Kumar", "raj@example.com", "state", List.of("photography"), true, "admin");

    mail = mock(MailService.class);
    when(mail.trySend(anyString(), anyString(), anyString())).thenReturn(null);
    requests = new HostRequestStore(InMemoryDocs.create());
    nominations = new HostJudgeNominations(store, requests, mail, "https://53challenges.com/");
    ObjectNode r = requests.create("proposals", Map.of("working_title", "Big Photo", "contact_email", "host@org.com"),
        true, "host@org.com");
    r.set("answers", mapper.valueToTree(Map.of("organisation_name", "Org Ltd", "host_judges", List.of(
        Map.of("name", "Jo Smith", "email", "Jo@Judge.com"), Map.of("name", "Raj Kumar", "email", "raj@example.com")))));
    requests.save(r, "host@org.com");
    requestId = r.path("id").asText();
  }

  private Map<String, String> statusByEmail() {
    Map<String, String> out = new LinkedHashMap<>();
    for (var m : nominations.status(requests.get(requestId).orElseThrow())) {
      out.put((String) m.get("email"), (String) m.get("status"));
    }
    return out;
  }

  @Test
  void sendingTheRequestEmailsEachJudgeOnce() {
    assertEquals(2, nominations.invite(requestId, false, "host@org.com"));

    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).trySend(eq("jo@judge.com"), eq("You're invited to join as a judge: Big Photo"), body.capture());
    assertTrue(body.getValue().contains("Org Ltd has asked for you to judge their challenge, Big Photo"), body.getValue());
    assertTrue(body.getValue().contains("https://53challenges.com/become-a-judge?nominated=1&email=jo%40judge.com"),
        body.getValue());
    verify(mail).trySend(eq("raj@example.com"), eq("You've been asked to judge: Big Photo"), anyString());
    // Jo is on the register but not a judge until she joins.
    assertEquals("inactive", store.judgeByEmail("jo@judge.com").orElseThrow().getStatus());
    assertEquals(Map.of("jo@judge.com", "waiting", "raj@example.com", "joined"), statusByEmail());

    // Sending again (e.g. a resubmit) does not email anyone twice.
    assertEquals(0, nominations.invite(requestId, false, "host@org.com"));
    // A resend reaches only the judge who hasn't joined.
    assertEquals(1, nominations.invite(requestId, true, "admin"));
  }

  @Test
  void aNominatedJudgeWhoFillsInTheFormIsAJudgeStraightAway() {
    nominations.invite(requestId, false, "host@org.com");

    Map<String, Object> form = new HashMap<>(Map.of("full_name", "Jo Smith", "categories", List.of("photography"),
        "consent_policies", true, "experience", "Ten years of photography"));
    var result = store.submitApplication(form, "jo@judge.com");

    assertEquals(Boolean.TRUE, result.get("joined"));
    JudgeProfileEntity jo = store.judgeByEmail("jo@judge.com").orElseThrow();
    assertEquals("active", jo.getStatus());
    assertEquals(1, people.stream().filter(p -> "jo@judge.com".equals(p.getEmail())).count(), "no second entry");
    assertEquals("joined", statusByEmail().get("jo@judge.com"));
  }

  @Test
  void anyoneElseStillAppliesForReview() {
    Map<String, Object> form = new HashMap<>(Map.of("full_name", "Sam Lee", "categories", List.of("music"),
        "consent_policies", true));
    var result = store.submitApplication(form, "sam@example.com");

    assertEquals(Boolean.FALSE, result.get("joined"));
    assertEquals("applicant", people.stream().filter(p -> "sam@example.com".equals(p.getEmail()))
        .findFirst().orElseThrow().getStatus());
    verify(mail, never()).trySend(eq("sam@example.com"), anyString(), anyString());
  }
}
