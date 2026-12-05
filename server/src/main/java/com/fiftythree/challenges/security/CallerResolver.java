package com.fiftythree.challenges.security;

import com.fiftythree.challenges.user.UserRepository;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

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
   * The signed-in caller as the JWT names them, resolved once per request.
   *
   * <p>{@code principal} is the address in the token; {@code email} is null
   * when that session has been revoked or the account suspended. {@code
   * userId} is null when the address has no local User row.
   */
  public record Identity(String principal, String email, String userId, boolean admin) {}

  private static final String MEMO = CallerResolver.class.getName() + ".identity";

  /** Set by JwtAuthFilter: {email, List<Object[]> id/role rows} it already read. */
  static final String USER_ROWS = CallerResolver.class.getName() + ".userRows";

  /**
   * The JWT caller for this request, or null when the request carries no
   * authenticated JWT.
   *
   * <p>Memoised on the request. Before, a single entity read asked for the
   * email two or three times and ran the role and id lookups separately, and
   * {@link CallerInterceptor} now resolves it before the controller opens its
   * transaction. That second point is the important one: a lookup that failed
   * inside an {@code @Transactional} controller marked the whole transaction
   * rollback-only, even though the failure was caught here, so the response
   * became a 500 on commit. The 100-user soak test saw exactly that on the
   * entity API for signed-in members, about once a minute per member: the
   * revocation and suspension caches expire every 30 seconds.
   */
  public Identity identity() {
    String principal = jwtPrincipal();
    if (principal == null) {
      return null;
    }
    RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
    if (attrs != null
        && attrs.getAttribute(MEMO, RequestAttributes.SCOPE_REQUEST) instanceof Identity memo
        && principal.equals(memo.principal())) {
      return memo;
    }
    Identity resolved = resolve(principal);
    if (attrs != null) {
      attrs.setAttribute(MEMO, resolved, RequestAttributes.SCOPE_REQUEST);
    }
    return resolved;
  }

  private static String jwtPrincipal() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof String email
        && !email.isBlank() && !"anonymousUser".equals(email)) {
      return email.toLowerCase().trim();
    }
    return null;
  }

  @SuppressWarnings("unchecked")
  private static List<Object[]> rowsFromFilter(String principal) {
    RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
    if (attrs != null
        && attrs.getAttribute(USER_ROWS, RequestAttributes.SCOPE_REQUEST) instanceof Object[] pair
        && pair.length == 2 && principal.equals(pair[0]) && pair[1] instanceof List<?> rows) {
      return (List<Object[]>) rows;
    }
    return null;
  }

  private Identity resolve(String principal) {
    java.time.Instant issuedAt = null;
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getDetails() instanceof io.jsonwebtoken.Claims claims
        && claims.getIssuedAt() != null) {
      issuedAt = claims.getIssuedAt().toInstant();
    }
    // Signed out everywhere (or password reset) after this session was issued,
    // or suspended by an admin: treated as signed out.
    if ((revocations != null && !revocations.stillValid(principal, issuedAt))
        || isSuspended(principal)) {
      return new Identity(principal, null, null, false);
    }
    String userId = null;
    boolean admin = false;
    try {
      // One query for both, and a list rather than an Optional: the user
      // table has no unique key on email, and an Optional over two rows
      // throws instead of answering.
      List<Object[]> rows = rowsFromFilter(principal);
      if (rows == null) {
        rows = users.findIdAndRoleByEmail(principal);
      }
      if (!rows.isEmpty()) {
        userId = (String) rows.get(0)[0];
        // Admin only when every row for the address says so, which is what a
        // duplicate used to produce (the lookup threw, and threw means deny).
        admin = rows.stream().allMatch(r -> r[1] != null && ADMIN_ROLES.contains((String) r[1]));
        if (rows.size() > 1) {
          log.warn("{} User rows share the address {}; using {}", rows.size(), principal, userId);
        }
      }
    } catch (Exception e) {
      // A database fault is not an authorisation decision. Denying is the safe
      // outcome, but it must be distinguishable in the logs from a genuine
      // "not an admin" — otherwise an outage looks like a permissions bug.
      log.error("User lookup failed for {} — denying admin. Cause: {}", principal, e.toString());
    }
    return new Identity(principal, principal, userId, admin);
  }

  /**
   * The caller's email, from the JWT if the filter authenticated one, otherwise
   * from the legacy session token. Null when neither is present or valid.
   */
  public String email(String sessionToken) {
    if (jwtPrincipal() != null) {
      return identity().email();
    }
    if (!acceptBodyToken) {
      return null;
    }
    CustomSessionVerifier.Session session = customSession.verify(sessionToken);
    String found = session == null ? null : session.email();
    java.time.Instant issuedAt = session == null ? null : session.issuedAt();
    // Signed out everywhere (or password reset) after this session was issued.
    if (found != null && revocations != null && !revocations.stillValid(found, issuedAt)) {
      return null;
    }
    // A suspended account is treated as signed out everywhere, including
    // sessions issued before it was suspended.
    return found != null && isSuspended(found) ? null : found;
  }

  /** The caller's User row id, or null when signed out or there is no local row. */
  public String userId(String sessionToken) {
    if (jwtPrincipal() != null) {
      return identity().userId();
    }
    String email = email(sessionToken);
    if (email == null) {
      return null;
    }
    try {
      List<Object[]> rows = users.findIdAndRoleByEmail(email);
      return rows.isEmpty() ? null : (String) rows.get(0)[0];
    } catch (Exception e) {
      log.error("User id lookup failed for {}: {}", email, e.toString());
      return null;
    }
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
    if (jwtPrincipal() != null) {
      return identity().admin();
    }
    String email = email(sessionToken);
    if (email == null) {
      return false;
    }
    try {
      return users.findRoleByEmail(email).map(ADMIN_ROLES::contains).orElse(false);
    } catch (Exception e) {
      log.error("Role lookup failed for {} — denying admin. Cause: {}", email, e.toString());
      return false;
    }
  }
}
