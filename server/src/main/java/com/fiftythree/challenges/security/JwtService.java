package com.fiftythree.challenges.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Issues and verifies the API's session tokens (HS256-family JWTs).
 *
 * <p>Every token carries an issuer, an audience and a unique id ({@code jti}),
 * and {@link #verify} requires all three: a token minted for anything else,
 * or before these claims existed, is refused. The id is what lets one session
 * be revoked on logout ({@link SessionDenylist}).
 *
 * <p>The token travels in an HttpOnly cookie ({@link SessionCookies}); it is
 * never handed to page scripts.
 */
@Service
public class JwtService {

  public static final String ISSUER = "53challenges-api";
  public static final String AUDIENCE = "53challenges-web";
  /** No session lasts longer than this after sign-in, however often it is rotated. */
  public static final long MAX_SESSION_SECONDS = 30L * 24 * 3600;

  private final SecretKey key;
  private final long ttlSeconds;

  public JwtService(
      @Value("${app.jwt.secret}") String secret,
      @Value("${app.jwt.ttl-seconds}") long ttlSeconds) {
    byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
    if (bytes.length < 32) {
      // Fail at startup rather than issuing weak tokens in production.
      throw new IllegalStateException("app.jwt.secret must be at least 32 bytes");
    }
    this.key = Keys.hmacShaKeyFor(bytes);
    this.ttlSeconds = ttlSeconds;
  }

  public long ttlSeconds() {
    return ttlSeconds;
  }

  public String issue(String email, String name, String uid) {
    return issue(email, name, uid, 0);
  }

  /**
   * A token for a session that began at {@code authTime} (epoch seconds; 0
   * for now). Rotation re-issues with the original time, and no token runs
   * past {@code authTime + maxSessionSeconds}.
   */
  public String issue(String email, String name, String uid, long authTime) {
    Date now = new Date();
    long signedIn = authTime > 0 ? authTime : now.getTime() / 1000;
    long exp = Math.min(now.getTime() / 1000 + ttlSeconds, signedIn + MAX_SESSION_SECONDS);
    return Jwts.builder()
        .id(UUID.randomUUID().toString())
        .issuer(ISSUER)
        .audience().add(AUDIENCE).and()
        .subject(email)
        .claim("email", email)
        .claim("name", name == null ? "" : name)
        .claim("uid", uid == null ? "" : uid)
        .claim("auth_time", signedIn)
        .issuedAt(now)
        .expiration(new Date(exp * 1000L))
        .signWith(key)
        .compact();
  }

  /**
   * The claims of a valid session token: signature, expiry, issuer, audience
   * and id all checked. Null for anything else; the reason is never echoed.
   */
  public Claims verify(String token) {
    if (token == null || token.isBlank()) {
      return null;
    }
    try {
      Claims c = Jwts.parser().verifyWith(key)
          .requireIssuer(ISSUER)
          .requireAudience(AUDIENCE)
          .build().parseSignedClaims(token).getPayload();
      return c.getId() == null || c.getId().isBlank() ? null : c;
    } catch (Exception e) {
      return null;
    }
  }

  /**
   * A token issued before issuer, audience and id were added: signature and
   * expiry only. Used once, by the migration that moves an old browser's
   * token into the cookie (authAdopt); never for authorisation.
   */
  public Claims verifyLegacy(String token) {
    if (token == null || token.isBlank()) {
      return null;
    }
    try {
      return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    } catch (Exception e) {
      return null;
    }
  }
}
