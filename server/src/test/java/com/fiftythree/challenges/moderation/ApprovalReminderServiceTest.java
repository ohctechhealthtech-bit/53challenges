package com.fiftythree.challenges.moderation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.user.UserEntity;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Reminders go to the right reviewer: straight away, then at most every 12 hours. */
class ApprovalReminderServiceTest {

  private static final Instant T0 = Instant.parse("2026-11-20T00:00:00Z");

  private final ObjectMapper mapper = new ObjectMapper();
  private final ModerationRouting routing = mock(ModerationRouting.class);
  private final ApprovalReminderRepository repo = mock(ApprovalReminderRepository.class);
  private final MailService mail = mock(MailService.class);
  private final Map<String, ApprovalReminderEntity> rows = new HashMap<>();
  private ArrayNode entries;

  @BeforeEach
  void setUp() {
    entries = mapper.createArrayNode();
    ObjectNode queue = mapper.createObjectNode();
    queue.set("entries", entries);
    when(routing.delegate(true)).thenReturn(new ModerationRouting.Delegate("delegate@53.com", queue));
    UserEntity admin = new UserEntity();
    admin.setEmail("admin@53.com");
    admin.setRole("admin");
    when(routing.adminUsers()).thenReturn(List.of(admin));
    when(routing.route(any())).thenAnswer(i -> {
      com.fasterxml.jackson.databind.JsonNode e = i.getArgument(0);
      return "host".equals(e.path("kind").asText())
          ? new ModerationRouting.Route(ModerationRouting.HOST_MANAGED, "host@example.com")
          : new ModerationRouting.Route(ModerationRouting.ADMIN_MANAGED, null);
    });
    when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(rows.get((String) i.getArgument(0))));
    when(repo.save(any())).thenAnswer(i -> {
      ApprovalReminderEntity r = i.getArgument(0);
      rows.put(r.getRecipientEmail(), r);
      return r;
    });
    when(repo.findAll()).thenAnswer(i -> List.copyOf(rows.values()));
    org.mockito.Mockito.doAnswer(i -> rows.remove(((ApprovalReminderEntity) i.getArgument(0)).getRecipientEmail()))
        .when(repo).delete(any());
    when(mail.send(anyString(), anyString(), anyString())).thenReturn(true);
  }

  private ApprovalReminderService at(Instant t) {
    return new ApprovalReminderService(routing, repo, mail, "https://53challenges.com", true, Clock.fixed(t, ZoneOffset.UTC));
  }

  private void add(String kind, String title) {
    entries.add(mapper.createObjectNode().put("kind", kind).put("title", title).put("challenge_title", "Sing as Kind"));
  }

  @Test
  void adminManagedEntriesRemindTheAdminsAndHostOnesTheHost() {
    add("admin", "Song A");
    add("host", "Song B");

    at(T0).run();

    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).send(eq("admin@53.com"), eq("1 entry is waiting for your approval"), body.capture());
    assertTrue(body.getValue().contains("Song A") && body.getValue().contains("/dashboard?tab=approvals"));
    verify(mail).send(eq("host@example.com"), anyString(), org.mockito.ArgumentMatchers.contains("/host-dashboard"));
  }

  @Test
  void aReviewerHearsAtMostOnceEvery12Hours() {
    add("admin", "Song A");

    at(T0).run();
    at(T0.plus(Duration.ofHours(6))).run();
    verify(mail, times(1)).send(eq("admin@53.com"), anyString(), anyString());

    at(T0.plus(Duration.ofHours(12))).run();
    verify(mail, times(2)).send(eq("admin@53.com"), anyString(), anyString());
  }

  @Test
  void anEmptiedQueueClearsTheRecordSoTheNextEntryRemindsAtOnce() {
    add("admin", "Song A");
    at(T0).run();
    entries.removeAll();
    at(T0.plus(Duration.ofHours(1))).run();
    assertTrue(rows.isEmpty());

    add("admin", "Song C");
    at(T0.plus(Duration.ofHours(2))).run();
    verify(mail, times(2)).send(eq("admin@53.com"), anyString(), anyString());
  }

  @Test
  void nothingWaitingSendsNothing() {
    assertEquals(0, at(T0).run());
    verify(mail, never()).send(anyString(), anyString(), anyString());
  }
}
