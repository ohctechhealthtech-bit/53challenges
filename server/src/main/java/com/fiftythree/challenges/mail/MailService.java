package com.fiftythree.challenges.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Sends email (designed HTML with a plain-text copy), replacing Base44's
 * {@code integrations.Core.SendEmail}.
 *
 * <p><b>Sending is best-effort by design.</b> Every caller here is notifying
 * somebody about something that has already happened in the database — a
 * guardian approval waiting, a decision made. The record is the source of
 * truth and the dashboard is the reliable channel; a bounced or refused email
 * must never roll back the thing it was describing. So {@link #send} reports
 * success or failure and throws neither.
 *
 * <p>With no mail host configured it reports every send as unsent and logs
 * once at startup, rather than failing at the first attempt.
 */
@Service
public class MailService {

  private static final Logger log = LoggerFactory.getLogger(MailService.class);

  private final ObjectProvider<JavaMailSender> sender;
  private final String from;
  private final String fromName;

  private final BrandedEmail branded;

  public MailService(ObjectProvider<JavaMailSender> sender, String from, String fromName) {
    this(sender, from, fromName, "https://53challenges.com");
  }

  @org.springframework.beans.factory.annotation.Autowired
  public MailService(
      ObjectProvider<JavaMailSender> sender,
      @Value("${app.mail.from:}") String from,
      @Value("${app.mail.from-name:53 Challenges}") String fromName,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.branded = new BrandedEmail(siteUrl);
    this.sender = sender;
    this.from = from == null ? "" : from.trim();
    this.fromName = fromName;

    if (this.from.isEmpty()) {
      log.warn("No MAIL_FROM configured — outbound email is disabled. "
          + "Guardian and host notifications will be recorded as unsent.");
    }
  }

  public boolean isConfigured() {
    return !from.isEmpty() && sender.getIfAvailable() != null;
  }

  /**
   * Sends one message.
   *
   * @return true when it was handed to the mail server, false otherwise. False
   *     is an ordinary outcome, not an error — the caller records it and
   *     carries on.
   */
  public boolean send(String to, String subject, String body) {
    return trySend(to, subject, body) == null;
  }

  /** A file to attach. */
  public record Attachment(String filename, String contentType, byte[] bytes) {}

  /**
   * Sends a formatted email: an HTML body with the plain text as its
   * fallback, plus any attachments. Best effort, like {@link #send}.
   */
  public boolean sendRich(String to, String subject, String text, String html, Attachment... attachments) {
    if (to == null || to.isBlank()) {
      return false;
    }
    JavaMailSender mailSender = sender.getIfAvailable();
    if (mailSender == null || from.isEmpty()) {
      log.debug("Email to {} not sent: no mail sender configured", to);
      return false;
    }
    try {
      jakarta.mail.internet.MimeMessage message = mailSender.createMimeMessage();
      org.springframework.mail.javamail.MimeMessageHelper helper =
          new org.springframework.mail.javamail.MimeMessageHelper(message, true, "UTF-8");
      if (fromName == null || fromName.isBlank()) {
        helper.setFrom(from);
      } else {
        helper.setFrom(from, fromName);
      }
      helper.setTo(to);
      helper.setSubject(subject);
      helper.setText(text == null ? "" : text, html == null ? "" : html);
      for (Attachment a : attachments) {
        if (a != null && a.bytes() != null && a.bytes().length > 0) {
          helper.addAttachment(a.filename(),
              new org.springframework.core.io.ByteArrayResource(a.bytes()), a.contentType());
        }
      }
      mailSender.send(message);
      return true;
    } catch (Exception e) {
      log.warn("Email to {} could not be sent: {}", to, e.toString());
      return false;
    }
  }

  /**
   * Sends one message and says why not when it could not.
   *
   * @return null when handed to the mail server, otherwise the reason — for an
   *     SES refusal that is SES's own message, e.g. "Email address is not
   *     verified" while the account is in the SES sandbox.
   */
  public String trySend(String to, String subject, String body) {
    if (to == null || to.isBlank()) {
      return "No recipient address.";
    }
    JavaMailSender mailSender = sender.getIfAvailable();
    if (mailSender == null || from.isEmpty()) {
      log.debug("Email to {} not sent: no mail sender configured", to);
      return "Outbound email is not configured on this server (MAIL_HOST / MAIL_FROM).";
    }

    try {
      // Every email goes out designed (BrandedEmail) with the plain text
      // alongside, for mail apps that show text only.
      jakarta.mail.internet.MimeMessage message = mailSender.createMimeMessage();
      org.springframework.mail.javamail.MimeMessageHelper helper =
          new org.springframework.mail.javamail.MimeMessageHelper(message, true, "UTF-8");
      // The display name goes in the From header alongside the address. SES
      // rejects a From whose address is not a verified identity, whatever the
      // display name says.
      if (fromName == null || fromName.isBlank()) {
        helper.setFrom(from);
      } else {
        helper.setFrom(from, fromName);
      }
      helper.setTo(to);
      helper.setSubject(subject);
      helper.setText(body == null ? "" : body, branded.render(subject, body));
      mailSender.send(message);
      return null;
    } catch (Exception e) {
      // Logged at warn, not error: a refused recipient is an expected outcome
      // here, and an error-level entry for each one would bury real faults.
      log.warn("Email to {} could not be sent: {}", to, e.toString());
      // The innermost cause carries the SMTP server's own words.
      Throwable root = e;
      while (root.getCause() != null && root.getCause() != root) {
        root = root.getCause();
      }
      String why = root.getMessage() == null ? e.toString() : root.getMessage();
      return why.length() > 400 ? why.substring(0, 400) : why;
    }
  }
}
