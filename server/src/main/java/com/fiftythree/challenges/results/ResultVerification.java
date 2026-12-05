package com.fiftythree.challenges.results;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * How well a challenge's published result is evidenced: the one rule set that
 * decides which badge (if any) a winner may carry anywhere on the platform.
 *
 * <p>Badges come only from records, never from a challenge's status:
 * <ul>
 *   <li><b>Independently audited</b>: the result is approved (below), and an
 *       independent audit was signed off for it: complete checklist, signed
 *       after this result version was approved, by someone who neither
 *       submitted nor approved it, and not a sample record.</li>
 *   <li><b>Verified</b>: the published version was submitted by one
 *       administrator and approved by a different one, both shown by the
 *       result's own audit log and matching the result row.</li>
 *   <li><b>Approved</b>: a recorded approval only, where a single-approver
 *       workflow is permitted. None is today: {@link ResultsService#approve}
 *       always needs a second administrator, so this level is never reached
 *       unless that changes.</li>
 *   <li><b>None</b>: anything else, including every unpublished result and
 *       historical winners with no approval records.</li>
 * </ul>
 *
 * <p>What leaves the server is the level and its date only, never who
 * submitted, approved or audited.
 */
public final class ResultVerification {

  private ResultVerification() {}

  public enum Level {
    INDEPENDENTLY_AUDITED("independently_audited"),
    VERIFIED("verified"),
    APPROVED("approved"),
    NONE("none");

    public final String code;

    Level(String code) {
      this.code = code;
    }
  }

  /** The audit's sign-off, as far as the badge needs it. */
  public record AuditSignOff(String status, String signedOffBy, Instant signedOffAt, boolean sample,
      Map<String, Object> checklist) {}

  /** A level and the date it was reached (approval or audit sign-off). */
  public record Status(Level level, Instant since) {
    public static final Status NONE = new Status(Level.NONE, null);
  }

  /**
   * @param state       the challenge's result row (may be null)
   * @param winnerCount winners recorded for the state's current result version
   * @param log         that challenge's result audit log (any order, any version)
   * @param audit       the latest independent-audit review, if any
   * @param requiredChecks checklist items an audit sign-off must have ticked
   * @param singleApproverPermitted whether a single-approver workflow applies
   */
  public static Status classify(ChallengeResultEntity state, int winnerCount, Collection<ResultAuditEntity> log,
      Optional<AuditSignOff> audit, Collection<String> requiredChecks, boolean singleApproverPermitted) {
    if (state == null || !"published".equals(state.getStatus()) || state.getPublishedAt() == null
        || state.getResultVersion() == null || winnerCount <= 0) {
      return Status.NONE;
    }
    int version = state.getResultVersion();
    Optional<ResultAuditEntity> submit = latest(log, version, "submit");
    Optional<ResultAuditEntity> approve = latest(log, version, "approve");
    String approver = nz(state.getApprovedBy());
    String submitter = nz(state.getSubmittedBy());

    // An approval counts only if the log records it, for this version, by the
    // administrator the result row names.
    boolean approved = approve.isPresent() && !approver.isEmpty() && state.getApprovedAt() != null
        && same(approve.get().getActor(), approver);
    if (!approved) {
      return Status.NONE;
    }
    boolean dual = submit.isPresent() && !submitter.isEmpty()
        && same(submit.get().getActor(), submitter)
        && !same(submitter, approver)
        && !submit.get().getAt().isAfter(approve.get().getAt());

    Level base = dual ? Level.VERIFIED : singleApproverPermitted ? Level.APPROVED : Level.NONE;
    if (base == Level.NONE) {
      return Status.NONE;
    }
    if (audit.isPresent() && auditCovers(audit.get(), state.getApprovedAt(), List.of(submitter, approver),
        requiredChecks)) {
      return new Status(Level.INDEPENDENTLY_AUDITED, audit.get().signedOffAt());
    }
    return new Status(base, state.getApprovedAt());
  }

  /**
   * A historical winner with no published result: only an independent audit
   * can evidence it. Without one there is no badge.
   */
  public static Status classifyLegacy(Optional<AuditSignOff> audit, Collection<String> requiredChecks) {
    if (audit.isPresent() && auditCovers(audit.get(), null, List.of(), requiredChecks)) {
      return new Status(Level.INDEPENDENTLY_AUDITED, audit.get().signedOffAt());
    }
    return Status.NONE;
  }

  static boolean auditCovers(AuditSignOff a, Instant approvedAt, List<String> notBy,
      Collection<String> requiredChecks) {
    if (!"signed_off".equals(a.status()) || a.sample() || a.signedOffAt() == null
        || nz(a.signedOffBy()).isEmpty()) {
      return false;
    }
    // Signed before this version was approved: it audited something else (an
    // earlier version, or a result since corrected).
    if (approvedAt != null && a.signedOffAt().isBefore(approvedAt)) {
      return false;
    }
    for (String person : notBy) {
      if (!nz(person).isEmpty() && same(person, a.signedOffBy())) {
        return false;
      }
    }
    Map<String, Object> checklist = a.checklist() == null ? Map.of() : a.checklist();
    for (String k : requiredChecks) {
      if (!truthy(checklist.get(k))) {
        return false;
      }
    }
    return true;
  }

  private static Optional<ResultAuditEntity> latest(Collection<ResultAuditEntity> log, int version, String action) {
    return log.stream()
        .filter(a -> a.getResultVersion() != null && a.getResultVersion() == version)
        .filter(a -> action.equals(a.getAction()) && a.getAt() != null)
        .max(Comparator.comparing(ResultAuditEntity::getAt));
  }

  /** The same test the audit sign-off itself applies to a checklist item. */
  private static boolean truthy(Object v) {
    return Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v));
  }

  private static boolean same(String a, String b) {
    return nz(a).trim().toLowerCase(Locale.ROOT).equals(nz(b).trim().toLowerCase(Locale.ROOT));
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
