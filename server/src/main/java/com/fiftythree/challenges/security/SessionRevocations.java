package com.fiftythree.challenges.security;

import com.fiftythree.challenges.entity.SessionRevocationEntity;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Server-side sign-out. Sessions are stateless tokens, so signing out used to
 * happen only in the browser: a stolen token stayed valid for up to 30 days,
 * even after a password reset. This records, per email, the moment before
 * which every session is refused ("sign out everywhere", password reset).
 *
 * <p>Needs the session_revocation table (db/011). Until it exists this does
 * nothing (logged once) rather than breaking sign-in.
 */
@Service
public class SessionRevocations {

  private static final Logger log = LoggerFactory.getLogger(SessionRevocations.class);
  private static final long CACHE_MS = 30_000;

  private final SessionRevocationRepository repository;
  private final Map<String, Object[]> cache = new ConcurrentHashMap<>();
  private volatile boolean warned;

  public SessionRevocations(SessionRevocationRepository repository) {
    this.repository = repository;
  }

  /** Whether a session issued at {@code issuedAt} for this email is still allowed. */
  public boolean stillValid(String email, Instant issuedAt) {
    if (email == null || email.isBlank() || issuedAt == null) {
      return true;
    }
    Instant after = validAfter(email.trim().toLowerCase());
    return after == null || !issuedAt.isBefore(after);
  }

  /** Every session for this email issued until now stops working. */
  public boolean revokeAll(String email) {
    String key = email == null ? "" : email.trim().toLowerCase();
    if (key.isEmpty()) {
      return false;
    }
    try {
      SessionRevocationEntity row = repository.findById(key).orElseGet(SessionRevocationEntity::new);
      row.setEmail(key);
      // Whole seconds, like token issue times: a session minted later in this
      // same second (the one handed back after a reset) must still work.
      row.setValidAfter(Instant.now().truncatedTo(ChronoUnit.SECONDS));
      repository.save(row);
      cache.remove(key);
      return true;
    } catch (Exception e) {
      warnOnce(e);
      return false;
    }
  }

  private Instant validAfter(String key) {
    long now = System.currentTimeMillis();
    Object[] hit = cache.get(key);
    if (hit != null && now - (long) hit[1] < CACHE_MS) {
      return (Instant) hit[0];
    }
    Instant after = null;
    try {
      after = repository.findById(key).map(SessionRevocationEntity::getValidAfter).orElse(null);
    } catch (Exception e) {
      warnOnce(e);
    }
    cache.put(key, new Object[] {after, now});
    return after;
  }

  private void warnOnce(Exception e) {
    if (!warned) {
      warned = true;
      log.warn("Session revocation unavailable (run db/011-session-revocation.sql): {}", e.toString());
    }
  }
}
