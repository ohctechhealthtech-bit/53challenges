package com.fiftythree.challenges.misc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.moderation.ModerationRouting;
import com.fiftythree.challenges.quote.HostQuoteService;
import com.fiftythree.challenges.quote.HostRequestLookup;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.signoff.HostSignoffService;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.upstream.ChallengeApiClient.UpstreamResponse;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;

/**
 * The admin Content approvals tab: an admin of this site decides on an
 * admin-managed challenge's entry even when the main site does not know them
 * as admin; a host-managed challenge's entry is left to its host.
 */
class AdminApprovalsRoutingTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private final ChallengeApiClient upstream = mock(ChallengeApiClient.class);
  private final CallerResolver caller = mock(CallerResolver.class);
  private final ModerationRouting routing = mock(ModerationRouting.class);
  private AdminProxyController controller;

  @BeforeEach
  void setUp() {
    when(caller.isAdmin(any())).thenReturn(true);
    when(caller.email(any())).thenReturn("lare0902@gmail.com");
    when(upstream.sibling(anyString())).thenAnswer(i -> "https://main/" + i.getArgument(0));
    ObjectNode queue = mapper.createObjectNode();
    queue.putArray("entries")
        .add(mapper.createObjectNode().put("id", "e-admin").put("challenge_id", "c-admin"))
        .add(mapper.createObjectNode().put("id", "e-host").put("challenge_id", "c-host"));
    ModerationRouting.Delegate d = new ModerationRouting.Delegate("trusted@53.com", queue);
    when(routing.delegate(org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(d);
    when(routing.route(any())).thenAnswer(i -> {
      com.fasterxml.jackson.databind.JsonNode e = i.getArgument(0);
      return "c-host".equals(e.path("challenge_id").asText())
          ? new ModerationRouting.Route(ModerationRouting.HOST_MANAGED, "host@example.com")
          : new ModerationRouting.Route(ModerationRouting.ADMIN_MANAGED, null);
    });
    when(upstream.postTo(anyString(), any())).thenReturn(
        new UpstreamResponse(200, mapper.createObjectNode().put("ok", true)));
    controller = new AdminProxyController(upstream, caller, mock(HostQuoteService.class),
        mock(HostRequestLookup.class), mock(HostSignoffService.class), routing,
        mock(com.fiftythree.challenges.sponsor.SponsorPipeline.class),
        mock(com.fiftythree.challenges.admin.DraftRepo.class), mapper);
  }

  private ResponseEntity<?> decide(String id) {
    return controller.adminChallenge(Map.of("action", "approvals.decide",
        "params", Map.of("id", id, "decision", "approve"), "session_token", "t"));
  }

  @Test
  void anAdminManagedEntryIsDecidedThroughTheTrustedAccount() {
    assertEquals(200, decide("e-admin").getStatusCode().value());

    @SuppressWarnings({"unchecked", "rawtypes"})
    ArgumentCaptor<Map> sent = ArgumentCaptor.forClass(Map.class);
    verify(upstream).postTo(org.mockito.ArgumentMatchers.eq("https://main/adminChallengeApi"), sent.capture());
    @SuppressWarnings("unchecked")
    Map<String, Object> params = (Map<String, Object>) sent.getValue().get("params");
    assertEquals("trusted@53.com", params.get("actingEmail"));
    assertEquals("lare0902@gmail.com", params.get("decided_by"));
  }

  @Test
  void aHostManagedEntryIsLeftToItsHost() {
    assertEquals(403, decide("e-host").getStatusCode().value());
    verify(upstream, never()).postTo(anyString(), any());
  }
}
