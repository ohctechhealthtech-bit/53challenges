package com.fiftythree.challenges.signoff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.entity.ChallengeRepository;
import com.fiftythree.challenges.lifecycle.LifecycleGateService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Admin-created challenges are never held; host-requested ones wait for their
 * host, and only that host can release them.
 */
class HostSignoffServiceTest {

  private static final Instant NOW = Instant.parse("2026-11-20T00:00:00Z");

  private final Map<String, HostSignoffEntity> rows = new HashMap<>();
  private final Map<String, ChallengeEntity> challenges = new HashMap<>();
  private final HostSignoffRepository repository = mock(HostSignoffRepository.class);
  private final ChallengeRepository challengeRepository = mock(ChallengeRepository.class);
  private HostSignoffService service;
  private LifecycleGateService gates;

  @BeforeEach
  void setUp() {
    when(repository.findByChallengeId(anyString())).thenAnswer(i -> Optional.ofNullable(rows.get((String) i.getArgument(0))));
    when(repository.findByChallengeIdIn(any())).thenAnswer(i -> rows.values().stream()
        .filter(r -> ((java.util.Collection<?>) i.getArgument(0)).contains(r.getChallengeId())).toList());
    when(repository.findByHostEmailOrderByCreatedDateDesc(anyString())).thenAnswer(i -> rows.values().stream()
        .filter(r -> r.getHostEmail().equals(i.getArgument(0))).toList());
    when(repository.save(any())).thenAnswer(i -> {
      HostSignoffEntity s = i.getArgument(0);
      rows.put(s.getChallengeId(), s);
      return s;
    });
    when(challengeRepository.findById(anyString())).thenAnswer(i -> Optional.ofNullable(challenges.get((String) i.getArgument(0))));
    when(challengeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
    service = new HostSignoffService(repository, challengeRepository, new ObjectMapper(),
        mock(com.fiftythree.challenges.mail.MailService.class), "https://53challenges.com", Clock.fixed(NOW, ZoneOffset.UTC));
    gates = new LifecycleGateService(service);
  }

  private static Map<String, Object> allTicked() {
    Map<String, Object> m = new LinkedHashMap<>();
    for (HostSignoffService.Item item : HostSignoffService.CHECKLIST) {
      m.put(item.key(), true);
    }
    return m;
  }

  @Test
  void aChallengeAnAdminCreatedIsNeverHeld() {
    assertFalse(gates.isEntryBlocked("admin-made"));
    assertFalse(gates.isVoteBlocked("admin-made"));
  }

  @Test
  void aHostRequestedChallengeIsHeldUntilItsHostSignsOff() {
    service.register("c1", "req1", "parent", "Host@Example.com", "Sing in Love", "admin@53.com");
    assertTrue(gates.isEntryBlocked("c1"));
    assertTrue(gates.isVoteBlocked("c1"));

    HostSignoffService.Result r = service.signOff("c1", "host@example.com", allTicked(), "Lotte Host");

    assertTrue(r.ok());
    assertEquals(HostSignoffService.LIVE, r.signoff().get("status"));
    assertFalse(gates.isEntryBlocked("c1"));
    assertEquals("lotte host", rows.get("c1").getSignedName().toLowerCase());
  }

  @Test
  void onlyTheRequestingHostCanSignOff() {
    service.register("c1", "req1", "parent", "host@example.com", "T", "admin@53.com");

    HostSignoffService.Result r = service.signOff("c1", "admin@53.com", allTicked(), "An Admin");

    assertEquals(403, r.status());
    assertTrue(gates.isEntryBlocked("c1"));
  }

  @Test
  void everyChecklistItemAndANameAreRequired() {
    service.register("c1", "req1", "parent", "host@example.com", "T", "admin@53.com");
    Map<String, Object> partial = allTicked();
    partial.put("prize_funding_confirmed", false);

    assertEquals(400, service.signOff("c1", "host@example.com", partial, "Lotte").status());
    assertEquals(400, service.signOff("c1", "host@example.com", allTicked(), " ").status());
    assertTrue(gates.isEntryBlocked("c1"));
  }

  @Test
  void signingOffANativeChallengeOpensItsEntries() {
    ChallengeEntity c = new ChallengeEntity();
    c.setId("n1");
    c.setSource("native");
    c.setLifecycleStatus("draft");
    c.setStatus("draft");
    challenges.put("n1", c);
    service.register("n1", "draft1", "local", "host@example.com", "Native", null);

    service.signOff("n1", "host@example.com", allTicked(), "Lotte Host");

    assertEquals("entry_open", c.getLifecycleStatus());
    assertEquals("active", c.getStatus());
  }

  @Test
  void aRequestWithNoHostEmailIsNotHeld() {
    service.register("c2", "req2", "parent", "", "T", "admin@53.com");
    assertFalse(gates.isEntryBlocked("c2"));
  }

  @Test
  void registeringTwiceKeepsTheFirstRecord() {
    service.register("c1", "req1", "parent", "host@example.com", "T", "admin@53.com");
    service.signOff("c1", "host@example.com", allTicked(), "Lotte Host");
    service.register("c1", "req1", "parent", "host@example.com", "T", "admin@53.com");

    assertFalse(gates.isEntryBlocked("c1"), "a second convert must not re-hold a live challenge");
    assertEquals(List.of("c1"), service.forHost("host@example.com").stream().map(m -> m.get("challenge_id")).toList());
  }
}
