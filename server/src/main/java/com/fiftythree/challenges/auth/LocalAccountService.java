package com.fiftythree.challenges.auth;

import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.support.RateLimiter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * "Create account": sign-up with an emailed code, sent through our own mail
 * server (SES), and the password kept here as a BCrypt hash.
 *
 * <p>Replaces the Base44 platform's register / verify-otp, whose codes came
 * from Base44's mailer — late or not at all — and whose token nothing in this
 * app could read, so every new account landed signed out.
 *
 * <p>A row is written when the code is requested. It is a usable account only
 * once the code has been confirmed; until then it is a pending sign-up, and a
 * fresh "Create account" for the same address replaces it.
 */
@Service
public class LocalAccountService {

  private static final Logger log = LoggerFactory.getLogger(LocalAccountService.class);

  private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$");
  static final int MIN_PASSWORD = 8;
  static final Duration CODE_TTL = Duration.ofMinutes(15);
  static final Duration RESEND_GAP = Duration.ofSeconds(60);
  static final int MAX_ATTEMPTS = 5;
  /** Matches what the reset page tells people. */
  static final Duration RESET_TTL = Duration.ofMinutes(30);
  /**
   * Marks a reset token as ours, so a link from the main 53 site's own reset
   * email is still passed to it untouched.
   */
  static final String RESET_PREFIX = "la_";

  private static final SecureRandom RANDOM = new SecureRandom();
  // Cost 12 for new hashes; existing cost-10 hashes still verify.
  private static final BCryptPasswordEncoder BCRYPT = new BCryptPasswordEncoder(12);
  /** BCrypt reads at most 72 bytes; a cap also stops huge inputs being hashed. */
  static final int MAX_PASSWORD = 128;
  /**
   * Compared against when there is no account, so a wrong address takes as
   * long to refuse as a wrong password and response time does not reveal
   * which addresses are registered.
   */
  private static final String DUMMY_HASH = BCRYPT.encode("not-a-real-password");

  private final LocalAccountRepository accounts;
  private final MailService mail;
  private final Clock clock;
  private final String siteUrl;
  /** Reset emails per address. Asking more often than this sends nothing, silently. */
  private final RateLimiter resets = new RateLimiter(3, Duration.ofHours(1));
  /** Codes emailed per address. Stops the form being used to flood an inbox. */
  private final RateLimiter sends = new RateLimiter(5, Duration.ofHours(1));

  @Autowired
  public LocalAccountService(LocalAccountRepository accounts, MailService mail,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this(accounts, mail, Clock.systemUTC(), siteUrl);
  }

  LocalAccountService(LocalAccountRepository accounts, MailService mail, Clock clock, String siteUrl) {
    this.accounts = accounts;
    this.mail = mail;
    this.clock = clock;
    // Configured, never taken from the request: a link in an email we send
    // must not point wherever the caller's headers said.
    this.siteUrl = (siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.trim())
        .replaceAll("/+$", "");
  }

  /** What a sign-up step produced: a person, or an error to show them, with its status. */
  public record Outcome(int status, String error, com.fiftythree.challenges.auth.AuthenticatedUser user) {
    static Outcome ok() { return new Outcome(200, null, null); }
    static Outcome signedIn(com.fiftythree.challenges.auth.AuthenticatedUser user) { return new Outcome(200, null, user); }
    static Outcome fail(int status, String error) { return new Outcome(status, error, null); }
    public boolean succeeded() { return error == null; }
  }

  /** Starts a sign-up: records the pending account and emails a code. */
  public Outcome register(String rawEmail, String password, String fullName) {
    String email = norm(rawEmail);
    if (!EMAIL.matcher(email).matches()) {
      return Outcome.fail(400, "Please enter a valid email address.");
    }
    if (password == null || password.length() < MIN_PASSWORD) {
      return Outcome.fail(400, "Password must be at least " + MIN_PASSWORD + " characters.");
    }
    if (password.length() > MAX_PASSWORD) {
      return Outcome.fail(400, "Password must be at most " + MAX_PASSWORD + " characters.");
    }

    Optional<LocalAccountEntity> existing = accounts.findByEmail(email);
    if (existing.isPresent() && existing.get().isEmailVerified()) {
      return Outcome.fail(409, "An account with this email already exists. Please sign in instead.");
    }

    Instant now = clock.instant();
    LocalAccountEntity account = existing.orElseGet(() -> {
      LocalAccountEntity fresh = new LocalAccountEntity();
      fresh.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
      fresh.setEmail(email);
      fresh.setCreatedDate(now);
      return fresh;
    });
    Outcome wait = tooSoon(account, now);
    if (wait != null) {
      return wait;
    }
    // A repeated "Create account" for an unconfirmed address takes the newest
    // password: the person may have mistyped it the first time.
    account.setPasswordHash(BCRYPT.encode(password));
    if (fullName != null && !fullName.isBlank()) {
      account.setFullName(fullName.trim());
    }
    return sendCode(account, now);
  }

  /** Emails a new code for a sign-up that has not been confirmed yet. */
  public Outcome resend(String rawEmail) {
    String email = norm(rawEmail);
    Optional<LocalAccountEntity> existing = accounts.findByEmail(email);
    if (existing.isEmpty()) {
      return Outcome.fail(404, "We couldn't find that sign-up. Please start again.");
    }
    if (existing.get().isEmailVerified()) {
      return Outcome.fail(409, "This email is already verified. Please sign in.");
    }
    Instant now = clock.instant();
    Outcome wait = tooSoon(existing.get(), now);
    return wait != null ? wait : sendCode(existing.get(), now);
  }

  /**
   * Confirms the emailed code; on success the account is usable and the person is signed in.
   *
   * <p>The password is asked for again because a pending sign-up can be
   * replaced by anyone who types the same address. Without this, someone could
   * re-submit your address with their own password, and when you entered the
   * code that arrived in your inbox you would be confirming their password.
   */
  public Outcome verify(String rawEmail, String rawCode, String password) {
    String email = norm(rawEmail);
    String code = rawCode == null ? "" : rawCode.replaceAll("\\D", "");
    if (code.length() != 6) {
      return Outcome.fail(400, "Please enter the 6-digit code from the email.");
    }
    Optional<LocalAccountEntity> existing = accounts.findByEmail(email);
    if (existing.isEmpty()) {
      return Outcome.fail(404, "We couldn't find that sign-up. Please start again.");
    }
    LocalAccountEntity account = existing.get();
    if (account.isEmailVerified()) {
      return Outcome.fail(409, "This email is already verified. Please sign in.");
    }
    Instant now = clock.instant();
    if (account.getCodeHash() == null || account.getCodeExpiresAt() == null
        || account.getCodeExpiresAt().isBefore(now)) {
      return Outcome.fail(410, "That code has expired. Tap Resend for a new one.");
    }
    if (account.getCodeAttempts() >= MAX_ATTEMPTS) {
      return Outcome.fail(429, "Too many incorrect attempts. Tap Resend for a new code.");
    }
    if (password == null || !BCRYPT.matches(password, account.getPasswordHash())) {
      return Outcome.fail(409, "This sign-up was restarted with a different password. Please start again.");
    }
    if (!MessageDigest.isEqual(
        account.getCodeHash().getBytes(StandardCharsets.UTF_8),
        codeHash(email, code).getBytes(StandardCharsets.UTF_8))) {
      account.setCodeAttempts(account.getCodeAttempts() + 1);
      account.setUpdatedDate(now);
      accounts.save(account);
      return Outcome.fail(401, "That code is incorrect. Please check the email and try again.");
    }

    account.setEmailVerified(true);
    account.setVerifiedAt(now);
    account.setCodeHash(null);
    account.setCodeExpiresAt(null);
    account.setCodeAttempts(0);
    account.setUpdatedDate(now);
    accounts.save(account);
    log.info("Local account verified: {}", email);
    return Outcome.signedIn(identity(account));
  }

  /** A confirmed account whose password matches, or empty. */
  public Optional<com.fiftythree.challenges.auth.AuthenticatedUser> login(String rawEmail, String password) {
    if (password == null || password.isEmpty()) {
      return Optional.empty();
    }
    Optional<LocalAccountEntity> account = accounts.findByEmail(norm(rawEmail))
        .filter(LocalAccountEntity::isEmailVerified);
    boolean matches = checkPassword(password,
        account.map(LocalAccountEntity::getPasswordHash).orElse(DUMMY_HASH));
    return matches && account.isPresent() ? Optional.of(identity(account.get())) : Optional.empty();
  }

  /** Thrown when sign-in is too busy to check a password in time; answered 503, not 401. */
  public static final class LoginBusyException extends RuntimeException {
    public LoginBusyException() {
      super("Sign-in is busy");
    }
  }

  /**
   * How many BCrypt checks may run at once. Each takes about a quarter of a
   * second of one core by design (cost 12). Uncapped, a burst of sign-ins
   * puts every core on hashing and the whole site slows for everyone, guests
   * included. Capped at one fewer than the cores, a burst queues here
   * instead, and the rest of the site keeps a core.
   */
  private static final java.util.concurrent.Semaphore HASHING = new java.util.concurrent.Semaphore(
      Math.max(1, Runtime.getRuntime().availableProcessors() - 1), true);

  private static boolean checkPassword(String password, String hash) {
    boolean acquired;
    try {
      acquired = HASHING.tryAcquire(15, java.util.concurrent.TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new LoginBusyException();
    }
    if (!acquired) {
      throw new LoginBusyException();
    }
    try {
      return BCRYPT.matches(password, hash);
    } finally {
      HASHING.release();
    }
  }

  /**
   * Sign-in with an address Google has verified (see GoogleIdTokenVerifier).
   *
   * <p>A confirmed account is simply signed in. An unfinished sign-up is
   * confirmed, since Google has just proved the person owns the address;
   * the password typed at that unfinished sign-up is discarded (it may have
   * been set by someone else). A new person gets an account with a
   * random password nobody knows; "Forgot password" sets one if they ever
   * want to sign in without Google.
   */
  public Optional<com.fiftythree.challenges.auth.AuthenticatedUser> signInWithVerifiedEmail(String rawEmail, String fullName) {
    String email = norm(rawEmail);
    if (!EMAIL.matcher(email).matches()) {
      return Optional.empty();
    }
    Instant now = clock.instant();
    LocalAccountEntity account = accounts.findByEmail(email).orElseGet(() -> {
      LocalAccountEntity fresh = new LocalAccountEntity();
      fresh.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
      fresh.setEmail(email);
      fresh.setCreatedDate(now);
      byte[] secret = new byte[32];
      RANDOM.nextBytes(secret);
      fresh.setPasswordHash(BCRYPT.encode(java.util.Base64.getEncoder().encodeToString(secret)));
      return fresh;
    });
    if (fullName != null && !fullName.isBlank() && (account.getFullName() == null || account.getFullName().isBlank())) {
      account.setFullName(fullName.trim());
    }
    if (!account.isEmailVerified()) {
      // Never verified means nobody has proved they own this address — so a
      // password set on it may be someone else's (register with a victim's
      // email, wait for them to use Google). Throw that password away.
      byte[] reset = new byte[32];
      RANDOM.nextBytes(reset);
      account.setPasswordHash(BCRYPT.encode(java.util.Base64.getEncoder().encodeToString(reset)));
      account.setEmailVerified(true);
      account.setVerifiedAt(now);
      account.setCodeHash(null);
      account.setCodeExpiresAt(null);
      account.setCodeAttempts(0);
    }
    account.setUpdatedDate(now);
    accounts.save(account);
    log.info("Signed in with Google: {}", email);
    return Optional.of(identity(account));
  }

  // ─────────────────────── accounts made for people ───────────────────────

  private static final String TEMP_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";

  /**
   * Gives someone who applied (e.g. as a sponsor) a sign-in for this site.
   *
   * <p>Only for an address with no confirmed account here; returns the
   * temporary password to email them, or empty when they already have one.
   * The address counts as verified because the application form confirmed it
   * with an emailed code before it could be submitted.
   */
  public Optional<String> provisionWithTemporaryPassword(String rawEmail, String fullName) {
    String email = norm(rawEmail);
    if (!EMAIL.matcher(email).matches()) {
      return Optional.empty();
    }
    Optional<LocalAccountEntity> existing = accounts.findByEmail(email);
    if (existing.isPresent() && existing.get().isEmailVerified()) {
      return Optional.empty();
    }
    StringBuilder pw = new StringBuilder("53-");
    for (int i = 0; i < 10; i++) {
      pw.append(TEMP_ALPHABET.charAt(RANDOM.nextInt(TEMP_ALPHABET.length())));
    }
    String temporary = pw.toString();
    Instant now = clock.instant();
    LocalAccountEntity account = existing.orElseGet(() -> {
      LocalAccountEntity fresh = new LocalAccountEntity();
      fresh.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
      fresh.setEmail(email);
      fresh.setCreatedDate(now);
      return fresh;
    });
    account.setPasswordHash(BCRYPT.encode(temporary));
    if (fullName != null && !fullName.isBlank() && (account.getFullName() == null || account.getFullName().isBlank())) {
      account.setFullName(fullName.trim());
    }
    account.setEmailVerified(true);
    account.setVerifiedAt(now);
    account.setCodeHash(null);
    account.setCodeExpiresAt(null);
    account.setCodeAttempts(0);
    account.setUpdatedDate(now);
    accounts.save(account);
    log.info("Account provisioned with a temporary password for {}", email);
    return Optional.of(temporary);
  }

  /** How long an invitation link (a login made for someone) stays usable. */
  static final Duration INVITE_TTL = Duration.ofDays(7);

  /**
   * Makes a login for someone who used the site without one (an adult
   * entrant, a judge applicant, a host) and emails them a link to set their
   * password. Using the link confirms the email; until then the login cannot
   * be signed in to. Does nothing for an address that already has a login.
   * Never call it for someone under 16 (accounts for them are made by a
   * parent or guardian).
   *
   * @return true when a login was made and the email went out
   */
  public boolean inviteContact(String rawEmail, String fullName) {
    String email = norm(rawEmail);
    if (!EMAIL.matcher(email).matches() || accounts.findByEmail(email).isPresent()) {
      return false;
    }
    if (!mail.isConfigured()) {
      log.warn("No login made for {}: outbound mail is not configured", email);
      return false;
    }
    Instant now = clock.instant();
    LocalAccountEntity account = new LocalAccountEntity();
    account.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    account.setEmail(email);
    account.setCreatedDate(now);
    byte[] secret = new byte[32];
    RANDOM.nextBytes(secret);
    account.setPasswordHash(BCRYPT.encode(java.util.Base64.getEncoder().encodeToString(secret)));
    if (fullName != null && !fullName.isBlank()) {
      account.setFullName(fullName.trim());
    }
    account.setEmailVerified(false);
    byte[] raw = new byte[32];
    RANDOM.nextBytes(raw);
    String token = RESET_PREFIX + HexFormat.of().formatHex(raw);
    account.setResetTokenHash(sha256(token));
    account.setResetExpiresAt(now.plus(INVITE_TTL));
    account.setUpdatedDate(now);
    accounts.save(account);

    String name = fullName == null || fullName.isBlank() ? "there" : fullName.trim();
    boolean sent = mail.send(email, "Your 53 Challenges login is ready",
        "Hi " + name + ",\n\n"
            + "You've taken part in 53 Challenges, so we've made a login for you with this email "
            + "address. Choose your password here to start using it (the link works once, for "
            + INVITE_TTL.toDays() + " days):\n"
            + siteUrl + "/reset-password?token=" + token + "\n\n"
            + "With a login you can follow your entries, votes and applications in one place. "
            + "If the link has expired, use \"Forgot password\" on " + siteUrl + "/login.\n\n"
            + "— The 53 Challenges team");
    if (!sent) {
      log.warn("Login made for {} but the invitation email did not go out", email);
      return false;
    }
    log.info("Login made for {}; invitation sent", email);
    return true;
  }

  /** The name given when the account was made, if any. */
  public Optional<String> fullNameOf(String rawEmail) {
    return accounts.findByEmail(norm(rawEmail)).map(LocalAccountEntity::getFullName)
        .filter(n -> n != null && !n.isBlank()).map(String::trim);
  }

  /** Whether this address has a confirmed account on this site. */
  public boolean hasConfirmedAccount(String rawEmail) {
    return ownsAccount(rawEmail);
  }

  // ─────────────────────────── forgot password ───────────────────────────

  /** Whether "forgot password" for this address is ours to answer. */
  public boolean ownsAccount(String rawEmail) {
    return accounts.findByEmail(norm(rawEmail)).filter(LocalAccountEntity::isEmailVerified).isPresent();
  }

  /** Whether a reset link was issued here rather than by the main 53 site. */
  public static boolean isLocalResetToken(String token) {
    return token != null && token.trim().startsWith(RESET_PREFIX);
  }

  /** The reply to a reset request for an address with no account. */
  public static final String NO_ACCOUNT =
      "No account was found with this email address. Please create a new account.";

  /**
   * Emails a reset link for a confirmed account. Replaces any earlier link.
   * An address over its limit gets nothing and is told nothing different, so
   * the form cannot be used to flood an inbox.
   */
  public Outcome requestReset(String rawEmail) {
    return requestReset(rawEmail, false);
  }

  /**
   * As {@link #requestReset(String)}; {@code byAdmin} when an admin sends it
   * from user management to someone listed there without a login (an
   * entrant, sponsor, judge, enquirer or host): the link lets them set a
   * password, which makes the login. The admin vouches for the person, so
   * the user-table check that limits the public form does not apply.
   */
  public Outcome requestReset(String rawEmail, boolean byAdmin) {
    String email = norm(rawEmail);
    Optional<LocalAccountEntity> found =
        accounts.findByEmail(email).filter(LocalAccountEntity::isEmailVerified);
    if (found.isEmpty() && email.contains("@") && (byAdmin || isExistingMember(email))) {
      // Someone who joined before sign-in moved here (their password stayed
      // on the old platform): the emailed link lets them set one. Limited to
      // addresses already in this site's user table, so it is not a way
      // round the age check at sign-up.
      found = Optional.of(accounts.findByEmail(email).orElseGet(() -> {
        LocalAccountEntity fresh = new LocalAccountEntity();
        fresh.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
        fresh.setEmail(email);
        fresh.setCreatedDate(clock.instant());
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        fresh.setPasswordHash(BCRYPT.encode(java.util.Base64.getEncoder().encodeToString(secret)));
        return fresh;
      }));
    }
    if (found.isEmpty()) {
      // Said plainly, so someone without an account is sent to sign up
      // rather than waiting for an email that never comes. Lookups are
      // limited per IP address by the caller.
      return Outcome.fail(404, NO_ACCOUNT);
    }
    LocalAccountEntity account = found.get();
    if (!mail.isConfigured()) {
      log.error("Reset link for {} not sent: outbound mail is not configured", account.getEmail());
      return Outcome.fail(503, "We can't send emails right now. Please try again later.");
    }
    if (!resets.allow(account.getEmail())) {
      return Outcome.ok();
    }
    byte[] raw = new byte[32];
    RANDOM.nextBytes(raw);
    String token = RESET_PREFIX + HexFormat.of().formatHex(raw);
    Instant now = clock.instant();
    account.setResetTokenHash(sha256(token));
    account.setResetExpiresAt(now.plus(RESET_TTL));
    account.setUpdatedDate(now);
    accounts.save(account);

    boolean sent = mail.send(account.getEmail(), "Reset your 53 Challenges password",
        "Someone asked to reset the password for your 53 Challenges account.\n\n"
            + "Choose a new password here (the link works once, for "
            + RESET_TTL.toMinutes() + " minutes):\n"
            + siteUrl + "/reset-password?token=" + token + "\n\n"
            + "If it wasn't you, ignore this email and your password stays as it is.");
    if (!sent) {
      return Outcome.fail(502, "We couldn't send the reset email. Please try again shortly.");
    }
    return Outcome.ok();
  }

  /** Whether a reset link can still be used, without using it. */
  public Outcome checkReset(String token) {
    return usableReset(token).isPresent()
        ? Outcome.ok()
        : Outcome.fail(410, "This password reset link has expired or was already used. Please request a new one.");
  }

  /** Sets the new password and retires the link. */
  public Outcome completeReset(String token, String newPassword) {
    if (newPassword == null || newPassword.length() < MIN_PASSWORD) {
      return Outcome.fail(400, "Password must be at least " + MIN_PASSWORD + " characters.");
    }
    if (newPassword.length() > MAX_PASSWORD) {
      return Outcome.fail(400, "Password must be at most " + MAX_PASSWORD + " characters.");
    }
    Optional<LocalAccountEntity> found = usableReset(token);
    if (found.isEmpty()) {
      return Outcome.fail(410, "This password reset link has expired or was already used. Please request a new one.");
    }
    LocalAccountEntity account = found.get();
    Instant now = clock.instant();
    account.setPasswordHash(BCRYPT.encode(newPassword));
    if (!account.isEmailVerified()) {
      // A member claiming their account: the link proved the address. Any
      // half-finished sign-up code on it is discarded.
      account.setEmailVerified(true);
      account.setVerifiedAt(now);
      account.setCodeHash(null);
      account.setCodeExpiresAt(null);
      account.setCodeAttempts(0);
    }
    account.setResetTokenHash(null);
    account.setResetExpiresAt(null);
    account.setUpdatedDate(now);
    accounts.save(account);
    // A new password signs the account out everywhere: whoever prompted the
    // reset may be holding a stolen session.
    if (revocations != null) {
      revocations.revokeAll(account.getEmail());
    }
    log.info("Local account password reset: {}", account.getEmail());
    return Outcome.ok();
  }

  private com.fiftythree.challenges.security.SessionRevocations revocations;
  private com.fiftythree.challenges.user.UserRepository members;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setMembers(com.fiftythree.challenges.user.UserRepository members) {
    this.members = members;
  }

  /** Whether this address belongs to someone already in this site's user table. */
  private boolean isExistingMember(String email) {
    try {
      return members != null && members.findIdByEmail(email).isPresent();
    } catch (Exception e) {
      log.warn("Member lookup failed: {}", e.toString());
      return false;
    }
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setRevocations(com.fiftythree.challenges.security.SessionRevocations revocations) {
    this.revocations = revocations;
  }

  private Optional<LocalAccountEntity> usableReset(String token) {
    if (!isLocalResetToken(token)) {
      return Optional.empty();
    }
    Instant now = clock.instant();
    // Not filtered on isEmailVerified: a reset link only ever goes to the
    // account's address, so using it proves the address (see completeReset).
    return accounts.findByResetTokenHash(sha256(token.trim()))
        .filter(a -> a.getResetExpiresAt() != null && a.getResetExpiresAt().isAfter(now));
  }

  // ─────────────────────────────── helpers ───────────────────────────────

  private Outcome tooSoon(LocalAccountEntity account, Instant now) {
    if (account.getCodeSentAt() != null && account.getCodeSentAt().plus(RESEND_GAP).isAfter(now)) {
      return Outcome.fail(429, "Please wait a minute before requesting another code.");
    }
    return null;
  }

  private Outcome sendCode(LocalAccountEntity account, Instant now) {
    if (!mail.isConfigured()) {
      log.error("Sign-up code for {} not sent: outbound mail is not configured", account.getEmail());
      return Outcome.fail(503, "We can't send verification emails right now. Please try again later.");
    }
    if (!sends.allow(account.getEmail())) {
      return Outcome.fail(429, "Too many codes requested for this email. Please try again in an hour.");
    }
    String code = String.format("%06d", RANDOM.nextInt(1_000_000));
    account.setCodeHash(codeHash(account.getEmail(), code));
    account.setCodeExpiresAt(now.plus(CODE_TTL));
    account.setCodeSentAt(now);
    account.setCodeAttempts(0);
    account.setUpdatedDate(now);
    accounts.save(account);

    boolean sent = mail.send(account.getEmail(), "Your 53 Challenges verification code",
        code + " is your 53 Challenges verification code.\n\n"
            + "Enter it on the sign-up page to finish creating your account. "
            + "It expires in " + CODE_TTL.toMinutes() + " minutes.\n\n"
            + "If you didn't try to create an account, you can ignore this email.");
    if (!sent) {
      // Let them ask again straight away rather than wait out the resend gap
      // for a code that never left.
      account.setCodeSentAt(null);
      accounts.save(account);
      return Outcome.fail(502, "We couldn't send the verification email. Please check the address and try again.");
    }
    return Outcome.ok();
  }

  private static com.fiftythree.challenges.auth.AuthenticatedUser identity(LocalAccountEntity account) {
    String email = account.getEmail();
    String name = account.getFullName() == null || account.getFullName().isBlank()
        ? email.substring(0, email.indexOf('@'))
        : account.getFullName();
    return new com.fiftythree.challenges.auth.AuthenticatedUser(email, name, account.getId());
  }

  static String codeHash(String email, String code) {
    return sha256(email + ":" + code);
  }

  static String sha256(String value) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String norm(String email) {
    return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
  }
}
