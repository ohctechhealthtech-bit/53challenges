package com.fiftythree.challenges.payments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** The key sent to browsers must never be a secret key. */
class StripeKeyCheckTest {

  private static StripeClient with(String secret, String publishable) {
    return new StripeClient(new ObjectMapper(), secret, publishable);
  }

  @Test
  void swappedKeysAreUsedTheRightWayRound() {
    StripeClient c = with("pk_test_abc", "sk_test_xyz");
    assertEquals("pk_test_abc", c.publishableKey());
    assertTrue(c.isConfigured());
  }

  @Test
  void aSecretKeyIsNeverOfferedAsThePublishableOne() {
    StripeClient c = with("sk_test_xyz", "sk_test_other");
    assertEquals("", c.publishableKey());
    assertFalse(c.isConfigured());
  }

  @Test
  void correctKeysAreLeftAlone() {
    StripeClient c = with("rk_live_xyz", "pk_live_abc");
    assertEquals("pk_live_abc", c.publishableKey());
    assertTrue(c.isConfigured());
  }
}
