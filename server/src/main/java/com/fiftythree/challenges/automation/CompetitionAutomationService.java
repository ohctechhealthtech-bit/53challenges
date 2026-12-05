package com.fiftythree.challenges.automation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.results.ResultsService;
import com.fiftythree.challenges.vote.VoteEntity;
import com.fiftythree.challenges.vote.VoteIntegrityService;
import com.fiftythree.challenges.vote.VoteRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Phase 1 of the automated competition: when public voting closes, run the
 * fraud checks, freeze the verified vote, and choose the finalists from it.
 *
 * <p>Only challenges with {@code automation.enabled} take part. New challenges
 * have it on; challenges created before it existed keep running exactly as
 * they did until an admin switches it on.
 *
 * <p>Each step is a {@link JobRunner} job keyed by challenge, so it happens
 * once however many times the scheduler fires, and resumes after a restart.
 * The server clock decides when voting has closed, never the browser's.
 */
@Service
public class CompetitionAutomationService {

  private static final Logger log = LoggerFactory.getLogger(CompetitionAutomationService.class);

  public static final String SYSTEM = "system";
  public static final String JOB_CLOSE = "voting_close";
  public static final String JOB_FINALISTS = "finalist_selection";

  /** Challenge statuses the automation leaves alone (not live, cancelled or finished with). */
  static final Set<String> SKIP_STATUSES = Set.of("draft", "archived", "deleted");

  private final ChallengeCatalog catalog;
  private final EntryQueryRepository entries;
  private final VoteRepository votes;
  private final VoteIntegrityService integrity;
  private final VoteSnapshotRepository snapshots;
  private final FinalistSelectionRepository selections;
  private final JobRunner jobs;
  private final ResultsService results;
  private final ObjectMapper mapper;
  private final Clock clock;

  private com.fiftythree.challenges.operations.ExclusionService exclusions;
  private AutomationNotifier notifier;

  @Autowired
  public CompetitionAutomationService(ChallengeCatalog catalog, EntryQueryRepository entries, VoteRepository votes,
      VoteIntegrityService integrity, VoteSnapshotRepository snapshots, FinalistSelectionRepository selections,
      JobRunner jobs, ResultsService results, ObjectMapper mapper) {
    this(catalog, entries, votes, integrity, snapshots, selections, jobs, results, mapper, Clock.systemUTC());
  }

  CompetitionAutomationService(ChallengeCatalog catalog, EntryQueryRepository entries, VoteRepository votes,
      VoteIntegrityService integrity, VoteSnapshotRepository snapshots, FinalistSelectionRepository selections,
      JobRunner jobs, ResultsService results, ObjectMapper mapper, Clock clock) {
    this.catalog = catalog;
    this.entries = entries;
    this.votes = votes;
    this.integrity = integrity;
    this.snapshots = snapshots;
    this.selections = selections;
    this.jobs = jobs;
    this.results = results;
    this.mapper = mapper;
    this.clock = clock;
  }

  @Autowired(required = false)
  public void setExclusions(com.fiftythree.challenges.operations.ExclusionService exclusions) {
    this.exclusions = exclusions;
  }

  @Autowired(required = false)
  public void setNotifier(AutomationNotifier notifier) {
    this.notifier = notifier;
  }

  // ─────────────────────────────── the tick ────────────────────────────────

  /** One pass over every challenge. Returns how many steps ran. */
  public int tick() {
    int ran = 0;
    for (JsonNode c : catalog.listFull(Map.of("limit", "1000"), true)) {
      try {
        ran += advance(c);
      } catch (Exception e) {
        log.error("Automation failed for challenge {}", c.path("id").asText(), e);
      }
    }
    return ran;
  }

  /** Moves one challenge on as far as it can go right now. */
  int advance(JsonNode c) {
    String id = c.path("id").asText("");
    if (id.isEmpty() || !enabled(c) || !votingEnded(c)) {
      return 0;
    }
    int ran = 0;
    if (jobs.runOnce(JOB_CLOSE, id, () -> closeVoting(id)) == JobRunner.Outcome.RAN) {
      ran++;
    }
    if (snapshots.existsById(id) && !selections.existsById(id)
        && jobs.runOnce(JOB_FINALISTS, id, () -> selectFinalists(id, SYSTEM).getStatus())
            == JobRunner.Outcome.RAN) {
      ran++;
    }
    // Results go to the admins for approval by themselves once finalists are
    // confirmed and judging is complete; any one admin then approves them.
    // An automatic challenge then approves and publishes them itself: the
    // winners are recorded, it moves to Finished and everyone is emailed.
    boolean finishesItself = finishesItself(c);
    if (selections.findById(id).map(s -> s.getConfirmedAt() != null).orElse(false)
        && results.autoSubmit(id, SYSTEM)) {
      results.auditEvent(id, SYSTEM, "results_auto_submitted",
          "Judging complete and no tie open; results sent for approval.", mapper.createObjectNode());
      if (notifier != null && !finishesItself) notifier.resultsReadyForApproval(c);
      ran++;
    }
    if (finishesItself && results.autoFinish(id, SYSTEM)) {
      results.auditEvent(id, SYSTEM, "results_auto_published",
          "Automatic challenge: every judge score in; winners calculated, approved and published.",
          mapper.createObjectNode());
      ran++;
    }
    return ran;
  }

  /** An automatic challenge (not approval-gated, not host-run) finishes without an admin. */
  static boolean finishesItself(JsonNode c) {
    JsonNode sched = c.path("status_schedule");
    return sched.path("auto").asBoolean(false) && ChallengeCatalog.AUTOMATIC.equals(sched.path("mode").asText(""));
  }

  /**
   * Voting close, finalists and results run for a challenge with automation
   * switched on, and for every challenge whose status follows its dates
   * (automatic, approval-gated or host-run).
   */
  public static boolean enabled(JsonNode c) {
    return (c.path("automation").path("enabled").asBoolean(false)
            || c.path("status_schedule").path("auto").asBoolean(false))
        && !SKIP_STATUSES.contains(c.path("status").asText(""));
  }

  boolean votingEnded(JsonNode c) {
    String end = c.path("voting_end_date").asText("");
    if (end.isEmpty()) return false;
    try {
      return !Instant.parse(end).isAfter(clock.instant());
    } catch (Exception e) {
      return false;
    }
  }

  // ───────────────────────────── voting close ──────────────────────────────

  /**
   * Fraud checks, recount, then the frozen snapshot. Safe to repeat: a
   * challenge that already has a snapshot is left as it is.
   */
  String closeVoting(String challengeId) {
    if (snapshots.existsById(challengeId)) {
      return "already frozen";
    }
    VoteIntegrityService.ScanResult scan = integrity.scan(challengeId);
    integrity.recount(challengeId);
    VoteSnapshotEntity snap = freeze(challengeId, SYSTEM);
    ObjectNode detail = mapper.createObjectNode();
    detail.put("scanned", scan.scanned());
    detail.put("flagged_duplicate_accounts", scan.duplicates());
    detail.put("flagged_vote_spikes", scan.spikes());
    detail.put("valid_votes", snap.getTotalValid());
    detail.put("excluded_votes", snap.getTotalExcluded());
    detail.put("snapshot_hash", snap.getSnapshotHash());
    results.auditEvent(challengeId, SYSTEM, "voting_closed",
        "Public voting closed at the published time; votes checked and frozen.", detail);
    log.info("Voting closed and frozen for {}: {} valid, {} excluded", challengeId,
        snap.getTotalValid(), snap.getTotalExcluded());
    return "frozen " + snap.getTotalValid() + " valid votes";
  }

  /** Counts the verified vote per entry and stores it, with a hash, as final. */
  VoteSnapshotEntity freeze(String challengeId, String actor) {
    TreeMap<String, Long> valid = new TreeMap<>();
    TreeMap<String, Long> suspicious = new TreeMap<>();
    long excluded = 0;
    for (VoteEntity v : votes.findByChallengeId(challengeId)) {
      String entry = v.getEntryId() == null ? "" : v.getEntryId();
      if (Boolean.TRUE.equals(v.getExcluded())) {
        excluded++;
        if (VoteIntegrityService.awaitingReview(v)) suspicious.merge(entry, 1L, Long::sum);
      } else {
        valid.merge(entry, 1L, Long::sum);
      }
    }
    VoteSnapshotEntity s = new VoteSnapshotEntity();
    s.setChallengeId(challengeId);
    s.setFrozenAt(clock.instant());
    s.setVotingClosedAt(clock.instant());
    s.setTotalValid(valid.values().stream().mapToLong(Long::longValue).sum());
    s.setTotalExcluded(excluded);
    s.setTotals(json(valid));
    s.setExcludedTotals(json(suspicious));
    s.setSnapshotHash(sha256(challengeId + "|" + s.getTotals() + "|" + s.getExcludedTotals()));
    s.setCreatedBy(actor);
    return snapshots.save(s);
  }

  // ─────────────────────────── finalist selection ──────────────────────────

  /** Chooses the finalists from the frozen vote and records the outcome. */
  FinalistSelectionEntity selectFinalists(String challengeId, String actor) {
    JsonNode c = catalog.get(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    VoteSnapshotEntity snap = snapshots.findById(challengeId)
        .orElseThrow(() -> new IllegalArgumentException("Voting has not been closed and frozen yet."));
    FinalistSelectionEntity existing = selections.findById(challengeId).orElse(null);
    if (existing != null && FinalistSelector.CONFIRMED.equals(existing.getStatus())) {
      throw new IllegalArgumentException("The finalists are already confirmed.");
    }
    JsonNode f = c.path("finalists");
    int count = f.path("count").asInt(10);
    String tieBreak = f.path("tie_break").asText(FinalistSelector.EARLIEST_SUBMISSION);
    boolean perDivision = f.path("per_division").asBoolean(false);

    JsonNode totals = parse(snap.getTotals());
    JsonNode suspicious = parse(snap.getExcludedTotals());
    List<EntryEntity> all = entries.findByChallengeIdOrderByCreatedDateDesc(challengeId);
    List<FinalistSelector.Candidate> candidates = new ArrayList<>();
    for (EntryEntity e : all) {
      candidates.add(new FinalistSelector.Candidate(e.getId(), totals.path(e.getId()).asLong(0),
          suspicious.path(e.getId()).asLong(0),
          e.getSubmittedAt() != null ? e.getSubmittedAt() : e.getCreatedDate(),
          e.getDivision(), ineligibility(e)));
    }
    FinalistSelector.Result r = FinalistSelector.select(candidates, count, tieBreak, perDivision);

    Instant now = clock.instant();
    FinalistSelectionEntity s = existing == null ? new FinalistSelectionEntity() : existing;
    s.setChallengeId(challengeId);
    s.setVersion(existing == null ? 1 : (existing.getVersion() == null ? 1 : existing.getVersion()) + 1);
    s.setStatus(r.status());
    s.setFinalistCount(count);
    s.setTieBreak(tieBreak);
    s.setFinalists(json(r.finalists()));
    s.setRanking(json(r.ranking()));
    s.setReason(r.reason());
    s.setSnapshotHash(snap.getSnapshotHash());
    s.setSelectedAt(now);
    if (FinalistSelector.CONFIRMED.equals(r.status())) {
      s.setConfirmedAt(now);
      s.setConfirmedBy(actor);
    }
    s = selections.save(s);

    ObjectNode detail = mapper.createObjectNode();
    detail.put("version", s.getVersion());
    detail.put("status", r.status());
    detail.put("finalist_count", count);
    detail.put("tie_break", tieBreak);
    detail.set("finalists", mapper.valueToTree(r.finalists()));
    detail.put("snapshot_hash", snap.getSnapshotHash());

    if (FinalistSelector.CONFIRMED.equals(r.status())) {
      markFinalists(challengeId, r.finalists(), all, actor);
      results.auditEvent(challengeId, actor, "finalists_confirmed", r.reason(), detail);
      if (notifier != null) notifier.finalistsConfirmed(c, r.finalists().size());
    } else {
      results.auditEvent(challengeId, actor, "finalists_" + r.status(), r.reason(), detail);
      if (notifier != null) notifier.finalistsNeedReview(c, r.status(), r.reason());
    }
    log.info("Finalist selection for {}: {} ({} finalists)", challengeId, r.status(), r.finalists().size());
    return s;
  }

  /** Why an entry cannot be a finalist, or null when it can. */
  String ineligibility(EntryEntity e) {
    String status = e.getStatus() == null ? "" : e.getStatus().toLowerCase();
    if ("disqualified".equals(status)) return "Disqualified";
    if ("withdrawn".equals(status)) return "Withdrawn";
    if (!"approved".equals(status)) return "Not approved (" + (status.isEmpty() ? "no status" : status) + ")";
    if (exclusions != null && e.getCreatorEmail() != null && exclusions.isExcluded(e.getCreatorEmail())) {
      String why = exclusions.reasonFor(e.getCreatorEmail());
      return "Excluded from this season" + (why == null || why.isBlank() ? "" : " (" + why.replace('_', ' ') + ")");
    }
    return null;
  }

  private void markFinalists(String challengeId, List<String> finalists, List<EntryEntity> all, String actor) {
    Set<String> in = Set.copyOf(finalists);
    for (EntryEntity e : all) {
      boolean f = in.contains(e.getId());
      if (!Boolean.valueOf(f).equals(Boolean.TRUE.equals(e.getIsFinalist()))) {
        e.setIsFinalist(f);
        entries.save(e);
      }
    }
    JsonNode c = catalog.get(challengeId).orElseThrow();
    ObjectNode g = c.path("stage_gates").isObject()
        ? ((ObjectNode) c.path("stage_gates")).deepCopy() : mapper.createObjectNode();
    g.put("finalists_confirmed", true);
    g.put("finalists_confirmed_at", clock.instant().toString());
    g.put("finalists_confirmed_by", actor);
    catalog.updateSetting(challengeId, "stage_gates", g, actor);
  }

  // ───────────────────────────── admin actions ─────────────────────────────

  /**
   * After an admin has confirmed or restored flagged votes: freeze the vote
   * again from the vote table (no new votes can have arrived) and select
   * again. Refused once the finalists are confirmed.
   */
  public FinalistSelectionEntity recheck(String challengeId, String reason, String actor) {
    requireReason(reason);
    FinalistSelectionEntity existing = selections.findById(challengeId).orElse(null);
    if (existing != null && FinalistSelector.CONFIRMED.equals(existing.getStatus())) {
      throw new IllegalArgumentException("The finalists are already confirmed.");
    }
    JsonNode c = catalog.get(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    if (!votingEnded(c)) {
      throw new IllegalArgumentException("Public voting has not closed yet.");
    }
    integrity.recount(challengeId);
    snapshots.findById(challengeId).ifPresent(snapshots::delete);
    snapshots.flush();
    VoteSnapshotEntity snap = freeze(challengeId, actor);
    ObjectNode detail = mapper.createObjectNode();
    detail.put("valid_votes", snap.getTotalValid());
    detail.put("snapshot_hash", snap.getSnapshotHash());
    results.auditEvent(challengeId, actor, "votes_refrozen", reason.trim(), detail);
    jobs.reset(JOB_CLOSE, challengeId);
    jobs.runOnce(JOB_CLOSE, challengeId, () -> "refrozen by " + actor);
    return selectFinalists(challengeId, actor);
  }

  /**
   * The only way past an unresolved tie: every entry tied at the cut-off goes
   * through. No admin chooses between tied entries, so nobody is favoured.
   */
  public FinalistSelectionEntity includeAllTied(String challengeId, String reason, String actor) {
    requireReason(reason);
    FinalistSelectionEntity s = selections.findById(challengeId)
        .orElseThrow(() -> new IllegalArgumentException("No finalist selection yet."));
    if (!FinalistSelector.REVIEW_REQUIRED.equals(s.getStatus())) {
      throw new IllegalArgumentException("Only an unresolved tie can be settled this way.");
    }
    JsonNode c = catalog.get(challengeId).orElseThrow();
    VoteSnapshotEntity snap = snapshots.findById(challengeId).orElseThrow();
    JsonNode totals = parse(snap.getTotals());
    JsonNode suspicious = parse(snap.getExcludedTotals());
    List<EntryEntity> all = entries.findByChallengeIdOrderByCreatedDateDesc(challengeId);
    List<FinalistSelector.Candidate> candidates = new ArrayList<>();
    for (EntryEntity e : all) {
      candidates.add(new FinalistSelector.Candidate(e.getId(), totals.path(e.getId()).asLong(0),
          suspicious.path(e.getId()).asLong(0), e.getSubmittedAt() != null ? e.getSubmittedAt() : e.getCreatedDate(),
          e.getDivision(), ineligibility(e)));
    }
    FinalistSelector.Result r = FinalistSelector.select(candidates, c.path("finalists").path("count").asInt(10),
        FinalistSelector.INCLUDE_ALL_TIED, c.path("finalists").path("per_division").asBoolean(false));
    if (!FinalistSelector.CONFIRMED.equals(r.status())) {
      throw new IllegalArgumentException(r.reason());
    }
    Instant now = clock.instant();
    s.setVersion((s.getVersion() == null ? 1 : s.getVersion()) + 1);
    s.setStatus(r.status());
    s.setFinalists(json(r.finalists()));
    s.setRanking(json(r.ranking()));
    s.setReason("Tie settled by including every tied entry: " + reason.trim());
    s.setConfirmedAt(now);
    s.setConfirmedBy(actor);
    s = selections.save(s);
    markFinalists(challengeId, r.finalists(), all, actor);
    ObjectNode detail = mapper.createObjectNode();
    detail.set("finalists", mapper.valueToTree(r.finalists()));
    results.auditEvent(challengeId, actor, "finalists_confirmed_all_tied", reason.trim(), detail);
    if (notifier != null) notifier.finalistsConfirmed(c, r.finalists().size());
    return s;
  }

  /** Re-runs a step that gave up, once an admin has fixed what stopped it. */
  public void retry(String challengeId, String actor) {
    jobs.reset(JOB_CLOSE, challengeId);
    if (!selections.existsById(challengeId)) jobs.reset(JOB_FINALISTS, challengeId);
    results.auditEvent(challengeId, actor, "automation_retry", "Automation steps re-queued by an admin.", null);
    catalog.get(challengeId).ifPresent(this::advance);
  }

  // ─────────────────────────────── helpers ─────────────────────────────────

  public boolean isFrozen(String challengeId) {
    return challengeId != null && snapshots.existsById(challengeId);
  }

  private static void requireReason(String reason) {
    if (reason == null || reason.trim().length() < 10) {
      throw new IllegalArgumentException("Give a reason (at least 10 characters); it is kept in the audit trail.");
    }
  }

  JsonNode parse(String raw) {
    try {
      return raw == null || raw.isBlank() ? mapper.createObjectNode() : mapper.readTree(raw);
    } catch (Exception e) {
      return mapper.createObjectNode();
    }
  }

  String json(Object v) {
    try {
      return mapper.writeValueAsString(v);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  ArrayNode array(String raw) {
    JsonNode n = parse(raw);
    return n.isArray() ? (ArrayNode) n : mapper.createArrayNode();
  }

  static String sha256(String s) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
