package com.fiftythree.challenges.security;

import com.fiftythree.challenges.user.UserRepository;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The browser's session, now held only in the HttpOnly cookie.
 *
 * <p>Served under the functions path, which nginx sends to this application
 * on the main domain and on every challenge subdomain (other /api/ paths may
 * still go to Base44 there).
 *
 * <pre>
 *   GET  /api/apps/{appId}/functions/authSession  who is signed in (role from the user table)
 *   POST /api/apps/{appId}/functions/authLogout   ends this session: id revoked, cookie cleared
 *   POST /api/apps/{appId}/functions/authAdopt    one-time move of an old browser's stored token
 *                           into the cookie, so nobody is signed out by the
 *                           change; the page then deletes the stored copies
 * </pre>
 */
@RestController
public class AuthSessionController {

  private static final Logger log = LoggerFactory.getLogger(AuthSessionController.class);

  private final SessionCookies cookies;
  private final SessionDenylist denylist;
  private final JwtService jwt;
  private final CustomSessionVerifier legacySessions;
  private final CallerResolver caller;
  private final UserRepository users;
  private SessionRevocations revocations;

  public AuthSessionController(SessionCookies cookies, SessionDenylist denylist, JwtService jwt,
      CustomSessionVerifier legacySessions, CallerResolver caller, UserRepository users) {
    this.cookies = cookies;
    this.denylist = denylist;
    this.jwt = jwt;
    this.legacySessions = legacySessions;
    this.caller = caller;
    this.users = users;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setRevocations(SessionRevocations revocations) {
    this.revocations = revocations;
  }

  @GetMapping("/api/apps/{appId}/functions/authSession")
  public ResponseEntity<?> session() {
    Claims claims = currentClaims();
    String email = caller.email(null);
    if (claims == null || email == null) {
      return ResponseEntity.ok().header("Cache-Control", "no-store")
          .body(Map.of("authenticated", false));
    }
    Map<String, Object> user = new LinkedHashMap<>();
    user.put("id", nz(claims.get("uid", String.class)));
    user.put("email", email);
    user.put("full_name", nz(claims.get("name", String.class)));
    user.put("role", role(email));
    return ResponseEntity.ok().header("Cache-Control", "no-store")
        .body(Map.of("authenticated", true, "user", user));
  }

  @PostMapping("/api/apps/{appId}/functions/authLogout")
  public ResponseEntity<?> logout() {
    Claims claims = currentClaims();
    if (claims != null) {
      Instant exp = claims.getExpiration() == null ? null : claims.getExpiration().toInstant();
      denylist.revoke(claims.getId(), claims.get("email", String.class), exp);
    }
    cookies.clear();
    return ResponseEntity.ok(Map.of("success", true));
  }

  /**
   * Moves a token stored by an older version of the site into the cookie.
   * Accepts the old signed session token or the old access token; each is
   * checked exactly as before (signature, expiry, sign-out-everywhere,
   * suspension). Must come from this site.
   */
  @PostMapping("/api/apps/{appId}/functions/authAdopt")
  public ResponseEntity<?> adopt(HttpServletRequest request,
      @RequestBody(required = false) Map<String, Object> body) {
    if (!SessionCookies.sameOrigin(request)) {
      return ResponseEntity.status(403).body(Map.of("error", "Not allowed."));
    }
    Map<String, Object> b = body == null ? Map.of() : body;
    String email = null;
    String name = "";
    String uid = "";
    Instant issuedAt = null;

    CustomSessionVerifier.Session s = legacySessions.verify(str(b.get("session_token")));
    if (s != null) {
      email = s.email();
      name = s.name();
      uid = s.uid();
      issuedAt = s.issuedAt();
    } else {
      Claims c = jwt.verifyLegacy(str(b.get("access_token")));
      if (c != null && c.get("email") != null) {
        email = String.valueOf(c.get("email")).toLowerCase().trim();
        name = nz(c.get("name", String.class));
        uid = nz(c.get("uid", String.class));
        issuedAt = c.getIssuedAt() == null ? null : c.getIssuedAt().toInstant();
      }
    }
    if (email == null || email.isBlank()
        || (revocations != null && !revocations.stillValid(email, issuedAt))
        || caller.isSuspended(email)) {
      cookies.clear();
      return ResponseEntity.ok(Map.of("authenticated", false));
    }
    cookies.issue(email, name, uid);
    log.info("Moved a stored session into the cookie for {}", mask(email));
    Map<String, Object> user = new LinkedHashMap<>();
    user.put("id", uid);
    user.put("email", email);
    user.put("full_name", name);
    user.put("role", role(email));
    return ResponseEntity.ok(Map.of("authenticated", true, "user", user));
  }

  private String role(String email) {
    try {
      return users.findRoleByEmail(email).orElse("user");
    } catch (Exception e) {
      return "user";
    }
  }

  private static Claims currentClaims() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null && auth.getDetails() instanceof Claims c ? c : null;
  }

  /** a***@example.com — enough to read a log, not enough to harvest addresses. */
  static String mask(String email) {
    int at = email.indexOf('@');
    return at <= 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
