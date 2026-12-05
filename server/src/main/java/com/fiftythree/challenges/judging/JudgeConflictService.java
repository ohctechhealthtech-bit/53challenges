package com.fiftythree.challenges.judging;

import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Conflict of interest: a judge of a challenge may not take part in it as a
 * participant. They cannot enter it and cannot vote in it (public or
 * tie-break vote), because they help decide who wins.
 *
 * <p>A person judges a challenge while they hold a judge assignment on it that
 * is still live: invited and not yet answered ({@code pending}), accepted, or
 * an older {@code active} record. A declined or withdrawn invitation ends it.
 */
@Service
public class JudgeConflictService {

  public static final String MESSAGE =
      "You're judging this challenge, so you can't enter it or vote in it.";

  private static final Set<String> LIVE = Set.of("pending", "accepted", "active");

  private final CompetitionAssignmentQueryRepository assignments;

  public JudgeConflictService(CompetitionAssignmentQueryRepository assignments) {
    this.assignments = assignments;
  }

  /** Whether {@code email} is a judge on {@code challengeId}. */
  public boolean judges(String challengeId, String email) {
    if (challengeId == null || challengeId.isBlank() || email == null || email.isBlank()) {
      return false;
    }
    String e = email.trim().toLowerCase(Locale.ROOT);
    for (CompetitionAssignmentEntity a : assignments.findAllFor(challengeId, e)) {
      if (isJudgeRole(a.getRole()) && LIVE.contains(lower(a.getStatus()))) {
        return true;
      }
    }
    return false;
  }

  /** Blank is a judge: the role column was added after the first invitations. */
  private static boolean isJudgeRole(String role) {
    String r = lower(role);
    return r.isEmpty() || r.contains("judge");
  }

  private static String lower(String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }
}
