package com.fiftythree.challenges.upstream;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ChallengeApiClientUrlTest {
  private static final String WANT = "https://53classes.com/api/functions/publicChallengeApi";

  @Test
  void keepsTheCorrectUrl() {
    assertEquals(WANT, ChallengeApiClient.publicApiUrl(WANT));
  }

  @Test
  void dropsTrailingSlashes() {
    assertEquals(WANT, ChallengeApiClient.publicApiUrl(WANT + "/"));
  }

  @Test
  void swapsAnotherFunctionName() {
    assertEquals(WANT, ChallengeApiClient.publicApiUrl(
        "https://53classes.com/api/functions/adminChallengeApi"));
  }

  @Test
  void appendsToTheFunctionsFolder() {
    assertEquals(WANT, ChallengeApiClient.publicApiUrl("https://53classes.com/api/functions"));
  }

  @Test
  void dropsAQueryString() {
    assertEquals(WANT, ChallengeApiClient.publicApiUrl(WANT + "?api_key=x"));
  }
}
