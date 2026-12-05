package com.fiftythree.challenges.results;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.entity.AuditReviewEntity;
import com.fiftythree.challenges.judging.AuditCompetitionController;
import com.fiftythree.challenges.prize.AuditReviewQueryRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Loads the records behind a challenge's result badge and applies
 * {@link ResultVerification}. The single source of verification status: the
 * public results, the Hall of Fame and anything else that shows a badge ask
 * here rather than deciding for themselves.
 */
@Service
public class ResultVerificationService {

  /**
   * {@link ResultsService#approve} refuses an approval by the administrator who
   * submitted, so no single-approver workflow exists. Turn this on only with
   * such a workflow, and the "Approved" badge becomes reachable.
   */
  static final boolean SINGLE_APPROVER_PERMITTED = false;

  private final ChallengeResultRepository results;
  private final ChallengeWinnerRepository winners;
  private final ResultAuditRepository auditLog;
  private final AuditReviewQueryRepository reviews;
  private final ObjectMapper mapper;

  public ResultVerificationService(ChallengeResultRepository results, ChallengeWinnerRepository winners,
      ResultAuditRepository auditLog, AuditReviewQueryRepository reviews, ObjectMapper mapper) {
    this.results = results;
    this.winners = winners;
    this.auditLog = auditLog;
    this.reviews = reviews;
    this.mapper = mapper;
  }

  /** The badge for a challenge's current published result (NONE if unpublished). */
  public ResultVerification.Status forChallenge(String challengeId) {
    ChallengeResultEntity state = results.findById(challengeId).orElse(null);
    if (state == null || !"published".equals(state.getStatus())) {
      return ResultVerification.Status.NONE;
    }
    return forPublished(state);
  }

  /** The badge for a published result row already in hand. */
  public ResultVerification.Status forPublished(ChallengeResultEntity state) {
    if (state == null || !"published".equals(state.getStatus()) || state.getResultVersion() == null) {
      return ResultVerification.Status.NONE;
    }
    int count = winners.findFor(state.getChallengeId(), state.getResultVersion()).size();
    return ResultVerification.classify(state, count, auditLog.findFor(state.getChallengeId()),
        signOff(state.getChallengeId()), AuditCompetitionController.REQUIRED_CHECKS,
        SINGLE_APPROVER_PERMITTED);
  }

  /**
   * A challenge decided before the Results tab: published results win if
   * there are any, otherwise only an independent audit can earn a badge.
   */
  public ResultVerification.Status forAnyChallenge(String challengeId) {
    ChallengeResultEntity state = results.findById(challengeId).orElse(null);
    if (state != null && "published".equals(state.getStatus())) {
      return forPublished(state);
    }
    if (state != null && !"draft".equals(state.getStatus())) {
      // A result is in progress (or being corrected): nothing is settled yet.
      return ResultVerification.Status.NONE;
    }
    return ResultVerification.classifyLegacy(signOff(challengeId), AuditCompetitionController.REQUIRED_CHECKS);
  }

  /** The public shape: level and date only, no names. */
  public static Map<String, Object> publicView(ResultVerification.Status s) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("level", s.level().code);
    m.put("since", s.since());
    return m;
  }

  private Optional<ResultVerification.AuditSignOff> signOff(String challengeId) {
    return reviews.findLatestFor(challengeId).stream().findFirst().map(this::toSignOff);
  }

  private ResultVerification.AuditSignOff toSignOff(AuditReviewEntity r) {
    Map<String, Object> checklist;
    try {
      checklist = r.getChecklist() == null || r.getChecklist().isBlank() ? Map.of()
          : mapper.readValue(r.getChecklist(), new TypeReference<Map<String, Object>>() {});
    } catch (Exception e) {
      checklist = Map.of();
    }
    return new ResultVerification.AuditSignOff(r.getStatus(), r.getSignOffBy(), r.getSignOffAt(),
        Boolean.TRUE.equals(r.getIsSample()), checklist);
  }
}
