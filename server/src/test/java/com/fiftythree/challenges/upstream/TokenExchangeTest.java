package com.fiftythree.challenges.upstream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.auth.LocalAccountService;
import com.fiftythree.challenges.auth.PlatformAuthClient;
import com.fiftythree.challenges.auth.UpstreamAuthClient;
import com.fiftythree.challenges.compliance.ComplianceAuditService;
import com.fiftythree.challenges.lifecycle.LifecycleGateService;
import com.fiftythree.challenges.security.CustomSessionVerifier;
import com.fiftythree.challenges.security.JwtService;
import io.jsonwebtoken.Claims;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/**
 * Trading a session token for a JWT.
 *
 * <p>This exists so that browsers signed in before the JWT cutover are not
 * treated as anonymous by the entity API, which would quietly filter their own
 * rows out of every list rather than fail visibly. That makes it a credential
 * issuer, and the thing it must never do is mint a JWT for a session token it
 * cannot verify.
 */
class TokenExchangeTest {

  private static final String API_KEY = "test-api-key-value";
  private static final String JWT_SECRET = "0123456789012345678901234567890123456789";

  private final ChallengeApiClient upstream = mock(ChallengeApiClient.class);
  private final CustomSessionVerifier sessions = new CustomSessionVerifier(API_KEY);
  private final JwtService jwt = new JwtService(JWT_SECRET, 3600);
  private final PlatformAuthClient platform = mock(PlatformAuthClient.class);
  private final LocalAccountService localAccounts = mock(LocalAccountService.class);

  private final ChallengeApiController controller = new ChallengeApiController(
      upstream,
      mock(LifecycleGateService.class),
      mock(ComplianceAuditService.class),
      sessions,
      jwt,
      new ObjectMapper(),
      platform,
      localAccounts,
      mock(com.fiftythree.challenges.security.CallerResolver.class));

  private ResponseEntity<?> exchange(Map<String, Object> request) {
    return controller.handle(request);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> body(ResponseEntity<?> response) {
    return (Map<String, Object>) response.getBody();
  }

  @Test
  void aValidSessionIsExchangedForAJwtCarryingTheSameIdentity() {
    String session = sessions.sign("Person@Example.com", "A Person", "uid-9");

    ResponseEntity<?> response =
        exchange(Map.of("action", "exchange_token", "session_token", session));

    assertEquals(200, response.getStatusCode().value());
    Claims claims = jwt.verify((String) body(response).get("access_token"));
    assertNotNull(claims, "the issued token must verify against the same key the filter uses");
    // Normalised on the way in, so the entity API's row filters — which match
    // on the caller's email — see the same address the session recorded.
    assertEquals("person@example.com", claims.get("email", String.class));
    assertEquals("uid-9", claims.get("uid", String.class));
    assertEquals("A Person", claims.get("name", String.class));
  }

  /**
   * The exchange must be answered here and never proxied. Forwarding it would
   * send a live session token to Base44 and return whatever that replied,
   * which is the opposite of migrating off it.
   */
  @Test
  void theExchangeNeverReachesUpstream() {
    exchange(Map.of("action", "exchange_token",
        "session_token", sessions.sign("a@b.com", "A", "1")));

    verifyNoInteractions(upstream);
  }

  @Test
  void aTamperedSessionIsRefused() {
    String session = sessions.sign("person@example.com", "A Person", "uid-9");
    String other = sessions.sign("attacker@example.com", "Someone Else", "uid-1");
    // Attacker's payload carrying the victim's signature: the forgery a stolen
    // token invites, and the one a length check or a naive decode would miss.
    String forged = other.substring(0, other.indexOf('.') + 1)
        + session.substring(session.indexOf('.') + 1);

    ResponseEntity<?> response =
        exchange(Map.of("action", "exchange_token", "session_token", forged));

    assertEquals(401, response.getStatusCode().value());
    assertNull(body(response).get("access_token"), "a forged session must mint nothing");
  }

  @Test
  void aMissingSessionIsRefused() {
    ResponseEntity<?> response = exchange(Map.of("action", "exchange_token"));

    assertEquals(401, response.getStatusCode().value());
    assertNull(body(response).get("access_token"));
  }

  @Test
  void anEmptySessionIsRefused() {
    ResponseEntity<?> response =
        exchange(Map.of("action", "exchange_token", "session_token", "   "));

    assertEquals(401, response.getStatusCode().value());
  }

  // ── Accounts that are not upstream ──

  @Test
  void aPasswordUpstreamRefusesIsCheckedAgainstOurOwnAccounts() {
    ObjectMapper m = new ObjectMapper();
    when(upstream.postTo(any(), any())).thenReturn(new ChallengeApiClient.UpstreamResponse(401,
        m.createObjectNode().put("success", false).put("error", "Invalid email or password")));
    when(localAccounts.login("new@example.com", "secret-pass")).thenReturn(java.util.Optional.of(
        new UpstreamAuthClient.AuthenticatedUser("new@example.com", "New", "acc-1")));

    ResponseEntity<?> response = exchange(Map.of(
        "action", "login", "email", "New@Example.com", "password", "secret-pass"));

    assertEquals(200, response.getStatusCode().value());
    assertEquals("new@example.com",
        sessions.verify((String) body(response).get("session_token")).email());
    verifyNoInteractions(platform);
  }

  /** A real age service over an empty record, for the sign-up tests. */
  private void realAges() {
    controller.setAgeAttestationService(new com.fiftythree.challenges.misc.AgeAttestationService(
        mock(com.fiftythree.challenges.misc.AgeAttestationQueryRepository.class)));
  }

  @Test
  void signUpNeedsADateOfBirthOnTheServer() {
    realAges();
    ResponseEntity<?> response = exchange(Map.of(
        "action", "register", "email", "a@b.com", "password", "secret-pass"));
    assertEquals(400, response.getStatusCode().value());
    assertEquals(true, body(response).get("needs_age_confirmation"));
    org.mockito.Mockito.verify(localAccounts, org.mockito.Mockito.never()).register(any(), any(), any());
  }

  @Test
  void anUnderSixteenSignUpIsRefusedBeforeAnyAccountExists() {
    realAges();
    String dob = java.time.LocalDate.now().minusYears(12).toString();
    ResponseEntity<?> response = exchange(Map.of(
        "action", "register", "email", "a@b.com", "password", "secret-pass", "date_of_birth", dob));
    assertEquals(403, response.getStatusCode().value());
    assertEquals(true, body(response).get("underage"));
    org.mockito.Mockito.verify(localAccounts, org.mockito.Mockito.never()).register(any(), any(), any());
  }

  @Test
  void aVerifiedSignUpReturnsTheSameSessionALoginDoes() {
    realAges();
    when(localAccounts.verify("a@b.com", "123456", "secret-pass")).thenReturn(
        new LocalAccountService.Outcome(200, null,
            new UpstreamAuthClient.AuthenticatedUser("a@b.com", "A", "acc-2")));

    ResponseEntity<?> response = exchange(Map.of("action", "verify_registration",
        "email", "a@b.com", "code", "123456", "password", "secret-pass", "date_of_birth", "1990-05-01"));

    assertEquals(200, response.getStatusCode().value());
    assertEquals(true, body(response).get("success"));
    assertNotNull(sessions.verify((String) body(response).get("session_token")));
    assertNotNull(jwt.verify((String) body(response).get("access_token")));
    verifyNoInteractions(upstream);
  }

  @Test
  void aFailedSignUpStepReportsItsOwnStatusAndMessage() {
    realAges();
    when(localAccounts.register("a@b.com", "short", "")).thenReturn(
        new LocalAccountService.Outcome(400, "Password must be at least 8 characters.", null));

    ResponseEntity<?> response = exchange(Map.of(
        "action", "register", "email", "a@b.com", "password", "short", "date_of_birth", "1990-05-01"));

    assertEquals(400, response.getStatusCode().value());
    assertEquals("Password must be at least 8 characters.", body(response).get("error"));
    assertNull(body(response).get("session_token"));
  }

  // ---- Google sign-up age gate -------------------------------------------

  private com.fiftythree.challenges.misc.AgeAttestationService googleReady(String email, boolean confirmedHere) {
    com.fiftythree.challenges.auth.GoogleIdTokenVerifier verifier = mock(com.fiftythree.challenges.auth.GoogleIdTokenVerifier.class);
    when(verifier.enabled()).thenReturn(true);
    when(verifier.verify("cred")).thenReturn(java.util.Optional.of(
        new com.fiftythree.challenges.auth.GoogleIdTokenVerifier.GoogleUser(email, "Kim", "sub-1")));
    controller.setGoogleVerifier(verifier);
    com.fiftythree.challenges.misc.AgeAttestationService ages = mock(com.fiftythree.challenges.misc.AgeAttestationService.class);
    controller.setAgeAttestationService(ages);
    when(localAccounts.hasConfirmedAccount(email)).thenReturn(confirmedHere);
    when(localAccounts.signInWithVerifiedEmail(email, "Kim"))
        .thenReturn(java.util.Optional.of(new UpstreamAuthClient.AuthenticatedUser(email, "Kim", "local-1")));
    return ages;
  }

  @Test
  void aNewGoogleAccountMustGiveADateOfBirthFirst() {
    googleReady("kim@example.com", false);
    ResponseEntity<?> response = exchange(Map.of("action", "google_login", "credential", "cred"));
    assertEquals(409, response.getStatusCode().value());
    assertEquals(true, body(response).get("needs_age_confirmation"));
    org.mockito.Mockito.verify(localAccounts, org.mockito.Mockito.never()).signInWithVerifiedEmail(any(), any());
  }

  @Test
  void anUnderSixteenGoogleSignUpIsRefusedAndNothingIsCreated() {
    var ages = googleReady("kid@example.com", false);
    when(ages.record("kid@example.com", "2015-03-01"))
        .thenReturn(new com.fiftythree.challenges.misc.AgeAttestationService.Result(11, true));
    ResponseEntity<?> response = exchange(Map.of("action", "google_login", "credential", "cred", "date_of_birth", "2015-03-01"));
    assertEquals(403, response.getStatusCode().value());
    assertEquals(true, body(response).get("underage"));
    org.mockito.Mockito.verify(localAccounts, org.mockito.Mockito.never()).signInWithVerifiedEmail(any(), any());
  }

  @Test
  void anAdultGoogleSignUpIsSignedIn() {
    var ages = googleReady("kim@example.com", false);
    when(ages.record("kim@example.com", "1990-05-05"))
        .thenReturn(new com.fiftythree.challenges.misc.AgeAttestationService.Result(36, false));
    ResponseEntity<?> response = exchange(Map.of("action", "google_login", "credential", "cred", "date_of_birth", "1990-05-05"));
    assertEquals(200, response.getStatusCode().value());
    assertNotNull(body(response).get("session_token"));
  }

  @Test
  void anExistingAccountSignsInWithGoogleWithoutTheAgeStep() {
    var ages = googleReady("kim@example.com", true);
    ResponseEntity<?> response = exchange(Map.of("action", "google_login", "credential", "cred"));
    assertEquals(200, response.getStatusCode().value());
    assertNotNull(body(response).get("session_token"));
    verifyNoInteractions(ages);
  }

  @Test
  void googleSignInIsAnsweredHereAndNeverForwarded() {
    // Without GOOGLE_CLIENT_ID Google sign-in is off: refused, and never
    // passed to the parent, whose own Google sign-in would accept it.
    ResponseEntity<?> response = exchange(Map.of("action", "google_login", "credential", "t"));
    assertEquals(503, response.getStatusCode().value());

    ResponseEntity<?> config = exchange(Map.of("action", "google_config"));
    assertEquals(false, body(config).get("enabled"));
    verifyNoInteractions(upstream);
  }

  @Test
  void aPasswordNeitherUpstreamNorOursAcceptsIsCheckedWithThePlatform() {
    ObjectMapper m = new ObjectMapper();
    when(upstream.postTo(any(), any())).thenReturn(new ChallengeApiClient.UpstreamResponse(401,
        m.createObjectNode().put("success", false).put("error", "Invalid email or password")));
    when(platform.login("new@example.com", "secret-pass"))
        .thenReturn(new UpstreamAuthClient.AuthenticatedUser("new@example.com", "New", "p-1"));

    ResponseEntity<?> response = exchange(Map.of(
        "action", "login", "email", "New@Example.com", "password", "secret-pass"));

    assertEquals(200, response.getStatusCode().value());
    assertNotNull(sessions.verify((String) body(response).get("session_token")));
  }

  @Test
  void aPasswordNeitherAcceptsIsStillRefused() {
    ObjectMapper m = new ObjectMapper();
    when(upstream.postTo(any(), any())).thenReturn(new ChallengeApiClient.UpstreamResponse(401,
        m.createObjectNode().put("success", false).put("error", "Invalid email or password")));
    when(platform.login(any(), any())).thenReturn(null);

    ResponseEntity<?> response = exchange(Map.of(
        "action", "login", "email", "a@b.com", "password", "wrong"));

    assertEquals(401, response.getStatusCode().value());
    assertNull(((com.fasterxml.jackson.databind.JsonNode) response.getBody()).get("session_token"));
  }

  @Test
  void aResetLinkWeIssuedIsHandledHereNotUpstream() {
    when(localAccounts.checkReset("la_abc")).thenReturn(new LocalAccountService.Outcome(200, null, null));

    ResponseEntity<?> response = exchange(Map.of("action", "verify_reset", "token", "la_abc"));

    assertEquals(200, response.getStatusCode().value());
    assertEquals(true, body(response).get("valid"));
    verifyNoInteractions(upstream);
  }

  @Test
  void forgotPasswordForAnAddressWeDoNotHoldStillGoesUpstream() {
    ObjectMapper m = new ObjectMapper();
    when(upstream.postTo(any(), any())).thenReturn(
        new ChallengeApiClient.UpstreamResponse(200, m.createObjectNode().put("success", true)));

    exchange(Map.of("action", "forgot_password", "email", "parent-site-user@example.com"));

    org.mockito.Mockito.verify(upstream).postTo(any(), any());
    org.mockito.Mockito.verify(localAccounts, org.mockito.Mockito.never()).requestReset(any());
  }
}
