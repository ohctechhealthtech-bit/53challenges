package com.fiftythree.challenges.vote;

import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.VoteAuditLogEntity;
import com.fiftythree.challenges.entity.VoteAuditLogRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Vote integrity: the automatic fraud checks, an admin's own decisions on
 * single votes, and keeping each entry's vote counter true.
 *
 * <p>A vote the automatic checks exclude is marked {@code excluded_by =
 * "system"}: suspicious, awaiting review. An admin then either confirms the
 * exclusion (it stays out, now marked with their email) or restores the vote.
 * Finalist selection treats system-flagged votes as unconfirmed and holds the
 * list for review if they could change who qualifies.
 *
 * <p>Every decision writes a VoteAuditLog row with who and why, because this
 * removes votes from a competition and "the system decided" is not an answer
 * an entrant can be given.
 */
@Service
public class VoteIntegrityService {

  private static final Logger log = LoggerFactory.getLogger(VoteIntegrityService.class);

  public static final String SYSTEM = "system";

  /**
   * Thresholds are fixed, never taken from a request. A caller who could
   * choose them could flag a rival's votes by passing a ratio of zero.
   */
  static final int SPIKE_HOUR_THRESHOLD = 10;
  static final double SPIKE_RATIO = 0.5;

  private static final DateTimeFormatter HOUR_KEY =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH").withZone(ZoneOffset.UTC);

  public record ScanResult(int scanned, int duplicates, int spikes) {
    public int flagged() {
      return duplicates + spikes;
    }
  }

  private final VoteRepository votes;
  private final VoteAuditLogRepository auditLog;
  private final EntryQueryRepository entries;

  public VoteIntegrityService(VoteRepository votes, VoteAuditLogRepository auditLog, EntryQueryRepository entries) {
    this.votes = votes;
    this.auditLog = auditLog;
    this.entries = entries;
  }

  /** Runs the automatic checks over one challenge (or every vote, for a blank id). */
  public ScanResult scan(String challengeId) {
    String id = nz(challengeId);
    List<VoteEntity> scanned = id.isEmpty() ? votes.findAll() : votes.findByChallengeId(id);
    Map<String, List<VoteEntity>> byEntry = new LinkedHashMap<>();
    for (VoteEntity v : scanned) {
      byEntry.computeIfAbsent(nz(v.getEntryId()), k -> new ArrayList<>()).add(v);
    }
    Instant now = Instant.now();
    List<VoteAuditLogEntity> audits = new ArrayList<>();
    int duplicates = 0;
    int spikes = 0;
    for (Map.Entry<String, List<VoteEntity>> group : byEntry.entrySet()) {
      duplicates += flagDuplicateAccounts(group.getKey(), group.getValue(), id, now, audits);
      spikes += flagSpikes(group.getKey(), group.getValue(), id, now, audits);
    }
    if (!audits.isEmpty()) {
      auditLog.saveAll(audits);
    }
    if (duplicates + spikes > 0) {
      if (id.isEmpty()) {
        byEntry.keySet().forEach(this::recountEntry);
      } else {
        recount(id);
      }
    }
    return new ScanResult(scanned.size(), duplicates, spikes);
  }

  /** An admin takes a vote out, with a reason. */
  public VoteEntity exclude(String voteId, String reason, String actor) {
    VoteEntity v = vote(voteId);
    if (nz(reason).trim().length() < 5) {
      throw new IllegalArgumentException("Say why this vote is being excluded.");
    }
    Instant now = Instant.now();
    v.setExcluded(true);
    v.setExcludedReason(reason.trim());
    v.setExcludedAt(now);
    v.setExcludedBy(actor);
    v.setFlagType(firstNonBlank(v.getFlagType(), "manual"));
    v.setUpdatedDate(now);
    votes.save(v);
    auditLog.save(audit(v, "manual_exclude", reason.trim(), actor, now));
    recountEntry(v.getEntryId());
    return v;
  }

  /** An admin puts a vote back: it counts again, and its exclusion is cleared entirely. */
  public VoteEntity restore(String voteId, String reason, String actor) {
    VoteEntity v = vote(voteId);
    if (nz(reason).trim().length() < 5) {
      throw new IllegalArgumentException("Say why this vote is being restored.");
    }
    Instant now = Instant.now();
    v.setExcluded(false);
    v.setExcludedReason(null);
    v.setExcludedAt(null);
    v.setExcludedBy(null);
    v.setFlagType(null);
    v.setUpdatedDate(now);
    votes.save(v);
    auditLog.save(audit(v, "restore", reason.trim(), actor, now));
    recountEntry(v.getEntryId());
    return v;
  }

  /** An admin agrees with an automatic exclusion: it stops being "awaiting review". */
  public VoteEntity confirm(String voteId, String actor) {
    VoteEntity v = vote(voteId);
    if (!Boolean.TRUE.equals(v.getExcluded())) {
      throw new IllegalArgumentException("This vote is not excluded.");
    }
    Instant now = Instant.now();
    v.setExcludedBy(actor);
    v.setUpdatedDate(now);
    votes.save(v);
    auditLog.save(audit(v, "confirm_exclusion", v.getExcludedReason(), actor, now));
    return v;
  }

  /** True when the automatic checks excluded this vote and no admin has confirmed it. */
  public static boolean awaitingReview(VoteEntity v) {
    return Boolean.TRUE.equals(v.getExcluded()) && SYSTEM.equals(nz(v.getExcludedBy()));
  }

  /** Sets every entry's stored counter in a challenge from the vote table. */
  public void recount(String challengeId) {
    Map<String, Long> counts = new HashMap<>();
    for (Object[] row : votes.countsByEntry(challengeId)) {
      counts.put((String) row[0], (Long) row[1]);
    }
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) {
      double now = counts.getOrDefault(e.getId(), 0L);
      if (e.getVoteCount() == null || e.getVoteCount() != now) {
        e.setVoteCount(now);
        entries.save(e);
      }
    }
  }

  private void recountEntry(String entryId) {
    if (nz(entryId).isEmpty()) return;
    long counted = votes.countValidForEntry(entryId);
    entries.findById(entryId).ifPresent(e -> {
      e.setVoteCount((double) counted);
      entries.save(e);
    });
  }

  private VoteEntity vote(String id) {
    return votes.findById(nz(id)).orElseThrow(() -> new IllegalArgumentException("Vote not found."));
  }

  /** Several accounts on one entry resolving to the same real inbox. */
  private int flagDuplicateAccounts(String entryId, List<VoteEntity> entryVotes, String challengeId,
      Instant now, List<VoteAuditLogEntity> audits) {
    Map<String, List<VoteEntity>> byInbox = new LinkedHashMap<>();
    for (VoteEntity v : entryVotes) {
      byInbox.computeIfAbsent(normaliseEmail(v.getUserEmail()), k -> new ArrayList<>()).add(v);
    }
    int flagged = 0;
    for (Map.Entry<String, List<VoteEntity>> group : byInbox.entrySet()) {
      if (group.getValue().size() <= 1) {
        continue;
      }
      // Every vote in the group is flagged, including the first: there is no
      // way to tell which account was the genuine one.
      for (VoteEntity v : group.getValue()) {
        if (Boolean.TRUE.equals(v.getExcluded())) {
          continue;
        }
        flag(v, now, "duplicate_account", "Duplicate account: " + group.getValue().size()
            + " accounts on entry " + entryId + " share inbox " + group.getKey());
        audits.add(audit(v, "duplicate_detected", "Inbox " + group.getKey() + " used by "
            + group.getValue().size() + " accounts on entry " + entryId, SYSTEM, now, challengeId));
        flagged++;
      }
    }
    return flagged;
  }

  /** An hour holding an implausible share of an entry's votes. */
  private int flagSpikes(String entryId, List<VoteEntity> entryVotes, String challengeId,
      Instant now, List<VoteAuditLogEntity> audits) {
    if (entryVotes.size() < SPIKE_HOUR_THRESHOLD) {
      return 0;
    }
    Map<String, List<VoteEntity>> byHour = new LinkedHashMap<>();
    for (VoteEntity v : entryVotes) {
      if (v.getCreatedDate() == null) {
        continue;
      }
      byHour.computeIfAbsent(HOUR_KEY.format(v.getCreatedDate()), k -> new ArrayList<>()).add(v);
    }
    int flagged = 0;
    for (Map.Entry<String, List<VoteEntity>> hour : byHour.entrySet()) {
      double ratio = hour.getValue().size() / (double) entryVotes.size();
      if (hour.getValue().size() < SPIKE_HOUR_THRESHOLD || ratio <= SPIKE_RATIO) {
        continue;
      }
      long percent = Math.round(ratio * 100);
      for (VoteEntity v : hour.getValue()) {
        if (Boolean.TRUE.equals(v.getExcluded())) {
          continue;
        }
        flag(v, now, "vote_spike", "Vote spike: " + hour.getValue().size()
            + " votes in hour " + hour.getKey() + " (" + percent + "% of entry total)");
        audits.add(audit(v, "spike_detected", hour.getValue().size() + " votes in hour " + hour.getKey()
            + " on entry " + entryId + " (" + percent + "% of total)", SYSTEM, now, challengeId));
        flagged++;
      }
    }
    return flagged;
  }

  private void flag(VoteEntity v, Instant now, String flagType, String reason) {
    v.setExcluded(true);
    v.setExcludedReason(reason);
    v.setExcludedAt(now);
    v.setExcludedBy(SYSTEM);
    v.setFlagType(flagType);
    v.setUpdatedDate(now);
    votes.save(v);
  }

  private static VoteAuditLogEntity audit(VoteEntity v, String action, String reason, String actor, Instant now) {
    return audit(v, action, reason, actor, now, "");
  }

  private static VoteAuditLogEntity audit(VoteEntity v, String action, String reason, String actor,
      Instant now, String challengeId) {
    VoteAuditLogEntity row = new VoteAuditLogEntity();
    row.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    row.setVoteId(v.getId());
    row.setChallengeId(firstNonBlank(v.getChallengeId(), challengeId));
    row.setEntryId(v.getEntryId());
    row.setActor(actor);
    row.setAction(action);
    row.setReason(reason);
    row.setAt(now);
    row.setCreatedDate(now);
    row.setUpdatedDate(now);
    row.setIsSample(false);
    log.info("Vote {} {} by {}", v.getId(), action, actor);
    return row;
  }

  /**
   * The real inbox an address delivers to.
   *
   * <p>Gmail ignores dots and everything after a plus, so
   * {@code a.b+vote2@gmail.com} and {@code ab@gmail.com} are one mailbox. Other
   * providers commonly honour plus-addressing but not dots, so only the plus
   * part is stripped for them: treating dots as insignificant elsewhere would
   * merge genuinely different people.
   */
  static String normaliseEmail(String email) {
    String e = email == null ? "" : email.trim().toLowerCase();
    int at = e.indexOf('@');
    if (at < 0) {
      return e;
    }
    String local = e.substring(0, at);
    String domain = e.substring(at + 1);
    if ("gmail.com".equals(domain) || "googlemail.com".equals(domain)) {
      local = local.replace(".", "");
    }
    int plus = local.indexOf('+');
    if (plus >= 0) {
      local = local.substring(0, plus);
    }
    return local + "@" + domain;
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return "";
  }

  private static String nz(String v) {
    return v == null ? "" : v;
  }
}
