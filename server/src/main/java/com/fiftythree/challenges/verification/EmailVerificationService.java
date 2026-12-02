package com.fiftythree.challenges.verification;

import com.fiftythree.challenges.entity.EmailVerificationEntity;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Email one-time codes, sent and checked here (migration/REMOVE-BASE44.md,
 * Phase 3; they used to come from the main 53 site's {@code emailOtp}).
 *
 * <p>A 6-digit code is emailed through {@link MailService} and stored only as
 * a SHA-256 hash. It lasts {@link #CODE_TTL}, allows {@link #MAX_ATTEMPTS}
 * tries, and an address can ask for {@link #SENDS_PER_WINDOW} codes per
 * quarter hour. A correct code turns into a random verification token that
 * the submission functions require as proof, and consume once used.
 */
@Service
public class EmailVerificationService {

  private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);

  private static final Pattern EMAIL =
      Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$");
  private static final int CODE_LENGTH = 6;
  static final Duration CODE_TTL = Duration.ofMinutes(15);
  static final int MAX_ATTEMPTS = 5;
  static final int SENDS_PER_WINDOW = 5;
  /** How long a confirmed address stays usable for the submission it was for. */
  private static final Duration TOKEN_TTL = Duration.ofMinutes(40);
  private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

  /** What each purpose is called in the email. */
  private static final Map<String, String> PURPOSE_TEXT = Map.of(
      "challenge_entry", "your challenge entry",
      "guardian_consent", "a guardian consent",
      "sponsor_application", "your sponsor application",
      "judge_application", "your judge application",
      "host_application", "your host application");


  private final EmailVerificationQueryRepository repository;
  private final com.fiftythree.challenges.mail.MailService mail;
  private final com.fiftythree.challenges.support.RateLimiter sends =
      new com.fiftythree.challenges.support.RateLimiter(SENDS_PER_WINDOW, Duration.ofMinutes(15));

  public EmailVerificationService(EmailVerificationQueryRepository repository,
      com.fiftythree.challenges.mail.MailService mail) {
    this.repository = repository;
    this.mail = mail;
  }

  /** Emails a fresh code. Earlier unconfirmed codes for the same purpose stop working. */
  public Map<String, Object> send(String email, String purpose) {
    String to = norm(email);
    if (!EMAIL.matcher(to).matches()) {
      throw new IllegalArgumentException("Please enter a valid email address");
    }
    if (!isKnownPurpose(purpose)) {
      throw new IllegalArgumentException("Unknown verification purpose");
    }
    if (!sends.allow(to)) {
      throw new IllegalStateException("Too many codes requested. Please wait a few minutes and try again.");
    }
    if (mail == null || !mail.isConfigured()) {
      log.error("Verification code for {} not sent: outbound mail is not configured", to);
      throw new IllegalStateException("We can't send emails right now. Please try again later.");
    }
    Instant now = Instant.now();
    for (EmailVerificationEntity old : repository.findRecentForEmail(to, purpose)) {
      if (!Boolean.TRUE.equals(old.getVerified()) && old.getExpiresAt() != null && old.getExpiresAt().isAfter(now)) {
        old.setExpiresAt(now);
        old.setUpdatedDate(now);
        repository.save(old);
      }
    }
    String code = String.format("%06d", RANDOM.nextInt(1_000_000));
    EmailVerificationEntity row = new EmailVerificationEntity();
    row.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    row.setEmail(to);
    row.setPurpose(purpose);
    row.setCode(sha256(code));
    row.setAttempts(0d);
    row.setVerified(false);
    row.setConsumed(false);
    row.setExpiresAt(now.plus(CODE_TTL));
    row.setCreatedDate(now);
    row.setUpdatedDate(now);
    row.setIsSample(false);
    repository.save(row);

    String what = PURPOSE_TEXT.getOrDefault(purpose, "53 Challenges");
    String error = mail.trySend(to, "Your 53 Challenges code: " + code,
        "Your code to confirm this email address for " + what + " is:\n\n    " + code + "\n\n"
            + "It works for " + CODE_TTL.toMinutes() + " minutes. If you didn't ask for it, ignore this email.\n\n"
            + "53 Challenges");
    if (error != null) {
      log.warn("Verification code mail to {} failed: {}", to, error);
      throw new IllegalStateException("We couldn't send the code. Please try again shortly.");
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("expires_at", row.getExpiresAt().toString());
    return out;
  }

  /**
   * Checks a code and, on success, returns a verification token for the
   * submission it was requested for.
   */
  public Map<String, Object> confirm(String email, String purpose, String code) {
    String to = norm(email);
    String clean = code == null ? "" : code.trim();
    if (clean.length() != CODE_LENGTH || !clean.chars().allMatch(Character::isDigit)) {
      return Map.of("error", "Please enter the 6-digit code from the email.");
    }
    Instant now = Instant.now();
    EmailVerificationEntity row = repository.findRecentForEmail(to, purpose).stream()
        .filter(r -> !Boolean.TRUE.equals(r.getVerified()))
        .filter(r -> r.getExpiresAt() != null && r.getExpiresAt().isAfter(now))
        .findFirst().orElse(null);
    if (row == null) {
      return Map.of("error", "That code has expired. Please request a new one.");
    }
    int attempts = row.getAttempts() == null ? 0 : row.getAttempts().intValue();
    if (attempts >= MAX_ATTEMPTS) {
      return Map.of("error", "Too many wrong codes. Please request a new one.");
    }
    boolean matches = java.security.MessageDigest.isEqual(
        sha256(clean).getBytes(StandardCharsets.UTF_8),
        String.valueOf(row.getCode()).getBytes(StandardCharsets.UTF_8));
    if (!matches) {
      row.setAttempts((double) (attempts + 1));
      row.setUpdatedDate(now);
      repository.save(row);
      return Map.of("error", attempts + 1 >= MAX_ATTEMPTS
          ? "Too many wrong codes. Please request a new one."
          : "That code isn't right. Please check the email and try again.");
    }
    byte[] raw = new byte[32];
    RANDOM.nextBytes(raw);
    String token = "ev_" + HexFormat.of().formatHex(raw);
    row.setToken(token);
    row.setVerified(true);
    row.setVerifiedAt(now);
    row.setExpiresAt(now.plus(TOKEN_TTL));
    row.setUpdatedDate(now);
    repository.save(row);
    log.info("Email verified for purpose {}", purpose);
    return Map.of("success", true, "verification_token", token);
  }

  /**
   * Verifies a token WITHOUT consuming it, returning the row so the caller can
   * consume it once the work has actually succeeded.
   *
   * <p>Consuming up front is the tempting shortcut and it is wrong: if the
   * submission then fails for any other reason, the entrant is left unable to
   * retry and unable to request a new code, because their address is already
   * verified. That failure mode has been seen on this project.
   *
   * @throws IllegalStateException with a message naming the actual cause
   */
  public EmailVerificationEntity check(String email, String purpose, String token) {
    String to = norm(email);
    String tok = token == null ? "" : token.trim();
    if (tok.isEmpty()) {
      throw new IllegalStateException("Please verify your email address first.");
    }

    List<EmailVerificationEntity> rows = repository.findUsable(to, purpose, tok);
    if (!rows.isEmpty()) {
      EmailVerificationEntity row = rows.get(0);
      if (row.getExpiresAt() != null && row.getExpiresAt().isBefore(Instant.now())) {
        throw new IllegalStateException(
            "That verification has expired. Please request a new code.");
      }
      return row;
    }

    // Work out WHICH condition failed. One opaque message for five different
    // causes sends people to request a new code when the real problem is a
    // token issued for a different address — which a new code will not fix.
    List<EmailVerificationEntity> forEmail = repository.findRecentForEmail(to, purpose);
    List<EmailVerificationEntity> byToken = forEmail.stream()
        .filter(r -> tok.equals(r.getToken() == null ? "" : r.getToken().trim()))
        .toList();

    String reason;
    if (forEmail.isEmpty()) {
      reason = "no_verification_for_this_email";
    } else if (byToken.isEmpty()) {
      reason = "token_belongs_to_a_different_address";
    } else if (byToken.stream().allMatch(r -> Boolean.TRUE.equals(r.getConsumed()))) {
      reason = "token_already_used";
    } else if (byToken.stream().noneMatch(r -> Boolean.TRUE.equals(r.getVerified()))) {
      reason = "code_never_confirmed";
    } else {
      reason = "unknown";
    }

    log.info("checkEmailVerified miss: email={} purpose={} reason={} rowsForEmail={} rowsForToken={}",
        to, purpose, reason, forEmail.size(), byToken.size());

    throw new IllegalStateException(
        "Email verification could not be confirmed. Please request a new code. [" + reason + "]");
  }

  /** Marks a row from {@link #check} as used. Call only once the work succeeded. */
  public void consume(EmailVerificationEntity row) {
    if (row == null || row.getId() == null) {
      return;
    }
    row.setConsumed(true);
    row.setUpdatedDate(Instant.now());
    repository.save(row);
  }

  public boolean isKnownPurpose(String purpose) {
    return PURPOSE_TEXT.containsKey(purpose);
  }

  // ------------------------------------------------------------------ plumbing

  private static String sha256(String value) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      // Cannot happen: SHA-256 is required of every JVM.
      throw new IllegalStateException(e);
    }
  }

  private static String norm(String v) {
    return v == null ? "" : v.trim().toLowerCase();
  }
}
