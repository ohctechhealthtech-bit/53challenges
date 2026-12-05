package com.fiftythree.challenges.vote;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.compliance.ComplianceAuditService;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.lifecycle.LifecycleGateService;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.support.ApiErrors;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Java replacement for {@code castVote}.
 *
 * <p>The voter is the authenticated session, always. A {@code user_email} in
 * the request body is ignored — otherwise anyone could vote as anyone.
 *
 * <p>Every check fails closed: the entry must exist, belong to the named
 * challenge and be approved; a minor's entry needs an explicit approved
 * guardian decision; the challenge's voting gate must be open. When the entry
 * cannot be verified at all the vote is refused rather than allowed through.
 */
@RestController
public class CastVoteController {

  private static final Logger log = LoggerFactory.getLogger(CastVoteController.class);

  private static final Set<String> CHILD_DIVISIONS = Set.of("children", "teens");

  private final VoteRepository votes;
  private final EntryQueryRepository entries;
  private final LifecycleGateService gates;
  private final ComplianceAuditService audit;
  private final ChallengeApiClient upstream;
  private final CallerResolver caller;

  public CastVoteController(
      VoteRepository votes,
      EntryQueryRepository entries,
      LifecycleGateService gates,
      ComplianceAuditService audit,
      ChallengeApiClient upstream,
      CallerResolver caller) {
    this.votes = votes;
    this.entries = entries;
    this.gates = gates;
    this.audit = audit;
    this.upstream = upstream;
    this.caller = caller;
  }

  private com.fiftythree.challenges.operations.ExclusionService exclusionService;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setExclusionService(com.fiftythree.challenges.operations.ExclusionService s) {
    this.exclusionService = s;
  }

  private com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setLifecycle(com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle) {
    this.lifecycle = lifecycle;
  }

  /**
   * Why voting is refused now, or null: the same lifecycle every page shows
   * (suspension, postponement, approval, the voting window, the final round).
   */
  private String closedReason(String challengeId) {
    if (lifecycle != null) return lifecycle.votingRefusal(challengeId);
    return catalog == null ? null : catalog.votingClosedReason(challengeId);
  }

  /** In a final round only the finalists can be voted for. */
  private boolean finalistsOnly(String challengeId) {
    if (lifecycle == null) return false;
    return lifecycle.of(challengeId).map(l -> {
      Object v = l.get("voting");
      return v instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("finalists_only"));
    }).orElse(false);
  }

  private com.fiftythree.challenges.catalog.ChallengeCatalog catalog;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setCatalog(com.fiftythree.challenges.catalog.ChallengeCatalog catalog) {
    this.catalog = catalog;
  }

  private com.fiftythree.challenges.judging.JudgeConflictService judgeConflict;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setJudgeConflict(com.fiftythree.challenges.judging.JudgeConflictService judgeConflict) {
    this.judgeConflict = judgeConflict;
  }

  private com.fiftythree.challenges.automation.CompetitionAutomationService automation;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setAutomation(com.fiftythree.challenges.automation.CompetitionAutomationService automation) {
    this.automation = automation;
  }

  static final String FROZEN = "Public voting has officially closed. The results of the vote are final.";

  @PostMapping("/api/apps/{appId}/functions/castVote")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;

    String email = caller.email(str(request.get("session_token")));
    if (email == null) {
      return ResponseEntity.status(401).body(Map.of("error", "You must be signed in to vote."));
    }

    String entryId = str(request.get("entry_id"));
    String challengeId = str(request.get("challenge_id"));

    try {
      if (entryId.isEmpty()) {
        return ResponseEntity.badRequest().body(Map.of("error", "Missing entry_id"));
      }
      if (challengeId.isEmpty()) {
        // Without a challenge there is no gate to check, so the vote cannot be
        // validated and is refused rather than counted.
        audit.participationDenied("", "", email,
            "castVote rejected: challenge_id missing — vote could not be gate-checked.");
        return ResponseEntity.badRequest().body(Map.of("error", "Missing challenge_id"));
      }

      // Once the verified vote is frozen (voting closed and checked), nothing
      // changes it: no new votes, and no taking one back.
      if (automation != null && automation.isFrozen(challengeId)) {
        audit.participationDenied(challengeId, "", email, "castVote rejected: the vote is frozen.");
        return ResponseEntity.status(403).body(Map.of("error", FROZEN, "frozen", true));
      }

      // Take back your own vote, while voting is still open. Only the voter's
      // own rows are touched; there is nothing here that removes anyone else's.
      if ("remove".equals(str(request.get("action")))) {
        // The window that counts is the entry's own challenge's, not whichever
        // challenge the request names: otherwise a vote could be taken back
        // after its challenge closed by naming an open one.
        String entryChallenge = entries.findById(entryId).map(e -> e.getChallengeId()).orElse(null);
        if (entryChallenge == null || !entryChallenge.equals(challengeId)) {
          return ResponseEntity.status(403).body(Map.of("error", "Voting on this challenge is not open."));
        }
        if (gates.isVoteBlocked(challengeId)
            || closedReason(challengeId) != null) {
          return ResponseEntity.status(403).body(Map.of("error", "Voting on this challenge is not open."));
        }
        List<VoteEntity> mine = votes.findByEntryAndVoter(entryId, email);
        if (mine.isEmpty()) {
          return ResponseEntity.ok(Map.of("success", true, "removed", false,
              "votes", votes.countValidForEntry(entryId)));
        }
        votes.deleteAll(mine);
        entries.findById(entryId).ifPresent(e -> {
          double now = e.getVoteCount() == null ? 0 : e.getVoteCount();
          e.setVoteCount(Math.max(0d, now - mine.size()));
          entries.save(e);
        });
        log.info("Vote removed by {} on entry {}", email, entryId);
        return ResponseEntity.ok(Map.of("success", true, "removed", true,
            "votes", votes.countValidForEntry(entryId)));
      }

      // A judge of this challenge helps decide it, so cannot vote in it.
      // (Taking back a vote cast before they joined the panel, above, is allowed.)
      if (judgeConflict != null && judgeConflict.judges(challengeId, email)) {
        audit.participationDenied(challengeId, "", email, "castVote rejected: voter is a judge of this challenge.");
        return ResponseEntity.status(403).body(Map.of("error",
            com.fiftythree.challenges.judging.JudgeConflictService.MESSAGE, "judge_conflict", true));
      }

      ResponseEntity<?> refusal = verifyEntry(entryId, challengeId, email);
      if (refusal != null) {
        return refusal;
      }

      // The voting window an admin set (Admin > All challenges): from
      // "Voting opens" until "Voting closes", while the challenge is open.
      if (exclusionService != null && exclusionService.isExcluded(email)) {
        return ResponseEntity.status(403).body(Map.of("error", "This account cannot vote in this season."));
      }
      String closed = closedReason(challengeId);
      if (closed != null) {
        audit.participationDenied(challengeId, "", email, "castVote rejected: " + closed);
        return ResponseEntity.status(403).body(Map.of("error", closed));
      }
      if (finalistsOnly(challengeId) && !entries.findById(entryId)
          .map(e -> Boolean.TRUE.equals(e.getIsFinalist())).orElse(false)) {
        return ResponseEntity.status(403).body(Map.of("error", "In the final round only the finalists can be voted for."));
      }

      if (gates.isVoteBlocked(challengeId)) {
        audit.gateLog("", challengeId, "enforcement_block", "cast_vote",
            "castVote blocked a vote for a challenge whose voting gate is not open.",
            email);
        audit.participationDenied(challengeId, "", email,
            "castVote rejected: voting gate not open for challenge " + challengeId + ".");
        return ResponseEntity.status(403)
            .body(Map.of("error", "Voting on this challenge is not open."));
      }

      // In a final round, only finalists can receive votes.
      if (catalog != null && catalog.get(challengeId)
          .map(c -> c.path("stage_gates").path("final_round_opened").asBoolean(false)).orElse(false)
          && !entries.findById(entryId).map(e -> Boolean.TRUE.equals(e.getIsFinalist())).orElse(false)) {
        audit.participationDenied(challengeId, "", email, "castVote rejected: final round, entry is not a finalist.");
        return ResponseEntity.status(403).body(Map.of("error", "Only finalists can receive votes in the final round."));
      }

      if (!votes.findByEntryAndVoter(entryId, email).isEmpty()) {
        return ResponseEntity.ok(Map.of(
            "success", false,
            "duplicate", true,
            "error", "You already voted for this entry.",
            "votes", votes.countValidForEntry(entryId)));
      }

      // A session token is issued only after email verification, so an
      // authenticated voter is a confirmed address by construction.
      VoteEntity vote = new VoteEntity();
      vote.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
      vote.setEntryId(entryId);
      vote.setChallengeId(challengeId);
      vote.setUserId("");
      vote.setUserEmail(email);
      vote.setVoterVerified(true);
      vote.setExcluded(false);
      vote.setCreatedDate(Instant.now());
      vote.setUpdatedDate(Instant.now());
      vote.setIsSample(false);
      try {
        votes.saveAndFlush(vote);
      } catch (org.springframework.dao.DataIntegrityViolationException duplicate) {
        // Two clicks raced past the check above; the unique index (db/012)
        // let only one in.
        return ResponseEntity.ok(Map.of(
            "success", false,
            "duplicate", true,
            "error", "You already voted for this entry.",
            "votes", votes.countValidForEntry(entryId)));
      }

      // The denormalised counter is set from the vote table (the source of
      // truth), not incremented: two votes at once each read the old value
      // and the second increment was lost.
      long counted = votes.countValidForEntry(entryId);
      entries.findById(entryId).ifPresent(e -> {
        e.setVoteCount((double) counted);
        entries.save(e);
      });

      return ResponseEntity.ok(Map.of(
          "success", true, "votes", votes.countValidForEntry(entryId)));
    } catch (Exception e) {
      log.error("castVote failed for entry {} challenge {}", entryId, challengeId, e);
      return ApiErrors.internal(e);
    }
  }

  /**
   * Checks the entry is real, in this challenge, approved, and — if it belongs
   * to a child — cleared by a guardian.
   *
   * @return the refusal to send, or null when the entry may be voted on
   */
  private ResponseEntity<?> verifyEntry(String entryId, String challengeId, String email) {
    EntryEntity local = entries.findById(entryId).orElse(null);

    if (local != null) {
      if (!challengeId.equals(nz(local.getChallengeId()))) {
        audit.participationDenied(challengeId, "", email, "castVote rejected: entry " + entryId
            + " does not belong to challenge " + challengeId + ".");
        return ResponseEntity.badRequest()
            .body(Map.of("error", "This entry does not belong to that challenge."));
      }
      if (!"approved".equals(nz(local.getStatus()))) {
        audit.participationDenied(challengeId, "", email, "castVote rejected: entry " + entryId
            + " is '" + nz(local.getStatus()) + "', not approved.");
        return ResponseEntity.status(403)
            .body(Map.of("error", "This entry is not open for voting."));
      }
      boolean minor = Boolean.TRUE.equals(local.getIsMinor())
          || CHILD_DIVISIONS.contains(nz(local.getDivision()).toLowerCase());
      if (minor) {
        // Only an explicit "approved" passes. Empty, not_required, pending,
        // declined and revoked all fail closed — there is no legacy exemption.
        String status = nz(local.getGuardianApprovalStatus());
        if (!"approved".equals(status)) {
          audit.participationDenied(challengeId, "", email, "castVote rejected: entry " + entryId
              + " guardian approval is '" + (status.isEmpty() ? "empty" : status) + "'.");
          return ResponseEntity.status(403)
              .body(Map.of("error", "This entry is awaiting guardian approval."));
        }
      }
      return null;
    }

    // Not held locally, so it should be an upstream entry.
    List<JsonNode> list = upstream.entries(challengeId, 500);
    if (list.isEmpty()) {
      // An empty list is indistinguishable from a failed lookup here, and a
      // vote that cannot be verified must not be counted.
      audit.participationDenied(challengeId, "", email, "castVote rejected: entry " + entryId
          + " could not be verified (entry lookup unavailable).");
      return ResponseEntity.status(503)
          .body(Map.of("error", "We couldn't verify that entry right now. Please try again."));
    }

    JsonNode match = list.stream()
        .filter(e -> entryId.equals(e.path("id").asText("")))
        .findFirst()
        .orElse(null);
    if (match == null) {
      audit.participationDenied(challengeId, "", email,
          "castVote rejected: entry " + entryId + " does not exist in challenge " + challengeId + ".");
      return ResponseEntity.status(404).body(Map.of("error", "This entry does not exist."));
    }

    String status = match.path("status").asText("approved").toLowerCase();
    if (!"approved".equals(status)) {
      audit.participationDenied(challengeId, "", email, "castVote rejected: upstream entry "
          + entryId + " is '" + status + "', not approved.");
      return ResponseEntity.status(403).body(Map.of("error", "This entry is not open for voting."));
    }

    boolean minor = match.path("is_minor").asBoolean(false)
        || CHILD_DIVISIONS.contains(match.path("division").asText("").toLowerCase());
    String guardianStatus = match.path("guardian_approval_status").asText("");
    if (minor && !"approved".equals(guardianStatus)) {
      audit.participationDenied(challengeId, "", email, "castVote rejected: upstream entry "
          + entryId + " guardian approval is '"
          + (guardianStatus.isEmpty() ? "empty" : guardianStatus) + "'.");
      return ResponseEntity.status(403)
          .body(Map.of("error", "This entry is awaiting guardian approval."));
    }
    return null;
  }

  private static String nz(String v) {
    return v == null ? "" : v;
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
