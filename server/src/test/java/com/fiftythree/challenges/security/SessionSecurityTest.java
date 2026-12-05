package com.fiftythree.challenges.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.user.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The cookie session end to end, at unit level: what the filter accepts,
 * what it refuses, and what logout and the one-time migration do.
 */
class SessionSecurityTest {

  private static final String SECRET = "0123456789012345678901234567890123456789";
  private static final String HOST = "53challenges.com";

  private final JwtService jwt = new JwtService(SECRET, 3600);
  private final UserRepository users = mock(UserRepository.class);
  private final SessionDenylistRepository denyRepo = mock(SessionDenylistRepository.class);
  private final Set<String> denied = new HashSet<>();
  private SessionDenylist denylist;
  private SessionCookies cookies;
  private JwtAuthFilter filter;
  private MockHttpServletResponse servletResponse;

  @BeforeEach
  void setUp() {
    when(users.findRoleByEmail("admin@x.com")).thenReturn(Optional.of("admin"));
    when(users.findRoleByEmail("user@x.com")).thenReturn(Optional.of("user"));
    when(users.findIdAndRoleByEmail("admin@x.com")).thenReturn(java.util.List.<Object[]>of(new Object[] {"a1", "admin"}));
    when(users.findIdAndRoleByEmail("user@x.com")).thenReturn(java.util.List.<Object[]>of(new Object[] {"u1", "user"}));
    when(denyRepo.existsById(anyString())).thenAnswer(i -> denied.contains(i.<String>getArgument(0)));
    when(denyRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> {
      denied.add(((SessionDenylistEntity) i.getArgument(0)).getJti());
      return i.getArgument(0);
    });
    denylist = new SessionDenylist(denyRepo);
    cookies = new SessionCookies(jwt, true, "app1");
    filter = new JwtAuthFilter(jwt, users);
    filter.setDenylist(denylist);
    filter.setCookies(cookies);
    servletResponse = new MockHttpServletResponse();
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest(), servletResponse));
    SecurityContextHolder.clearContext();
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    RequestContextHolder.resetRequestAttributes();
  }

  private MockHttpServletRequest request(String method, String token) {
    MockHttpServletRequest r = new MockHttpServletRequest(method, "/api/apps/app1/functions/x");
    r.addHeader("Host", HOST);
    if (token != null) r.setCookies(new Cookie(SessionCookies.NAME, token));
    return r;
  }

  /** Who the filter decided the caller is, or null for anonymous. */
  private String run(MockHttpServletRequest r) throws Exception {
    SecurityContextHolder.clearContext();
    filter.doFilter(r, new MockHttpServletResponse(), new MockFilterChain());
    var auth = SecurityContextHolder.getContext().getAuthentication();
    return auth == null ? null : (String) auth.getPrincipal();
  }

  // ── token checks ──

  @Test
  void aValidCookieSignsTheCallerIn() throws Exception {
    assertEquals("user@x.com", run(request("GET", jwt.issue("user@x.com", "U", "1"))));
  }

  @Test
  void aModifiedTokenIsRejected() throws Exception {
    String t = jwt.issue("user@x.com", "U", "1");
    String other = jwt.issue("admin@x.com", "A", "2");
    // Admin's payload with the user's signature.
    String[] a = t.split("\\.");
    String[] b = other.split("\\.");
    assertNull(run(request("GET", a[0] + "." + b[1] + "." + a[2])));
  }

  @Test
  void anExpiredTokenIsRejected() throws Exception {
    var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    String expired = Jwts.builder().id("j1").issuer(JwtService.ISSUER)
        .audience().add(JwtService.AUDIENCE).and()
        .claim("email", "user@x.com").issuedAt(new Date(0)).expiration(new Date(1000)).signWith(key).compact();
    assertNull(run(request("GET", expired)));
  }

  @Test
  void aTokenForAnotherIssuerOrAudienceOrWithoutAnIdIsRejected() throws Exception {
    var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    Date exp = new Date(System.currentTimeMillis() + 60_000);
    String wrongIssuer = Jwts.builder().id("j").issuer("someone-else").audience().add(JwtService.AUDIENCE).and()
        .claim("email", "user@x.com").expiration(exp).signWith(key).compact();
    String wrongAudience = Jwts.builder().id("j").issuer(JwtService.ISSUER).audience().add("other").and()
        .claim("email", "user@x.com").expiration(exp).signWith(key).compact();
    String noId = Jwts.builder().issuer(JwtService.ISSUER).audience().add(JwtService.AUDIENCE).and()
        .claim("email", "user@x.com").expiration(exp).signWith(key).compact();
    // The old format (no issuer, audience or id) is refused for sign-in…
    String legacy = Jwts.builder().claim("email", "user@x.com").expiration(exp).signWith(key).compact();
    assertNull(run(request("GET", wrongIssuer)));
    assertNull(run(request("GET", wrongAudience)));
    assertNull(run(request("GET", noId)));
    assertNull(run(request("GET", legacy)));
    // …and accepted only by the one-time migration.
    assertNotNull(jwt.verifyLegacy(legacy));
  }

  @Test
  void aTokenSignedWithAnotherKeyIsRejected() throws Exception {
    JwtService other = new JwtService("another-secret-another-secret-another-secret", 3600);
    assertNull(run(request("GET", other.issue("admin@x.com", "A", "1"))));
  }

  @Test
  void theRoleComesFromTheUserTableNotTheToken() throws Exception {
    var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    // A validly signed token that claims admin: the claim is ignored.
    String claimsAdmin = Jwts.builder().id("j9").issuer(JwtService.ISSUER).audience().add(JwtService.AUDIENCE).and()
        .claim("email", "user@x.com").claim("role", "admin")
        .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60_000)).signWith(key).compact();
    run(request("GET", claimsAdmin));
    var authorities = SecurityContextHolder.getContext().getAuthentication().getAuthorities();
    assertEquals(List.of("ROLE_USER"), authorities.stream().map(Object::toString).toList());
  }

  // ── cross-site request forgery ──

  @Test
  void aWriteWithoutOriginOrRefererDoesNotUseTheCookie() throws Exception {
    assertNull(run(request("POST", jwt.issue("user@x.com", "U", "1"))));
  }

  @Test
  void aWriteFromAnotherSiteDoesNotUseTheCookie() throws Exception {
    MockHttpServletRequest r = request("POST", jwt.issue("user@x.com", "U", "1"));
    r.addHeader("Origin", "https://evil.example");
    assertNull(run(r));
    MockHttpServletRequest sub = request("POST", jwt.issue("user@x.com", "U", "1"));
    sub.addHeader("Origin", "https://other.53challenges.com");
    assertNull(run(sub), "another subdomain is another site for this purpose");
  }

  @Test
  void aWriteFromThisSiteUsesTheCookie() throws Exception {
    MockHttpServletRequest r = request("POST", jwt.issue("user@x.com", "U", "1"));
    r.addHeader("Origin", "https://" + HOST);
    assertEquals("user@x.com", run(r));
    MockHttpServletRequest viaReferer = request("POST", jwt.issue("user@x.com", "U", "1"));
    viaReferer.addHeader("Referer", "https://" + HOST + "/challenges/1/vote");
    assertEquals("user@x.com", run(viaReferer));
  }

  // ── logout and revocation ──

  @Test
  void aLoggedOutSessionIsRejectedEvenIfTheCookieWasCopied() throws Exception {
    String token = jwt.issue("user@x.com", "U", "1");
    Claims c = jwt.verify(token);
    assertEquals("user@x.com", run(request("GET", token)));
    denylist.revoke(c.getId(), "user@x.com", c.getExpiration().toInstant());
    assertNull(run(request("GET", token)));
    // Another session of the same person is unaffected.
    assertEquals("user@x.com", run(request("GET", jwt.issue("user@x.com", "U", "1"))));
  }

  @Test
  void logoutRevokesThisSessionAndClearsTheCookie() throws Exception {
    String token = jwt.issue("user@x.com", "U", "1");
    run(request("GET", token));
    CallerResolver caller = new CallerResolver(new CustomSessionVerifier("k"), users);
    AuthSessionController controller = new AuthSessionController(cookies, denylist, jwt,
        new CustomSessionVerifier("k"), caller, users);
    controller.logout();
    assertTrue(denied.contains(jwt.verify(token).getId()));
    assertTrue(servletResponse.getHeaders("Set-Cookie").stream()
        .allMatch(h -> h.startsWith("c53_session=;") && h.contains("Max-Age=0")));
    assertNull(run(request("GET", token)));
  }

  // ── cookie attributes ──

  @Test
  void theCookieIsHttpOnlySecureStrictAndScopedToOurApiPaths() {
    cookies.issue("user@x.com", "U", "1");
    List<String> set = servletResponse.getHeaders("Set-Cookie");
    assertEquals(2, set.size());
    for (String h : set) {
      assertTrue(h.contains("HttpOnly"), h);
      assertTrue(h.contains("Secure"), h);
      assertTrue(h.contains("SameSite=Strict"), h);
      assertFalse(h.contains("Domain="), h);
    }
    assertTrue(set.stream().anyMatch(h -> h.contains("Path=/api/apps/app1/functions")));
    assertTrue(set.stream().anyMatch(h -> h.contains("Path=/api/apps/app1/entities")));
    // Never on the paths nginx sends to Base44 (uploads, AI).
    assertFalse(set.stream().anyMatch(h -> h.contains("Path=/api;") || h.contains("Path=/api/apps;")));
  }

  @Test
  void rotationNeverExtendsASessionPastThirtyDaysFromSignIn() {
    long signedIn = Instant.now().getEpochSecond() - JwtService.MAX_SESSION_SECONDS + 60;
    Claims c = jwt.verify(jwt.issue("user@x.com", "U", "1", signedIn));
    assertTrue(c.getExpiration().toInstant().getEpochSecond() <= signedIn + JwtService.MAX_SESSION_SECONDS);
  }

  // ── migration of old browsers ──

  private AuthSessionController adoptController(CustomSessionVerifier legacy, SessionRevocations revocations,
      boolean suspended) {
    CallerResolver caller = mock(CallerResolver.class);
    when(caller.isSuspended(anyString())).thenReturn(suspended);
    AuthSessionController c = new AuthSessionController(cookies, denylist, jwt, legacy, caller, users);
    c.setRevocations(revocations);
    return c;
  }

  private MockHttpServletRequest sameSitePost() {
    MockHttpServletRequest r = new MockHttpServletRequest("POST", "/api/apps/app1/functions/authAdopt");
    r.addHeader("Host", HOST);
    r.addHeader("Origin", "https://" + HOST);
    return r;
  }

  @Test
  void anOldStoredTokenMovesIntoTheCookieOnce() {
    CustomSessionVerifier legacy = new CustomSessionVerifier("legacy-key");
    SessionRevocations revocations = mock(SessionRevocations.class);
    when(revocations.stillValid(anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
    var res = adoptController(legacy, revocations, false).adopt(sameSitePost(),
        Map.of("session_token", legacy.sign("user@x.com", "U", "1")));
    assertEquals(true, ((Map<?, ?>) res.getBody()).get("authenticated"));
    String cookie = servletResponse.getHeaders("Set-Cookie").get(0);
    String token = cookie.substring("c53_session=".length(), cookie.indexOf(';'));
    assertEquals("user@x.com", jwt.verify(token).get("email", String.class));
  }

  @Test
  void aRevokedSuspendedForgedOrCrossSiteOldTokenIsNotAdopted() {
    CustomSessionVerifier legacy = new CustomSessionVerifier("legacy-key");
    String good = legacy.sign("user@x.com", "U", "1");
    SessionRevocations revoked = mock(SessionRevocations.class);
    when(revoked.stillValid(anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(false);
    assertEquals(false, ((Map<?, ?>) adoptController(legacy, revoked, false)
        .adopt(sameSitePost(), Map.of("session_token", good)).getBody()).get("authenticated"));

    SessionRevocations ok = mock(SessionRevocations.class);
    when(ok.stillValid(anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
    assertEquals(false, ((Map<?, ?>) adoptController(legacy, ok, true)
        .adopt(sameSitePost(), Map.of("session_token", good)).getBody()).get("authenticated"));
    assertEquals(false, ((Map<?, ?>) adoptController(legacy, ok, false)
        .adopt(sameSitePost(), Map.of("session_token", good + "x")).getBody()).get("authenticated"));

    MockHttpServletRequest cross = new MockHttpServletRequest("POST", "/api/apps/app1/functions/authAdopt");
    cross.addHeader("Host", HOST);
    cross.addHeader("Origin", "https://evil.example");
    assertEquals(403, adoptController(legacy, ok, false)
        .adopt(cross, Map.of("session_token", good)).getStatusCode().value());
    assertTrue(servletResponse.getHeaders("Set-Cookie").stream().noneMatch(h -> h.contains("c53_session=ey")));
  }

  // ── tokens in the body no longer count ──

  @Test
  void aTokenInTheRequestBodyIsIgnoredByDefault() {
    CustomSessionVerifier legacy = new CustomSessionVerifier("legacy-key");
    CallerResolver caller = new CallerResolver(legacy, users);
    assertNull(caller.email(legacy.sign("user@x.com", "U", "1")));
    caller.setAcceptBodyToken(true);
    assertEquals("user@x.com", caller.email(legacy.sign("user@x.com", "U", "1")));
  }
}
