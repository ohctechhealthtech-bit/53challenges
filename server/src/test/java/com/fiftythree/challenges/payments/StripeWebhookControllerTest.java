package com.fiftythree.challenges.payments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** Only Stripe-signed, fresh webhook calls are acted on. */
class StripeWebhookControllerTest {

  private static final long NOW = 1_800_000_000L;
  private final StripeClient stripe = mock(StripeClient.class);
  private final StripeWebhookController controller = new StripeWebhookController(
      "whsec_test", stripe, new ObjectMapper(), Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC));

  private String sign(long t, String body) {
    return "t=" + t + ",v1=" + controller.hmac(t + "." + body);
  }

  @Test
  void aCorrectRecentSignatureIsAccepted() {
    String body = "{\"type\":\"charge.refunded\"}";
    assertTrue(controller.validSignature(sign(NOW, body), body));
    assertEquals(200, controller.handle(sign(NOW, body), body).getStatusCode().value());
  }

  @Test
  void forgedTamperedOrOldCallsAreRefused() {
    String body = "{\"type\":\"payment_intent.succeeded\",\"data\":{\"object\":{\"id\":\"pi_1\"}}}";
    assertFalse(controller.validSignature("t=" + NOW + ",v1=deadbeef", body));
    assertFalse(controller.validSignature(sign(NOW, body), body.replace("pi_1", "pi_2")));
    assertFalse(controller.validSignature(sign(NOW - 3600, body), body));
    assertFalse(controller.validSignature(null, body));
    assertEquals(400, controller.handle("t=" + NOW + ",v1=00", body).getStatusCode().value());
    verifyNoInteractions(stripe);
  }

  @Test
  void offUntilASecretIsSet() {
    StripeWebhookController off = new StripeWebhookController("", stripe, new ObjectMapper());
    assertEquals(503, off.handle("t=1,v1=x", "{}").getStatusCode().value());
  }
}
