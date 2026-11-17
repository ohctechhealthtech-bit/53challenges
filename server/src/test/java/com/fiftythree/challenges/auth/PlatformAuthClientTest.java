package com.fiftythree.challenges.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** Reading the platform's User/me reply into an identity this app will sign. */
class PlatformAuthClientTest {

  private final ObjectMapper mapper = new ObjectMapper();

  private UpstreamAuthClient.AuthenticatedUser read(String json) throws Exception {
    return PlatformAuthClient.toUser(mapper.readTree(json));
  }

  @Test
  void aVerifiedAccountIsReadWithItsAddressNormalised() throws Exception {
    var user = read("{\"id\":\"u1\",\"email\":\" New@Example.com \",\"full_name\":\"New Person\",\"is_verified\":true}");
    assertEquals("new@example.com", user.email());
    assertEquals("New Person", user.name());
    assertEquals("u1", user.uid());
  }

  @Test
  void anUnverifiedAccountIsRefused() throws Exception {
    assertNull(read("{\"id\":\"u1\",\"email\":\"a@b.com\",\"is_verified\":false}"));
  }

  @Test
  void aReplyWithNoAddressIsRefused() throws Exception {
    assertNull(read("{\"id\":\"u1\"}"));
  }

  @Test
  void aMissingNameFallsBackToTheAddress() throws Exception {
    assertEquals("someone", read("{\"id\":\"u1\",\"email\":\"someone@example.com\"}").name());
  }
}
