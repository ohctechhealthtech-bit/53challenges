package com.fiftythree.challenges.security;

import com.fiftythree.challenges.user.UserRepository;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Establishes who is calling, from the session cookie ({@link SessionCookies})
 * or, for non-browser clients, an {@code Authorization: Bearer} token.
 *
 * <p>Checks, in order: signature, expiry, issuer, audience and id
 * ({@link JwtService#verify}); not ended by logout ({@link SessionDenylist});
 * and, for the cookie, that a write comes from this site
 * ({@link SessionCookies#sameOrigin}). The role always comes from the user
 * table, never from the token or the request.
 *
 * <p>A cookie session older than a day is re-issued with a fresh expiry
 * (rotation), up to {@link #MAX_SESSION} after the original sign-in.
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);
  private static final long ROTATE_AFTER_SECONDS = 24 * 3600;
  /** No session is extended past this long after the person signed in. */
  static final long MAX_SESSION = JwtService.MAX_SESSION_SECONDS;

  private final JwtService jwtService;
  private final UserRepository users;
  private SessionDenylist denylist;
  private SessionCookies cookies;

  public JwtAuthFilter(JwtService jwtService, UserRepository users) {
    this.jwtService = jwtService;
    this.users = users;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setDenylist(SessionDenylist denylist) {
    this.denylist = denylist;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setCookies(SessionCookies cookies) {
    this.cookies = cookies;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String header = request.getHeader("Authorization");
    String bearer = (header != null && header.startsWith("Bearer ")) ? header.substring(7) : null;
    String cookie = bearer == null ? SessionCookies.read(request) : null;

    String token = bearer;
    boolean fromCookie = false;
    if (cookie != null) {
      if (SessionCookies.sameOrigin(request)) {
        token = cookie;
        fromCookie = true;
      } else {
        // A cross-site write carrying our cookie: answered as anonymous.
        log.warn("Ignored the session cookie on a cross-site {} {}",
            request.getMethod(), request.getRequestURI());
      }
    }

    Claims claims = jwtService.verify(token);
    if (token != null && claims == null) {
      log.debug("Rejected a session token on {}: invalid, expired or foreign", request.getRequestURI());
    }
    if (claims != null && denylist != null && denylist.isRevoked(claims.getId())) {
      log.debug("Rejected a logged-out session on {}", request.getRequestURI());
      claims = null;
    }

    if (claims != null && SecurityContextHolder.getContext().getAuthentication() == null) {
      String email = String.valueOf(claims.get("email", String.class)).toLowerCase().trim();
      String role = "user";
      try {
        // Id and role together, handed on to CallerResolver through the
        // request so the same signed-in request does not query the user
        // table a second time. A list: the table has no unique key on email.
        List<Object[]> rows = users.findIdAndRoleByEmail(email);
        request.setAttribute(CallerResolver.USER_ROWS, new Object[] {email, rows});
        if (!rows.isEmpty() && rows.stream().allMatch(r -> java.util.Objects.equals(r[1], rows.get(0)[1]))
            && rows.get(0)[1] != null) {
          role = (String) rows.get(0)[1];
        }
      } catch (Exception e) {
        log.error("Role lookup failed — treating as 'user'. Cause: {}", e.toString());
      }
      var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase()));
      var auth = new UsernamePasswordAuthenticationToken(email, null, authorities);
      auth.setDetails(claims);
      SecurityContextHolder.getContext().setAuthentication(auth);
      if (fromCookie) {
        rotateIfDue(claims, email);
      }
    }

    chain.doFilter(request, response);
  }

  private void rotateIfDue(Claims claims, String email) {
    if (cookies == null || claims.getIssuedAt() == null) {
      return;
    }
    long now = Instant.now().getEpochSecond();
    long issued = claims.getIssuedAt().toInstant().getEpochSecond();
    Object first = claims.get("auth_time");
    long signedIn = first instanceof Number n ? n.longValue() : issued;
    if (now - issued < ROTATE_AFTER_SECONDS || now - signedIn > MAX_SESSION) {
      return;
    }
    try {
      cookies.reissue(email, claims.get("name", String.class), claims.get("uid", String.class), signedIn);
    } catch (Exception e) {
      log.debug("Session rotation skipped: {}", e.toString());
    }
  }
}
