package com.fiftythree.challenges.security;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Session ids (jti) ended by logout. Table: migration/ddl/014-session-denylist.sql.
 *
 * <p>Looked up on every authenticated request, so answers are cached for a
 * short time; a revocation made on this server takes effect at once.
 */
@Service
public class SessionDenylist {

  private static final Logger log = LoggerFactory.getLogger(SessionDenylist.class);
  private static final long CACHE_MS = 30_000;

  private final SessionDenylistRepository repo;
  private final Map<String, long[]> cache = new ConcurrentHashMap<>();
  private volatile boolean warned;

  public SessionDenylist(SessionDenylistRepository repo) {
    this.repo = repo;
  }

  /** Ends one session. Returns false only when the table is unavailable. */
  public boolean revoke(String jti, String email, Instant expiresAt) {
    if (jti == null || jti.isBlank()) return false;
    try {
      SessionDenylistEntity r = new SessionDenylistEntity();
      r.setJti(jti);
      r.setEmail(email);
      r.setExpiresAt(expiresAt == null ? Instant.now().plusSeconds(30L * 86400) : expiresAt);
      r.setCreatedDate(Instant.now());
      repo.save(r);
      cache.put(jti, new long[] {1, System.currentTimeMillis()});
      return true;
    } catch (Exception e) {
      warnOnce(e);
      return false;
    }
  }

  /** Whether this session id was ended by logout. */
  public boolean isRevoked(String jti) {
    if (jti == null || jti.isBlank()) return false;
    long now = System.currentTimeMillis();
    long[] hit = cache.get(jti);
    if (hit != null && (hit[0] == 1 || now - hit[1] < CACHE_MS)) {
      return hit[0] == 1;
    }
    boolean revoked;
    try {
      revoked = repo.existsById(jti);
    } catch (Exception e) {
      warnOnce(e);
      revoked = false;
    }
    cache.put(jti, new long[] {revoked ? 1 : 0, now});
    if (cache.size() > 50_000) cache.clear();
    return revoked;
  }

  @Scheduled(cron = "0 17 3 * * *")
  public void purge() {
    try {
      int n = repo.deleteExpired(Instant.now());
      if (n > 0) log.info("Removed {} expired session denylist rows", n);
    } catch (Exception e) {
      warnOnce(e);
    }
  }

  private void warnOnce(Exception e) {
    if (!warned) {
      warned = true;
      log.warn("Session denylist unavailable (run db/014-session-denylist.sql): {}", e.toString());
    }
  }
}
