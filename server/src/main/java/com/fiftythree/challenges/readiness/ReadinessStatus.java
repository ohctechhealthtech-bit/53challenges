package com.fiftythree.challenges.readiness;

import java.util.Locale;

/**
 * The status of one readiness requirement.
 *
 * <p>Only {@link #AUTO_VERIFIED}, {@link #MANUALLY_VERIFIED} and
 * {@link #NOT_APPLICABLE} satisfy a requirement. A requirement that is
 * {@code NOT_APPLICABLE} is left out of the readiness percentage entirely.
 */
public enum ReadinessStatus {
  AUTO_VERIFIED("Auto Verified"),
  MANUALLY_VERIFIED("Manually Verified"),
  PENDING_REVIEW("Pending Review"),
  ACTION_REQUIRED("Action Required"),
  FAILED("Failed"),
  EXPIRED("Expired"),
  NOT_APPLICABLE("N/A");

  private final String label;

  ReadinessStatus(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }

  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  public boolean satisfied() {
    return this == AUTO_VERIFIED || this == MANUALLY_VERIFIED || this == NOT_APPLICABLE;
  }

  public boolean verified() {
    return this == AUTO_VERIFIED || this == MANUALLY_VERIFIED;
  }

  /**
   * Credit towards the readiness percentage: verified counts in full, an item
   * waiting only on a reviewer counts half, anything else nothing.
   */
  public double credit() {
    return switch (this) {
      case AUTO_VERIFIED, MANUALLY_VERIFIED -> 1.0;
      case PENDING_REVIEW -> 0.5;
      default -> 0.0;
    };
  }

  /** The traffic-light colour the UI shows. */
  public String colour() {
    return switch (this) {
      case AUTO_VERIFIED, MANUALLY_VERIFIED -> "green";
      case PENDING_REVIEW -> "amber";
      case ACTION_REQUIRED, FAILED, EXPIRED -> "red";
      case NOT_APPLICABLE -> "grey";
    };
  }
}
