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
  private final LocalAccountService localAccounts = mock(LocalAccountService.class);

  private final ChallengeApiController controller = new ChallengeApiController(
      upstream,
      mock(LifecycleGateService.class),
      mock(ComplianceAuditService.class),
      sessions,
      jwt,
      new ObjectMapper(),
      localAccounts,
      mock(com.fiftythree.challenges.security.CallerResolver.class));

  private final org.springframework.mock.web.MockHttpServletResponse servletResponse =
      new org.springframework.mock.web.MockHttpServletResponse();

  @org.junit.jupiter.api.BeforeEach
  void bindRequest() {
    org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
        new org.springframework.web.context.request.ServletRequestAttributes(
            new org.springframework.mock.web.MockHttpServletRequest(), servletResponse));
    controller.setSessionCookies(
        new com.fiftythree.challenges.security.SessionCookies(jwt, true, "app1"));
  }

  @org.junit.jupiter.api.AfterEach
  void unbindRequest() {
    org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
  }

  /** The session token the reply set as the HttpOnly cookie, or null. */
  private String cookieToken() {
    for (String h : servletResponse.getHeaders("Set-Cookie")) {
      if (h.startsWith("c53_session=") && h.contains("Path=/api/apps/app1/functions")) {
        String v = h.substring("c53_session=".length(), h.indexOf(';'));
        return v.isEmpty() ? null : v;
      }
    }
    return null;
  }

  private ResponseEntity<?> exchange(Map<String, Object> request) {
    return controller.handle(request);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> body(ResponseEntity<?> response) {
    return (Map<String, Object>) response.getBody();
  }

  /**
   * exchange_token is retired: it minted a fresh credential from an old one
   * without the revocation and suspension checks, so a stolen token outlived
   * "sign out everywhere". Every form of it now mints nothing.
   */
  @Test
  void theRetiredExchangeMintsNothingForAValidSession() {
    ResponseEntity<?> response = exchange(Map.of("action", "exchange_token",
        "session_token", sessions.sign("person@example.com", "A Person", "uid-9")));
    assertEquals(410, response.getStatusCode().value());
    assertNull(body(response).get("access_token"));
    assertNull(cookieToken());
  }

  @Test
  void theExchangeNeverReachesUpstream() {
    exchange(Map.of("action", "exchange_token",
        "session_token", sessions.sign("a@b.com", "A", "1")));

    verifyNoInteractions(upstream);
  }

  @Test
  void theRetiredExchangeMintsNothingForAMissingOrForgedSession() {
    assertEquals(410, exchange(Map.of("action", "exchange_token")).getStatusCode().value());
    assertEquals(410, exchange(Map.of("action", "exchange_token", "session_token", "x.y"))
        .getStatusCode().value());
    assertNull(cookieToken());
  }

  // ── Sign-in is this site's own (Phase 3) ──

  @Test
  void aPasswordIsCheckedAgainstOurOwnAccounts() {
    when(localAccounts.login("new@example.com", "secret-pass")).thenReturn(java.util.Optional.of(
        new com.fiftythree.challenges.auth.AuthenticatedUser("new@example.com", "New", "acc-1")));

    ResponseEntity<?> response = exchange(Map.of(
        "action", "login", "email", "New@Example.com", "password", "secret-pass"));

    assertEquals(200, response.getStatusCode().value());
    // The session is the HttpOnly cookie; no token reaches page scripts.
    assertNull(body(response).get("session_token"));
    assertNull(body(response).get("access_token"));
    assertEquals("new@example.com", jwt.verify(cookieToken()).get("email", String.class));
    verifyNoInteractions(upstream);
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
            new com.fiftythree.challenges.auth.AuthenticatedUser("a@b.com", "A", "acc-2")));

    ResponseEntity<?> response = exchange(Map.of("action", "verify_registration",
        "email", "a@b.com", "code", "123456", "password", "secret-pass", "date_of_birth", "1990-05-01"));

    assertEquals(200, response.getStatusCode().value());
    assertEquals(true, body(response).get("success"));
    assertNull(body(response).get("session_token"));
    assertNotNull(jwt.verify(cookieToken()));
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
        .thenReturn(java.util.Optional.of(new com.fiftythree.challenges.auth.AuthenticatedUser(email, "Kim", "local-1")));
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
    assertNotNull(cookieToken());
  }

  @Test
  void anExistingAccountSignsInWithGoogleWithoutTheAgeStep() {
    var ages = googleReady("kim@example.com", true);
    ResponseEntity<?> response = exchange(Map.of("action", "google_login", "credential", "cred"));
    assertEquals(200, response.getStatusCode().value());
    assertNotNull(cookieToken());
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
  void aWrongPasswordIsRefusedWithAMessageThatRevealsNothingAndNothingGoesUpstream() {
    ResponseEntity<?> response = exchange(Map.of(
        "action", "login", "email", "a@b.com", "password", "wrong"));

    assertEquals(401, response.getStatusCode().value());
    assertNull(body(response).get("session_token"));
    assertNull(cookieToken());
    // The same words for unknown addresses and wrong passwords.
    org.junit.jupiter.api.Assertions.assertTrue(
        String.valueOf(body(response).get("error")).startsWith("Invalid email or password."));
    verifyNoInteractions(upstream);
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
  void forgotPasswordIsAlwaysAnsweredHere() {
    when(localAccounts.requestReset(any())).thenReturn(new LocalAccountService.Outcome(200, null, null));

    exchange(Map.of("action", "forgot_password", "email", "joined-before@example.com"));

    org.mockito.Mockito.verify(localAccounts).requestReset("joined-before@example.com");
    verifyNoInteractions(upstream);
  }

  @Test
  void anOldResetLinkFromTheMainSiteIsRefusedHere() {
    when(localAccounts.checkReset("parent-token")).thenReturn(
        new LocalAccountService.Outcome(410, "This password reset link has expired", null));

    ResponseEntity<?> response = exchange(Map.of("action", "verify_reset", "token", "parent-token"));

    assertEquals(false, body(response).get("valid"));
    verifyNoInteractions(upstream);
  }
}
