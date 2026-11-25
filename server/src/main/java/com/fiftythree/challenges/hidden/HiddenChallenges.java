package com.fiftythree.challenges.hidden;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Challenges hidden on this site, for ones the parent platform will not let
 * us archive or delete (e.g. a challenge in an archived season, which the
 * platform keeps permanently read-only).
 *
 * A hidden challenge is left out of every public list and page, its entries
 * are not listed, and entries and votes for it are refused. Admins still see
 * it in the admin screens. The id set is cached for 30 seconds and refreshed
 * at once when an admin hides or restores one.
 */
@Service
public class HiddenChallenges {

  private static final Logger log = LoggerFactory.getLogger(HiddenChallenges.class);
  private static final long TTL_MS = 30_000;

  private final HiddenChallengeRepository repo;
  private volatile Set<String> ids = Set.of();
  private volatile long loadedAt;

  public HiddenChallenges(HiddenChallengeRepository repo) {
    this.repo = repo;
  }

  public boolean isHidden(String challengeId) {
    if (challengeId == null || challengeId.isBlank()) return false;
    return current().contains(challengeId.trim());
  }

  public Set<String> ids() {
    return current();
  }

  public void hide(String challengeId, String title, String reason, String by) {
    HiddenChallengeEntity e = repo.findById(challengeId).orElseGet(HiddenChallengeEntity::new);
    e.setChallengeId(challengeId);
    e.setTitle(title == null ? null : title.length() > 255 ? title.substring(0, 255) : title);
    e.setReason(reason == null ? null : reason.length() > 255 ? reason.substring(0, 255) : reason);
    e.setHiddenBy(by);
    if (e.getCreatedDate() == null) e.setCreatedDate(Instant.now());
    repo.save(e);
    loadedAt = 0;
  }

  public void restore(String challengeId) {
    repo.deleteById(challengeId);
    loadedAt = 0;
  }

  private Set<String> current() {
    long now = System.currentTimeMillis();
    if (now - loadedAt > TTL_MS) {
      try {
        Set<String> next = new HashSet<>();
        for (HiddenChallengeEntity e : repo.findAll()) next.add(e.getChallengeId());
        ids = Set.copyOf(next);
        loadedAt = now;
      } catch (Exception e) {
        // Keep the last known list rather than suddenly showing everything.
        log.error("Could not load hidden challenges; using the last known list. Cause: {}", e.toString());
      }
    }
    return ids;
  }
}
