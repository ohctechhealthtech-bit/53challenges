package com.fiftythree.challenges.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Only Google-issued, unexpired tokens for THIS client with a verified email get through. */
class GoogleIdTokenVerifierTest {

  private static final ObjectMapper M = new ObjectMapper();
  private static final Clock NOW = Clock.fixed(Instant.ofEpochSecond(1_800_000_000L), ZoneOffset.UTC);
  private static final String CLIENT = "123-abc.apps.googleusercontent.com";

  private static GoogleIdTokenVerifier with(Map<String, Object> claims) {
    JsonNode node = claims == null ? null : M.valueToTree(claims);
    return new GoogleIdTokenVerifier(CLIENT, NOW, M, t -> node);
  }

  private static Map<String, Object> good() {
    return new java.util.HashMap<>(Map.of(
        "aud", CLIENT, "iss", "https://accounts.google.com", "exp", "1800000600",
        "email", "Sam@Example.com", "email_verified", "true", "name", "Sam Lee", "sub", "1099"));
  }

  @Test
  void acceptsAValidToken() {
    var u = with(good()).verify("token").orElseThrow();
    assertEquals("sam@example.com", u.email());
    assertEquals("Sam Lee", u.name());
  }

  @Test
  void refusesTokensForAnotherApp() {
    var c = good(); c.put("aud", "someone-else.apps.googleusercontent.com");
    assertTrue(with(c).verify("token").isEmpty());
  }

  @Test
  void refusesWrongIssuerExpiredOrUnverified() {
    var a = good(); a.put("iss", "https://evil.example");
    var b = good(); b.put("exp", "1799999999");
    var d = good(); d.put("email_verified", "false");
    assertTrue(with(a).verify("t").isEmpty());
    assertTrue(with(b).verify("t").isEmpty());
    assertTrue(with(d).verify("t").isEmpty());
  }

  @Test
  void refusesWhatGoogleRejects() {
    assertTrue(with(Map.of("error", "invalid_token")).verify("t").isEmpty());
    assertTrue(with(null).verify("t").isEmpty());
  }

  @Test
  void offUntilConfigured() {
    var v = new GoogleIdTokenVerifier("", NOW, M, t -> M.valueToTree(good()));
    assertFalse(v.enabled());
    assertTrue(v.verify("token").isEmpty());
  }
}
