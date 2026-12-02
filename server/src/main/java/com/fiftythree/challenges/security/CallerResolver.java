package com.fiftythree.challenges.security;

import com.fiftythree.challenges.user.UserRepository;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Who is calling, across both login systems.
 *
 * <p>Replaces {@code base44/shared/adminAuth.ts}. There are two ways to be
 * signed in during the cutover — the JWT this API issues, and the older
 * Challenge-API session token sent in the request body — and a route that
 * accepted only one would lock out half the admins for no visible reason.
 *
 * <p>The role always comes from this database, never from the token, so
 * granting or revoking admin takes effect on the next request instead of when
 * the token expires. That is the rule {@code isAdminCaller} already followed.
 */
@Component
public class CallerResolver {

  private static final Logger log = LoggerFactory.getLogger(CallerResolver.class);

  /** Both count as admin, matching ADMIN_ROLES in adminAuth.ts. */
  private static final Set<String> ADMIN_ROLES = Set.of("admin", "creator");

  private final CustomSessionVerifier customSession;
  private final UserRepository users;

  public CallerResolver(CustomSessionVerifier customSession, UserRepository users) {
    this.customSession = customSession;
    this.users = users;
  }

  private SessionRevocations revocations;

  /**
   * Whether the old signed session token in a request body still counts.
   * Off by default: the session lives in the HttpOnly cookie, and a token in
   * a body (readable by page scripts, kept in localStorage) is what that
   * change retires. Old browsers move over through authAdopt. Turn on
   * (APP_SESSION_ACCEPT_BODY_TOKEN=true) only as an emergency rollback.
   */
  @org.springframework.beans.factory.annotation.Value("${app.session.accept-body-token:false}")
  private boolean acceptBodyToken;

  /** For tests and the rollback switch. */
  public void setAcceptBodyToken(boolean accept) {
    this.acceptBodyToken = accept;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setRevocations(SessionRevocations revocations) {
    this.revocations = revocations;
  }

  /**
   * The caller's email, from the JWT if the filter authenticated one, otherwise
   * from the legacy session token. Null when neither is present or valid.
   */
  public String email(String sessionToken) {
    String found = null;
    java.time.Instant issuedAt = null;
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof String email
        && !email.isBlank() && !"anonymousUser".equals(email)) {
      found = email.toLowerCase().trim();
      if (auth.getDetails() instanceof io.jsonwebtoken.Claims claims && claims.getIssuedAt() != null) {
        issuedAt = claims.getIssuedAt().toInstant();
      }
    } else if (acceptBodyToken) {
      CustomSessionVerifier.Session session = customSession.verify(sessionToken);
      found = session == null ? null : session.email();
      issuedAt = session == null ? null : session.issuedAt();
    }
    // Signed out everywhere (or password reset) after this session was issued.
    if (found != null && revocations != null && !revocations.stillValid(found, issuedAt)) {
      return null;
    }
    // A suspended account is treated as signed out everywhere, including
    // sessions issued before it was suspended.
    return found != null && isSuspended(found) ? null : found;
  }

  /** Suspended by an admin in user management. Cached briefly; a lookup failure is not a suspension. */
  public boolean isSuspended(String email) {
    String key = email == null ? "" : email.trim().toLowerCase();
    if (key.isEmpty()) {
      return false;
    }
    long now = System.currentTimeMillis();
    long[] hit = suspendedCache.get(key);
    if (hit != null && now - hit[1] < 30_000) {
      return hit[0] == 1;
    }
    boolean suspended;
    try {
      suspended = users.isSuspended(key);
    } catch (Exception e) {
      log.warn("Suspension check failed for {}: {}", key, e.toString());
      suspended = false;
    }
    suspendedCache.put(key, new long[] {suspended ? 1 : 0, now});
    return suspended;
  }

  /** Called after an admin suspends or reactivates someone, so it applies at once. */
  public void forgetSuspension(String email) {
    suspendedCache.remove(email == null ? "" : email.trim().toLowerCase());
  }

  private final java.util.Map<String, long[]> suspendedCache = new java.util.concurrent.ConcurrentHashMap<>();

  /** Whether the caller holds an admin role on their local User record. */
  public boolean isAdmin(String sessionToken) {
    String email = email(sessionToken);
    if (email == null) {
      return false;
    }
    try {
      return users.findRoleByEmail(email).map(ADMIN_ROLES::contains).orElse(false);
    } catch (Exception e) {
      // A database fault is not an authorisation decision. Denying is the safe
      // outcome, but it must be distinguishable in the logs from a genuine
      // "not an admin" — otherwise an outage looks like a permissions bug.
      log.error("Role lookup failed for {} — denying admin. Cause: {}", email, e.toString());
      return false;
    }
  }
}
