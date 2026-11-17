package com.fiftythree.challenges.misc;

import com.fiftythree.challenges.entity.AgeAttestationEntity;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Records a self-declared date of birth and applies the under-16 rule.
 *
 * <p>The under-16 rule is a child-safety control, not a product preference:
 * someone below that age must have an account created by a parent or guardian.
 * A blocked attempt is still written to {@code age_attestation} with status
 * {@code blocked_underage}, so the refusal is on record rather than leaving no
 * trace of it.
 *
 * <p>Shared by the places that ask for a date of birth — "Create account"
 * (through recordAgeGate) and the entry form — so there is no separate page
 * asking for it again.
 */
@Service
public class AgeAttestationService {

  public static final int MIN_SELF_REGISTER_AGE = 16;
  /** Above this, the date is a typo rather than a person. */
  private static final int MAX_PLAUSIBLE_AGE = 120;

  public static final String UNDERAGE_MESSAGE =
      "Accounts for people under 16 must be created by a parent or guardian.";

  private final AgeAttestationQueryRepository attestations;

  public AgeAttestationService(AgeAttestationQueryRepository attestations) {
    this.attestations = attestations;
  }

  /** What recording produced. {@code age} is null when the date was not a real date. */
  public record Result(Integer age, boolean blocked) {
    public boolean invalid() { return age == null; }
  }

  /** Validates the date, applies the rule, and writes the row either way. */
  public Result record(String email, String dateOfBirth) {
    Integer age = ageFrom(dateOfBirth);
    if (age == null) {
      return new Result(null, false);
    }
    boolean blocked = age < MIN_SELF_REGISTER_AGE;
    // Recorded before any refusal is returned, so an under-age attempt leaves
    // an audit trail even though the account is not allowed to continue.
    save(email, dateOfBirth.trim(), age, blocked ? "blocked_underage" : "confirmed");
    return new Result(age, blocked);
  }

  private void save(String email, String dob, int age, String status) {
    AgeAttestationEntity row = new AgeAttestationEntity();
    row.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    row.setEmail(email);
    row.setDateOfBirth(LocalDate.parse(dob));
    row.setAgeYears((double) age);
    row.setStatus(status);
    row.setUserId("");
    row.setCreatedDate(Instant.now());
    row.setUpdatedDate(Instant.now());
    row.setIsSample(false);
    attestations.save(row);
  }

  /**
   * Age in whole years from a YYYY-MM-DD date, or null when the input is not a
   * real date.
   *
   * <p>The format is checked strictly. {@code LocalDate.parse} rejects
   * "2010-02-30" outright, which is the behaviour wanted here: a gate that
   * quietly rolls an impossible date forward to a valid one would let a wrong
   * answer through. Ages are computed in UTC so the result does not depend on
   * the server's timezone.
   */
  static Integer ageFrom(String iso) {
    String s = iso == null ? "" : iso.trim();
    if (!s.matches("\\d{4}-\\d{2}-\\d{2}")) {
      return null;
    }
    try {
      LocalDate dob = LocalDate.parse(s);
      int age = Period.between(dob, LocalDate.now(ZoneOffset.UTC)).getYears();
      return age < 0 || age > MAX_PLAUSIBLE_AGE ? null : age;
    } catch (DateTimeParseException e) {
      return null;
    }
  }
}
