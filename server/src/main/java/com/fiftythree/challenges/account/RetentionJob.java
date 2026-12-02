package com.fiftythree.challenges.account;

import com.fiftythree.challenges.auth.LocalAccountRepository;
import com.fiftythree.challenges.security.SessionRevocationRepository;
import com.fiftythree.challenges.verification.EmailVerificationQueryRepository;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily clean-up of personal data that has no further use:
 * <ul>
 *   <li>email verification codes and tokens older than 30 days;</li>
 *   <li>sign-ups never confirmed within 30 days (email + password hash);</li>
 *   <li>sign-out records older than the longest session (30 days).</li>
 * </ul>
 * Entries, votes, invoices and consent records are business and legal
 * records; how long to keep those is a decision for the business, so this
 * job does not touch them.
 */
@Component
public class RetentionJob {

  private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);
  static final Duration KEEP = Duration.ofDays(30);
  static final Duration SESSION_TTL = Duration.ofDays(31);

  private final EmailVerificationQueryRepository verifications;
  private final LocalAccountRepository accounts;
  private final SessionRevocationRepository revocations;

  public RetentionJob(EmailVerificationQueryRepository verifications, LocalAccountRepository accounts,
      SessionRevocationRepository revocations) {
    this.verifications = verifications;
    this.accounts = accounts;
    this.revocations = revocations;
  }

  @Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT10M")
  public void run() {
    Instant now = Instant.now();
    int codes = safely("verification codes", () -> verifications.deleteOlderThan(now.minus(KEEP)));
    int signups = safely("unconfirmed sign-ups", () -> accounts.deleteUnconfirmedOlderThan(now.minus(KEEP)));
    int signouts = safely("sign-out records", () -> revocations.deleteOlderThan(now.minus(SESSION_TTL)));
    log.info("Retention: removed {} verification codes, {} unconfirmed sign-ups, {} old sign-out records",
        codes, signups, signouts);
  }

  private int safely(String what, java.util.function.IntSupplier work) {
    try {
      return work.getAsInt();
    } catch (Exception e) {
      log.warn("Retention clean-up of {} skipped: {}", what, e.toString());
      return 0;
    }
  }
}
