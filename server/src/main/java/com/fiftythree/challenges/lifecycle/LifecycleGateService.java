package com.fiftythree.challenges.lifecycle;

import com.fiftythree.challenges.signoff.HostSignoffService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Whether entering, voting or publishing is currently allowed for a challenge.
 *
 * <p>The rule (see {@link HostSignoffService}): a challenge an admin created
 * directly is not held — its dates decide when it opens and closes. A
 * challenge made from a host's request is held until the host signs it off
 * from their dashboard.
 *
 * <p>This replaced the admin "interim compliance gate" and the lifecycle
 * gate checks as the thing that holds challenges back. Those blocked every
 * challenge, including ones the 53 team created and runs itself, until an
 * admin cleared a legal checklist that nothing in the app could complete.
 *
 * <p>A failed lookup still blocks: "we could not tell whether the host has
 * signed off" must not open a challenge they have not approved.
 */
@Service
public class LifecycleGateService {

  private static final Logger log = LoggerFactory.getLogger(LifecycleGateService.class);

  private final HostSignoffService signoffs;

  public LifecycleGateService(HostSignoffService signoffs) {
    this.signoffs = signoffs;
  }

  /** Challenges hidden on this site take no entries or votes. */
  private com.fiftythree.challenges.hidden.HiddenChallenges hidden;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setHiddenChallenges(com.fiftythree.challenges.hidden.HiddenChallenges hidden) {
    this.hidden = hidden;
  }

  /** True when entries must be refused for this challenge. */
  public boolean isEntryBlocked(String challengeId) {
    return isBlocked(challengeId);
  }

  /** True when votes must be refused for this challenge. */
  public boolean isVoteBlocked(String challengeId) {
    return isBlocked(challengeId);
  }

  /** True when the challenge must not be published. */
  public boolean isPublishBlocked(String challengeId) {
    return isBlocked(challengeId);
  }

  private boolean isBlocked(String challengeId) {
    String cid = challengeId == null ? "" : challengeId.trim();
    if (cid.isEmpty()) {
      // No challenge means nothing can be verified, so nothing is permitted.
      return true;
    }
    if (hidden != null && hidden.isHidden(cid)) {
      return true;
    }
    try {
      return signoffs.isAwaiting(cid);
    } catch (Exception e) {
      log.error("Sign-off check failed for challenge {} — blocking. Cause: {}", cid, e.toString());
      return true;
    }
  }
}
