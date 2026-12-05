package com.fiftythree.challenges.readiness;

import java.util.Locale;

/**
 * The stages a competition moves through, in order. A stage may only be
 * entered when every critical requirement mapped to it, or to an earlier
 * stage, is satisfied.
 *
 * <p>The catalogue's statuses map onto these: {@code draft} is DRAFT (or one
 * of the pre-launch stages, kept in {@code readiness_stage}), {@code active}
 * is SUBMISSIONS_OPEN, {@code voting} is JUDGING_VOTING and publishing results
 * is RESULTS.
 */
public enum Stage {
  DRAFT("Draft"),
  COMING_SOON("Coming Soon"),
  EOI("Expressions of Interest"),
  REGISTRATION_OPEN("Registration Open"),
  SUBMISSIONS_OPEN("Submissions Open"),
  JUDGING_VOTING("Judging / Voting"),
  RESULTS("Results");

  private final String label;

  Stage(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }

  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  public static Stage parse(String s) {
    if (s == null || s.isBlank()) return DRAFT;
    try {
      return valueOf(s.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      return DRAFT;
    }
  }

  /** The stage a catalogue status stands for. */
  public static Stage forStatus(String status, String prelaunch) {
    return switch (status == null ? "" : status) {
      case "active" -> SUBMISSIONS_OPEN;
      case "voting", "judging" -> JUDGING_VOTING;
      case "completed", "archived" -> RESULTS;
      default -> {
        Stage p = parse(prelaunch);
        yield p.ordinal() <= REGISTRATION_OPEN.ordinal() ? p : DRAFT;
      }
    };
  }
}
