package com.fiftythree.challenges.quote;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.payments.StripeClient;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Quotes for host applicants: a Stripe Checkout link, emailed through our own
 * mail server, and its payment status read back from Stripe.
 *
 * <p>Replaces the main 53 site's hostRequestQuote, which only accepts a
 * session the main site issued itself and so refused every admin once
 * sign-in moved here.
 */
@Service
public class HostQuoteService {

  private static final Logger log = LoggerFactory.getLogger(HostQuoteService.class);

  /** Stripe allows a Checkout link to live 24 hours at most; this stays inside it. */
  static final Duration LINK_TTL = Duration.ofHours(23).plusMinutes(55);
  /** Above this is a typo, not a quote. */
  static final long MAX_CENTS = 1_000_000_00L;
  private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$");
  private static final ZoneId SYDNEY = ZoneId.of("Australia/Sydney");
  private static final DateTimeFormatter WHEN =
      DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH);

  private final HostQuoteRepository quotes;
  private final HostRequestLookup requests;
  private final StripeClient stripe;
  private final MailService mail;
  private final Clock clock;
  private final String siteUrl;

  @Autowired
  public HostQuoteService(HostQuoteRepository quotes, HostRequestLookup requests,
      StripeClient stripe, MailService mail,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this(quotes, requests, stripe, mail, Clock.systemUTC(), siteUrl);
  }

  HostQuoteService(HostQuoteRepository quotes, HostRequestLookup requests, StripeClient stripe,
      MailService mail, Clock clock, String siteUrl) {
    this.quotes = quotes;
    this.requests = requests;
    this.stripe = stripe;
    this.mail = mail;
    this.clock = clock;
    this.siteUrl = (siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.trim())
        .replaceAll("/+$", "");
  }

  /** A result for the admin panel: a status code and a body. */
  public record Reply(int status, Map<String, Object> body) {
    public static Reply error(int status, String message) {
      return new Reply(status, Map.of("ok", false, "error", message));
    }
  }

  /** Creates the payment link, emails it, and records the quote. */
  public Reply send(String requestId, Object rawAmount, String rawNotes, String actingEmail) {
    long cents = toCents(rawAmount);
    if (cents <= 0) {
      return Reply.error(400, "Enter a quote amount greater than zero.");
    }
    if (cents > MAX_CENTS) {
      return Reply.error(400, "That amount is too large. Check the figure and try again.");
    }
    if (!stripe.isConfigured()) {
      return Reply.error(503, "Payments are not set up on this server (no Stripe key).");
    }
    Optional<HostRequestLookup.Applicant> found = requests.find(requestId, actingEmail);
    if (found.isEmpty()) {
      return Reply.error(404, "Request not found.");
    }
    HostRequestLookup.Applicant applicant = found.get();
    if (!EMAIL.matcher(applicant.email()).matches()) {
      return Reply.error(400, "This request has no valid contact email to send the quote to.");
    }
    String notes = rawNotes == null ? "" : rawNotes.trim();
    if (notes.length() > 4000) {
      notes = notes.substring(0, 4000);
    }

    // A quote that has in fact been paid must never be marked superseded (the
    // applicant would have paid and the record would say otherwise). Check the
    // open ones with Stripe first; a paid one stops a new quote being sent.
    for (HostQuoteEntity open : quotes.findByRequestIdAndStatus(requestId, "pending")) {
      if (open.getStripeSessionId() != null && !open.getStripeSessionId().isBlank()) {
        refresh(open);
        if ("paid".equals(open.getStatus())) {
          return Reply.error(409, "The applicant has already paid the previous quote. "
              + "It is now recorded as paid; check it before sending another.");
        }
      }
    }

    Instant now = clock.instant();
    Instant expires = now.plus(LINK_TTL);
    String id = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
    String title = applicant.title().isBlank() ? "your challenge" : applicant.title();

    Map<String, String> metadata = new LinkedHashMap<>();
    metadata.put("kind", "host_quote");
    metadata.put("quote_id", id);
    metadata.put("request_id", requestId);
    metadata.put("request_source", applicant.source());
    JsonNode session = stripe.createCheckoutSession(
        cents, "aud", applicant.email(),
        "Challenge hosting quote — " + clip(title, 200),
        notes.isEmpty() ? null : clip(notes, 500),
        siteUrl + "/?quote=paid",
        siteUrl + "/?quote=cancelled",
        expires.getEpochSecond(),
        metadata);
    String sessionId = session.path("id").asText("");
    String url = session.path("url").asText("");
    if (sessionId.isEmpty() || url.isEmpty()) {
      return Reply.error(502, "Stripe did not return a payment link. Please try again.");
    }

    // Only one open link per request: an older one is cancelled so the
    // applicant cannot pay a superseded amount.
    for (HostQuoteEntity open : quotes.findByRequestIdAndStatus(requestId, "pending")) {
      try {
        if (open.getStripeSessionId() != null && !open.getStripeSessionId().isBlank()) {
          stripe.expireCheckoutSession(open.getStripeSessionId());
        }
      } catch (RuntimeException e) {
        // Already paid or already expired; the status check will say which.
        log.info("Could not expire old quote link {}: {}", open.getId(), e.getMessage());
      }
      open.setStatus("superseded");
      open.setUpdatedDate(now);
      quotes.save(open);
    }

    HostQuoteEntity quote = new HostQuoteEntity();
    quote.setId(id);
    quote.setRequestId(requestId);
    quote.setRequestSource(applicant.source());
    quote.setContactEmail(applicant.email());
    quote.setContactName(applicant.name());
    quote.setTitle(clip(applicant.title(), 255));
    quote.setAmountCents(cents);
    quote.setCurrency("aud");
    quote.setNotes(notes);
    quote.setStripeSessionId(sessionId);
    quote.setPaymentUrl(url);
    quote.setExpiresAt(expires);
    quote.setStatus("pending");
    quote.setSentAt(now);
    quote.setSentBy(actingEmail);
    quote.setCreatedDate(now);
    quote.setUpdatedDate(now);
    quotes.save(quote);

    boolean sent = mail.send(applicant.email(),
        "Your quote to host " + clip(title, 120) + " on 53 Challenges",
        emailBody(applicant, title, cents, notes, url, expires));
    quote.setEmailSent(sent);
    quotes.save(quote);
    if (!sent) {
      log.warn("Quote {} created but the email to {} was not sent", id, applicant.email());
    }
    return new Reply(200, view(quote));
  }

  /** The current quote for a request, with its payment status checked against Stripe. */
  public Reply status(String requestId) {
    Optional<HostQuoteEntity> latest = quotes.findFirstByRequestIdOrderByCreatedDateDesc(nz(requestId));
    if (latest.isEmpty()) {
      return new Reply(200, Map.of("ok", true, "payment_status", "none"));
    }
    HostQuoteEntity quote = latest.get();
    if ("pending".equals(quote.getStatus())) {
      refresh(quote);
    }
    return new Reply(200, view(quote));
  }

  private void refresh(HostQuoteEntity quote) {
    Instant now = clock.instant();
    try {
      JsonNode session = stripe.getCheckoutSession(quote.getStripeSessionId());
      if ("paid".equals(session.path("payment_status").asText(""))) {
        quote.setStatus("paid");
        quote.setPaidAt(now);
      } else if ("expired".equals(session.path("status").asText(""))) {
        quote.setStatus("expired");
      }
    } catch (RuntimeException e) {
      // Stripe unreachable: report what is known rather than failing the panel.
      log.warn("Could not check quote {} with Stripe: {}", quote.getId(), e.getMessage());
      if (quote.getExpiresAt() != null && quote.getExpiresAt().isBefore(now)) {
        quote.setStatus("expired");
      }
    }
    if (!"pending".equals(quote.getStatus())) {
      quote.setUpdatedDate(now);
      quotes.save(quote);
    }
  }

  /** The panel's shape — the same field names the main site's request carried. */
  static Map<String, Object> view(HostQuoteEntity q) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("payment_status", "superseded".equals(q.getStatus()) ? "expired" : q.getStatus());
    out.put("quote_amount", BigDecimal.valueOf(q.getAmountCents(), 2).toPlainString());
    out.put("quote_notes", q.getNotes() == null ? "" : q.getNotes());
    out.put("contact_email", q.getContactEmail());
    out.put("payment_link_url", q.getPaymentUrl());
    out.put("payment_link_expires_at", q.getExpiresAt() == null ? null : q.getExpiresAt().toString());
    out.put("quote_sent_at", q.getSentAt() == null ? null : q.getSentAt().toString());
    out.put("payment_paid_at", q.getPaidAt() == null ? null : q.getPaidAt().toString());
    out.put("email_sent", q.isEmailSent());
    return out;
  }

  private static String emailBody(HostRequestLookup.Applicant applicant, String title, long cents,
      String notes, String url, Instant expires) {
    String greeting = applicant.name() == null || applicant.name().isBlank()
        ? "Hello," : "Hello " + applicant.name().trim() + ",";
    StringBuilder b = new StringBuilder();
    b.append(greeting).append("\n\n")
        .append("Thank you for your application to host ").append(title)
        .append(" on 53 Challenges. Here is your quote.\n\n")
        .append("Amount: A$").append(money(cents)).append(" (GST inclusive)\n");
    if (!notes.isEmpty()) {
      b.append("What's included: ").append(notes).append("\n");
    }
    b.append("\nTo accept and pay securely by card, use this link:\n").append(url).append("\n\n")
        .append("The link works until ").append(WHEN.format(expires.atZone(SYDNEY)))
        .append(" (Sydney time). If it expires, reply to this email and we will send a fresh one.\n\n")
        .append("— The 53 Challenges team");
    return b.toString();
  }

  /** Dollars as entered (number or text) to whole cents; 0 when not a number. */
  static long toCents(Object raw) {
    if (raw == null) {
      return 0;
    }
    try {
      return new BigDecimal(String.valueOf(raw).trim().replace(",", ""))
          .setScale(2, RoundingMode.HALF_UP)
          .movePointRight(2)
          .longValueExact();
    } catch (RuntimeException e) {
      return 0;
    }
  }

  private static String money(long cents) {
    return String.format(Locale.ENGLISH, "%,.2f", cents / 100.0);
  }

  private static String clip(String value, int max) {
    String v = value == null ? "" : value.trim();
    return v.length() <= max ? v : v.substring(0, max);
  }

  private static String nz(String v) {
    return v == null ? "" : v;
  }
}
