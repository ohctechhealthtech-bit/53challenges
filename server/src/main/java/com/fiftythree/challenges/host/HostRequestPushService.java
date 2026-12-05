package com.fiftythree.challenges.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Records a /host-apply application as a proposal in Admin > Host requests,
 * prices it, and marks its invoice paid when the card has been charged.
 *
 * <p>This used to push the application to the parent app, which priced it
 * from its own rate card and kept the proposal and invoice. Since Phase 6 of
 * removing Base44 both live here ({@link HostRequestStore}) and the price is
 * {@link HostPricing}'s — one rate card, the same one the payment is checked
 * against. The method names and result shape are unchanged so the host portal
 * did not have to change with it.
 */
@Service
public class HostRequestPushService {

  private static final Logger log = LoggerFactory.getLogger(HostRequestPushService.class);

  private final HostRequestStore store;
  private final HostPricing pricing;
  private final ObjectMapper mapper;
  private final HostOrganisationService organisations;

  public HostRequestPushService(HostRequestStore store, HostPricing pricing, ObjectMapper mapper,
      HostOrganisationService organisations) {
    this.store = store;
    this.pricing = pricing;
    this.mapper = mapper;
    this.organisations = organisations;
  }

  /** The host's organisation, created with them as owner on their first application. */
  private void ensureOrganisation(ObjectNode r) {
    organisations.ensureForOwner(r.path("contact_email").asText(""), r.path("company_name").asText(""),
        r.path("contact_name").asText(""), r.path("phone").asText(""));
  }

  /**
   * The proposal and invoice ids, the amount in dollars and the price
   * breakdown ({@code total_price} in dollars, as the admin cards read it).
   */
  public record PushResult(String requestId, String invoiceId, double amount, JsonNode price) {}

  public static class PushFailedException extends RuntimeException {
    public PushFailedException(String message) {
      super(message);
    }
  }

  /**
   * Records (or prices) an application. With a payment intent it is a real
   * submission and is listed at once; without one it is only priced, and is
   * listed when {@link #markSubmitted} or {@link #confirmPayment} is called.
   */
  public PushResult push(Map<String, Object> answers, String paymentIntentId, long paymentAmountCents) {
    String email = firstNonBlank(str(answers.get("host_email")), str(answers.get("contact_email")))
        .toLowerCase(Locale.ROOT);
    if (email.isEmpty()) {
      throw new PushFailedException("Please give a contact email first.");
    }
    String organisation = firstNonBlank(str(answers.get("organisation_name")), str(answers.get("org_name")),
        str(answers.get("contact_name")), str(answers.get("beneficiary_name")), "Individual host");

    HostPricing.Quote quote = pricing.price(answers);
    ObjectNode price = mapper.valueToTree(quote.breakdown());
    price.put("total_price", quote.totalAmount() / 100d);

    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("company_name", organisation);
    fields.put("contact_name", firstNonBlank(str(answers.get("contact_name")), str(answers.get("name"))));
    fields.put("contact_email", email);
    fields.put("phone", firstNonBlank(str(answers.get("contact_phone")), str(answers.get("phone"))));
    fields.put("working_title", str(answers.get("challenge_title")));
    fields.put("description", str(answers.get("challenge_description")));
    fields.put("category", str(answers.get("category")));
    fields.put("service_package", str(answers.get("delivery_level")));
    fields.put("start_date", str(answers.get("start_date")));
    fields.put("end_date", str(answers.get("end_date")));
    fields.put("state", str(answers.get("state")));
    fields.put("proposal_status", "submitted");
    fields.put("source_app", "53-challenges");
    fields.put("saved_quote_id", str(answers.get("saved_quote_id")));
    fields.put("answers", answers);
    fields.put("price", price);
    fields.put("payment_status", quote.paymentRequired() ? "unpaid" : "not_required");
    fields.putAll(pricing.score(answers));

    boolean submitted = paymentIntentId != null && !paymentIntentId.isBlank();
    ObjectNode request = store.create("proposals", fields, submitted, email);
    String requestId = request.path("id").asText();
    ObjectNode invoice = store.createInvoice(requestId, quote.totalAmount(), email, email);
    request.put("invoice_id", invoice.path("id").asText());
    store.save(request, email);
    if (submitted) {
      ensureOrganisation(request);
    }
    if (submitted && paymentAmountCents > 0) {
      log.info("Host application {} recorded with payment intent {} ({} cents)", requestId, paymentIntentId,
          paymentAmountCents);
    }
    return new PushResult(requestId, invoice.path("id").asText(), quote.totalAmount() / 100d, price);
  }

  /** Lists a priced application once the host has sent it, with their final answers. */
  public void markSubmitted(String requestId, Map<String, Object> answers) {
    markSubmitted(requestId, answers, null);
  }

  /** As above, remembering the host's own application record (so converting can link the challenge to it). */
  public void markSubmitted(String requestId, Map<String, Object> answers, String proposalId) {
    store.get(requestId).ifPresent(r -> {
      r.put("listed", true);
      if (proposalId != null && !proposalId.isBlank()) r.put("proposal_id", proposalId);
      r.put("submitted_at", Instant.now().toString());
      if (answers != null && !answers.isEmpty()) {
        r.set("answers", mapper.valueToTree(answers));
        String title = str(answers.get("challenge_title"));
        if (!title.isEmpty()) r.put("working_title", title);
      }
      store.save(r, r.path("contact_email").asText(""));
      ensureOrganisation(r);
    });
  }

  /** Marks the application's invoice paid with the amount Stripe charged. */
  public boolean confirmPayment(String invoiceId, String paymentIntentId, String email, long amountCents) {
    if (isBlank(invoiceId) || isBlank(paymentIntentId)) {
      log.warn("Cannot confirm a host payment without both an invoice and an intent");
      return false;
    }
    Optional<ObjectNode> found = store.invoice(invoiceId);
    if (found.isEmpty()) {
      log.error("Host payment {} confirmed but invoice {} does not exist", paymentIntentId, invoiceId);
      return false;
    }
    ObjectNode inv = found.get();
    if ("paid".equals(inv.path("status").asText()) && paymentIntentId.equals(inv.path("payment_intent_id").asText())) {
      return true;
    }
    inv.put("status", "paid");
    inv.put("payment_intent_id", paymentIntentId);
    inv.put("amount_paid_cents", amountCents);
    inv.put("paid_at", Instant.now().toString());
    store.saveInvoice(inv, email == null ? "" : email);
    store.get(inv.path("request_id").asText()).ifPresent(r -> {
      r.put("payment_status", "paid");
      r.put("amount_paid", amountCents / 100d);
      r.put("payment_paid_at", Instant.now().toString());
      r.put("listed", true);
      store.save(r, email == null ? "" : email);
      ensureOrganisation(r);
    });
    return true;
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private static String firstNonBlank(String... values) {
    for (String value : values) {
      if (value != null && !value.isBlank()) {
        return value;
      }
    }
    return "";
  }

  private static String str(Object value) {
    return value == null ? "" : String.valueOf(value).trim();
  }
}
