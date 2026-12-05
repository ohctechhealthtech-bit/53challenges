package com.fiftythree.challenges.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.CombinedResultEntity;
import com.fiftythree.challenges.entity.CombinedResultRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.vote.VoteEntity;
import com.fiftythree.challenges.vote.VoteRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * The admin entry, approval, vote and results actions answered from this
 * site's own tables instead of the parent platform (migration/REMOVE-BASE44.md,
 * Phase 2):
 *
 * <pre>
 *   entries.list / entries.update             Admin > Entries
 *   approvals.list / approvals.get / .decide  Admin > Content approvals
 *   votes.get / votes.setStatus / .recalcTotals  Admin > Votes & integrity
 * </pre>
 *
 * Replies keep the parent's {@code {ok, data}} envelope.
 */
@Component
public class AdminEntryActions {

  private static final Logger log = LoggerFactory.getLogger(AdminEntryActions.class);

  public static final Set<String> ACTIONS = Set.of(
      "entries.list", "entries.update",
      "approvals.list", "approvals.get", "approvals.decide",
      "votes.get", "votes.setStatus", "votes.recalcTotals");

  private static final Set<String> CHILD_DIVISIONS = Set.of("children", "teens");
  private static final int VOTE_LIST_LIMIT = 300;

  private final EntryQueryRepository entries;
  private final VoteRepository votes;
  private final ChallengeCatalog catalog;
  private CombinedResultRepository results;
  private MailService mail;

  public AdminEntryActions(EntryQueryRepository entries, VoteRepository votes,
      ChallengeCatalog catalog) {
    this.entries = entries;
    this.votes = votes;
    this.catalog = catalog;
  }

  @Autowired(required = false)
  public void setResults(CombinedResultRepository results) {
    this.results = results;
  }

  private com.fiftythree.challenges.moderation.ModerationRouting routing;

  @Autowired(required = false)
  public void setRouting(com.fiftythree.challenges.moderation.ModerationRouting routing) {
    this.routing = routing;
  }

  @Autowired(required = false)
  public void setMail(MailService mail) {
    this.mail = mail;
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  public ResponseEntity<?> handle(String action, Map<String, Object> p, String actor) {
    try {
      return switch (action) {
        case "entries.list" -> listEntries(p);
        case "entries.update" -> updateEntry(p, actor);
        case "approvals.list" -> listApprovals(p);
        case "approvals.get" -> entries.findById(str(p.get("id")))
            .<ResponseEntity<?>>map(e -> ok(Map.of("entry", row(e, null))))
            .orElseGet(() -> fail(404, "NOT_FOUND", "Entry not found."));
        case "approvals.decide" -> decideApproval(p, actor, false);
        case "votes.get" -> listVotes(p);
        case "votes.setStatus" -> setVoteStatus(p, actor);
        case "votes.recalcTotals" -> recalc(p);
        default -> fail(400, "UNKNOWN_ACTION", "Unknown action " + action);
      };
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  // ─────────────────────────────── entries ─────────────────────────────────

  private ResponseEntity<?> listEntries(Map<String, Object> p) {
    String challengeId = first(p, "challengeId", "challenge_id");
    if (challengeId.isEmpty()) throw new IllegalArgumentException("Choose a challenge.");
    String state = lower(str(p.get("state")));
    String search = lower(str(p.get("search")));
    List<EntryEntity> all = entries.findByChallengeIdOrderByCreatedDateDesc(challengeId);
    Map<String, Long> live = liveCounts(challengeId);

    Map<String, Integer> counts = new LinkedHashMap<>();
    for (String s : List.of("all", "pending", "approved", "rejected", "blocked", "disqualified", "finalist")) {
      counts.put(s, 0);
    }
    List<Map<String, Object>> out = new ArrayList<>();
    for (EntryEntity e : all) {
      String s = statusOf(e);
      counts.merge("all", 1, Integer::sum);
      counts.merge(s, 1, Integer::sum);
      if (Boolean.TRUE.equals(e.getIsFinalist())) counts.merge("finalist", 1, Integer::sum);
      boolean inView = state.isEmpty() || "all".equals(state) || state.equals(s)
          || ("finalist".equals(state) && Boolean.TRUE.equals(e.getIsFinalist()));
      if (!inView) continue;
      if (!search.isEmpty() && !lower(nz(e.getTitle()) + " " + nz(e.getCreatorName()) + " "
          + nz(e.getCreatorEmail())).contains(search)) continue;
      out.add(row(e, live));
    }
    return ok(Map.of("entries", out, "counts", counts, "count", out.size()));
  }

  private ResponseEntity<?> updateEntry(Map<String, Object> p, String actor) {
    String id = first(p, "entryId", "entry_id", "id");
    EntryEntity e = entries.findById(id).orElse(null);
    if (e == null) return fail(404, "NOT_FOUND", "Entry not found.");
    String decision = lower(str(p.get("decision")));
    String reason = str(p.get("reason"));
    String status = switch (decision) {
      case "approve" -> "approved";
      case "reject" -> "rejected";
      case "block" -> "blocked";
      case "unblock" -> "pending";
      // Breached the published rules: out of the competition, never a finalist
      // or winner. Kept (not deleted) so the decision and reason stay on record.
      case "disqualify" -> "disqualified";
      default -> throw new IllegalArgumentException("Unknown decision: " + decision);
    };
    if (("reject".equals(decision) || "block".equals(decision) || "disqualify".equals(decision))
        && reason.isEmpty()) {
      throw new IllegalArgumentException("Give a reason.");
    }
    decide(e, status, reason, actor);
    return ok(Map.of("entry", row(e, null)));
  }

  // ─────────────────────────────── approvals ───────────────────────────────

  private ResponseEntity<?> listApprovals(Map<String, Object> p) {
    String challengeId = first(p, "challengeId", "challenge_id");
    String search = lower(str(p.get("search")));
    Map<String, JsonNode> challenges = new HashMap<>();
    for (JsonNode c : catalog.list(Map.of(), true)) {
      challenges.put(c.path("id").asText(), c);
    }
    List<Map<String, Object>> out = new ArrayList<>();
    int pending = 0;
    for (EntryEntity e : entries.findByStatus("pending")) {
      JsonNode c = challenges.get(nz(e.getChallengeId()));
      // A host-managed challenge's entries are approved by its host.
      if (c != null && "host_managed".equals(c.path("content_type").asText(""))) continue;
      pending++;
      if (!challengeId.isEmpty() && !challengeId.equals(e.getChallengeId())) continue;
      if (!search.isEmpty() && !lower(nz(e.getTitle()) + " " + nz(e.getCreatorName()) + " "
          + nz(e.getCreatorEmail())).contains(search)) continue;
      Map<String, Object> r = row(e, null);
      if (c != null && nz(e.getChallengeTitle()).isEmpty()) {
        r.put("challenge_title", c.path("title").asText(""));
      }
      out.add(r);
    }
    out.sort(Comparator.comparing(r -> String.valueOf(r.get("submitted_at"))));
    return ok(Map.of("entries", out, "count", out.size(), "pending_count", pending));
  }

  private ResponseEntity<?> decideApproval(Map<String, Object> p, String actor,
      boolean reviewerChecked) {
    EntryEntity e = entries.findById(str(p.get("id"))).orElse(null);
    if (e == null) return fail(404, "NOT_FOUND", "Entry not found.");
    if (!"pending".equals(statusOf(e))) {
      return fail(409, "ALREADY_DECIDED", "This entry has already been reviewed.");
    }
    if (!reviewerChecked && catalog.get(nz(e.getChallengeId()))
        .map(c -> "host_managed".equals(c.path("content_type").asText(""))).orElse(false)) {
      return fail(403, "HOST_MANAGED",
          "This challenge is host-managed. Its host approves entries from their host dashboard.");
    }
    String decision = lower(str(p.get("decision")));
    String reason = str(p.get("reason"));
    String status = switch (decision) {
      case "approve", "approved" -> "approved";
      case "reject", "rejected" -> "rejected";
      default -> throw new IllegalArgumentException("Unknown decision: " + decision);
    };
    if ("rejected".equals(status) && reason.isEmpty()) {
      throw new IllegalArgumentException("Give a reason.");
    }
    decide(e, status, reason, actor);
    return ok(Map.of("entry", row(e, null)));
  }

  /** Applies a moderation decision, records who made it, and tells the entrant. */
  private void decide(EntryEntity e, String status, String reason, String actor) {
    if ("approved".equals(status) && isChild(e)
        && !"approved".equals(nz(e.getGuardianApprovalStatus()))) {
      throw new IllegalArgumentException(
          "A children's or teens' entry can only be approved once a guardian has approved it.");
    }
    Instant now = Instant.now();
    e.setStatus(status);
    e.setReviewNote(reason.isEmpty() ? null : reason);
    if ("rejected".equals(status)) e.setDeclineReason(reason);
    e.setReviewerEmail(actor);
    e.setReviewedAt(now);
    e.setModeratedAt(now);
    e.setModerationBatchId("admin-" + now.toEpochMilli());
    e.setUpdatedDate(now);
    entries.save(e);
    if (routing != null) routing.invalidate();
    log.info("Entry {} -> {} by {}", e.getId(), status, actor);
    notifyEntrant(e, status, reason);
  }

  private void notifyEntrant(EntryEntity e, String status, String reason) {
    String to = nz(e.getCreatorEmail());
    if (mail == null || to.isEmpty() || !Set.of("approved", "rejected").contains(status)) return;
    String title = nz(e.getTitle()).isEmpty() ? "your entry" : "“" + e.getTitle() + "”";
    String challenge = nz(e.getChallengeTitle());
    String subject = "approved".equals(status)
        ? "Your entry is live on 53 Challenges"
        : "About your 53 Challenges entry";
    String body = "approved".equals(status)
        ? "Good news: " + title + (challenge.isEmpty() ? "" : " in " + challenge)
            + " has been approved and is now public, so people can vote for it.\n\n53 Challenges"
        : "Thanks for entering " + (challenge.isEmpty() ? "53 Challenges" : challenge) + ". We could "
            + "not accept " + title + ".\n\nReason: " + reason + "\n\nYou are welcome to enter "
            + "again.\n\n53 Challenges";
    String err = mail.trySend(to, subject, body);
    if (err != null) log.warn("Entry {} decision mail not sent: {}", e.getId(), err);
  }

  /**
   * A reviewer's decision from the moderation screens (admin queue or host
   * dashboard). The caller has already checked the reviewer may decide it.
   */
  public ResponseEntity<?> reviewerDecision(String entryId, String decision, String reason,
      String actor) {
    Map<String, Object> p = new LinkedHashMap<>();
    p.put("id", entryId);
    p.put("decision", decision);
    p.put("reason", reason == null ? "" : reason);
    try {
      // The moderation screens have already checked who may decide (an admin,
      // or the challenge's own host).
      return decideApproval(p, actor, true);
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  // ─────────────────────────────── votes ───────────────────────────────────

  private ResponseEntity<?> listVotes(Map<String, Object> p) {
    String challengeId = first(p, "challengeId", "challenge_id");
    if (challengeId.isEmpty()) throw new IllegalArgumentException("Choose a challenge.");
    boolean suspiciousOnly = "suspicious".equals(str(p.get("view")));
    List<VoteEntity> all = votes.findByChallengeId(challengeId);
    Map<String, String> titles = new HashMap<>();
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) {
      titles.put(e.getId(), nz(e.getTitle()));
    }
    Map<String, Integer> counts = new LinkedHashMap<>(Map.of(
        "total", 0, "valid", 0, "flagged", 0, "blocked", 0, "suspicious", 0));
    List<Map<String, Object>> out = new ArrayList<>();
    for (VoteEntity v : all) {
      String s = voteStatus(v);
      counts.merge("total", 1, Integer::sum);
      counts.merge(s, 1, Integer::sum);
      if ("flagged".equals(s)) counts.merge("suspicious", 1, Integer::sum);
      if (suspiciousOnly && !"flagged".equals(s)) continue;
      if (out.size() >= VOTE_LIST_LIMIT) continue;
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("id", v.getId());
      r.put("entry_id", v.getEntryId());
      r.put("entry_title", titles.getOrDefault(nz(v.getEntryId()), ""));
      r.put("voter_email", nz(v.getUserEmail()));
      r.put("voter_name", "");
      r.put("cast_at", v.getCreatedDate());
      r.put("status", s);
      r.put("flag_reason", nz(v.getFlagType()).replace('_', ' '));
      r.put("integrity_decision_note", nz(v.getExcludedReason()));
      r.put("reviewed_by", nz(v.getExcludedBy()));
      r.put("reviewed_at", v.getExcludedAt());
      out.add(r);
    }
    JsonNode c = catalog.get(challengeId).orElse(null);
    Map<String, Object> ch = new LinkedHashMap<>();
    if (c != null) {
      ch.put("title", c.path("title").asText(""));
      ch.put("round_stage", c.path("status").asText(""));
      ch.put("public_voting_enabled", "voting".equals(c.path("status").asText(""))
          || "voting_open".equals(c.path("lifecycle_status").asText("")));
    }
    return ok(Map.of("votes", out, "counts", counts, "challenge", ch));
  }

  private ResponseEntity<?> setVoteStatus(Map<String, Object> p, String actor) {
    VoteEntity v = votes.findById(first(p, "voteId", "vote_id", "id")).orElse(null);
    if (v == null) return fail(404, "NOT_FOUND", "Vote not found.");
    String status = lower(str(p.get("status")));
    Instant now = Instant.now();
    switch (status) {
      case "blocked" -> {
        v.setExcluded(true);
        v.setExcludedReason(firstNonBlank(str(p.get("reason")), "Blocked by an admin"));
        v.setExcludedBy(actor);
        v.setExcludedAt(now);
      }
      case "valid" -> {
        v.setExcluded(false);
        v.setFlagType(null);
        v.setExcludedReason("Counted by an admin");
        v.setExcludedBy(actor);
        v.setExcludedAt(now);
      }
      default -> throw new IllegalArgumentException("Unknown status: " + status);
    }
    v.setUpdatedDate(now);
    votes.save(v);
    long count = liveCounts(nz(v.getChallengeId())).getOrDefault(nz(v.getEntryId()), 0L);
    entries.findById(nz(v.getEntryId())).ifPresent(e -> {
      e.setVoteCount((double) count);
      entries.save(e);
    });
    log.info("Vote {} -> {} by {}", v.getId(), status, actor);
    return ok(Map.of("vote_id", v.getId(), "status", status, "entry_community_votes", count));
  }

  private ResponseEntity<?> recalc(Map<String, Object> p) {
    String challengeId = first(p, "challengeId", "challenge_id");
    if (challengeId.isEmpty()) throw new IllegalArgumentException("Choose a challenge.");
    Map<String, Long> live = liveCounts(challengeId);
    int checked = 0;
    int updated = 0;
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) {
      checked++;
      double now = live.getOrDefault(e.getId(), 0L);
      if (e.getVoteCount() == null || e.getVoteCount() != now) {
        e.setVoteCount(now);
        entries.save(e);
        updated++;
      }
    }
    return ok(Map.of("entries_checked", checked, "entries_updated", updated));
  }

  // ─────────────────────────────── results ─────────────────────────────────

  /**
   * Official results: the combined judge and public scores computed by
   * computeCombinedResults when they exist; until then a provisional ranking
   * from the counted public votes alone.
   */

  // ─────────────────────────────── shapes ──────────────────────────────────

  /** An entry as the admin tabs read it. Admin-only: includes the entrant's email. */
  private Map<String, Object> row(EntryEntity e, Map<String, Long> live) {
    Map<String, Object> r = new LinkedHashMap<>();
    String s = statusOf(e);
    r.put("id", e.getId());
    r.put("challenge_id", nz(e.getChallengeId()));
    r.put("challenge_title", nz(e.getChallengeTitle()));
    r.put("title", nz(e.getTitle()));
    r.put("description", nz(e.getDescription()));
    r.put("entrant_name", nz(e.getCreatorName()));
    r.put("entrant_email", nz(e.getCreatorEmail()));
    r.put("division_name", titleCase(nz(e.getDivision())));
    r.put("division_id", nz(e.getDivision()));
    r.put("entry_type", nz(e.getWorkType()));
    r.put("media_type", com.fiftythree.challenges.entry.EntryMediaType.of(e.getWorkType(), e.getWorkLink()));
    r.put("work_url", nz(e.getWorkLink()));
    r.put("external_link", nz(e.getWorkLink()));
    r.put("work_text", nz(e.getWorkText()));
    r.put("location_tags", List.of(nz(e.getCity()), nz(e.getState())).stream()
        .filter(x -> !x.isEmpty()).toList());
    r.put("status", s);
    r.put("moderation_state", s);
    r.put("review_state", s);
    r.put("rejection_reason", firstNonBlank(nz(e.getDeclineReason()), nz(e.getReviewNote())));
    r.put("reviewed_by_email", nz(e.getReviewerEmail()));
    r.put("guardian_approval_status", nz(e.getGuardianApprovalStatus()));
    r.put("is_finalist", Boolean.TRUE.equals(e.getIsFinalist()));
    r.put("is_winner", Boolean.TRUE.equals(e.getIsWinner()));
    long votesNow = live == null ? (e.getVoteCount() == null ? 0 : e.getVoteCount().longValue())
        : live.getOrDefault(e.getId(), 0L);
    r.put("community_votes", votesNow);
    r.put("submitted_at", e.getSubmittedAt() != null ? e.getSubmittedAt() : e.getCreatedDate());
    return r;
  }

  private Map<String, Long> liveCounts(String challengeId) {
    Map<String, Long> out = new HashMap<>();
    for (Object[] r : votes.countsByEntry(challengeId)) {
      out.put((String) r[0], ((Number) r[1]).longValue());
    }
    return out;
  }

  private static String voteStatus(VoteEntity v) {
    if (Boolean.TRUE.equals(v.getExcluded())) return "blocked";
    if (!nz(v.getFlagType()).isEmpty()) return "flagged";
    return "valid";
  }

  private static String statusOf(EntryEntity e) {
    String s = lower(nz(e.getStatus()));
    return s.isEmpty() ? "pending" : s;
  }

  private static boolean isChild(EntryEntity e) {
    return Boolean.TRUE.equals(e.getIsMinor())
        || CHILD_DIVISIONS.contains(lower(nz(e.getDivision())));
  }

  private static double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }

  private static String titleCase(String s) {
    if (s.isEmpty()) return "";
    String t = s.replace('_', ' ');
    return Character.toUpperCase(t.charAt(0)) + t.substring(1);
  }

  private static String first(Map<String, Object> p, String... keys) {
    for (String k : keys) {
      String v = str(p.get(k));
      if (!v.isEmpty()) return v;
    }
    return "";
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }

  private static String lower(String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) return v;
    }
    return "";
  }

  private static ResponseEntity<?> ok(Object data) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("data", data);
    return ResponseEntity.ok(out);
  }

  private static ResponseEntity<?> fail(int status, String code, String message) {
    return ResponseEntity.status(status).body(Map.of(
        "ok", false, "error", Map.of("code", code, "message", message)));
  }
}
