package com.fiftythree.challenges.payments;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.compliance.ComplianceAuditService;
import com.fiftythree.challenges.host.HostPortalController;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stripe webhook: Stripe's own record of a payment, independent of the
 * payer's browser. Before this, a payment was recorded only if the browser
 * came back to confirm it; closing the tab at the wrong moment meant money
 * taken and nothing recorded.
 *
 * <p>Every request must carry a valid {@code Stripe-Signature} (HMAC-SHA256
 * of {@code timestamp.body} with STRIPE_WEBHOOK_SECRET, within 5 minutes).
 * The intent is then re-read from Stripe rather than trusted from the body.
 * Off (503) until STRIPE_WEBHOOK_SECRET is set.
 */
@RestController
public class StripeWebhookController {

  private static final Logger log = LoggerFactory.getLogger(StripeWebhookController.class);
  static final long TOLERANCE_SECONDS = 300;

  private final String secret;
  private final StripeClient stripe;
  private final ObjectMapper mapper;
  private final Clock clock;
  private HostPortalController hostPortal;
  private ComplianceAuditService audit;

  @Autowired
  public StripeWebhookController(
      @Value("${app.stripe.webhook-secret:}") String secret, StripeClient stripe, ObjectMapper mapper) {
    this(secret, stripe, mapper, Clock.systemUTC());
  }

  StripeWebhookController(String secret, StripeClient stripe, ObjectMapper mapper, Clock clock) {
    this.secret = secret == null ? "" : secret.trim();
    this.stripe = stripe;
    this.mapper = mapper;
    this.clock = clock;
  }

  @Autowired(required = false)
  public void setHostPortal(HostPortalController hostPortal) {
    this.hostPortal = hostPortal;
  }

  @Autowired(required = false)
  public void setAudit(ComplianceAuditService audit) {
    this.audit = audit;
  }

  @PostMapping("/api/stripe/webhook")
  public ResponseEntity<?> handle(
      @RequestHeader(value = "Stripe-Signature", required = false) String signature,
      @RequestBody(required = false) String body) {
    if (secret.isEmpty()) {
      return ResponseEntity.status(503).body(Map.of("error", "Webhook not configured"));
    }
    if (body == null || !validSignature(signature, body)) {
      return ResponseEntity.status(400).body(Map.of("error", "Invalid signature"));
    }
    try {
      JsonNode event = mapper.readTree(body);
      String type = event.path("type").asText("");
      if (!"payment_intent.succeeded".equals(type)) {
        return ResponseEntity.ok(Map.of("received", true, "ignored", type));
      }
      String intentId = event.path("data").path("object").path("id").asText("");
      if (intentId.isEmpty() || !stripe.isConfigured()) {
        return ResponseEntity.ok(Map.of("received", true));
      }
      // Re-read from Stripe: the signed body is authentic, but the live
      // record is the one to act on.
      JsonNode intent = stripe.getPaymentIntent(intentId);
      if (!"succeeded".equals(intent.path("status").asText(""))) {
        return ResponseEntity.ok(Map.of("received", true));
      }
      boolean settled = hostPortal != null && hostPortal.settleFromWebhook(intent);
      if (!settled) {
        JsonNode meta = intent.path("metadata");
        if (!meta.path("challenge_id").asText("").isEmpty()
            && !"1".equals(meta.path("entry_recorded").asText(""))) {
          // An entry fee was paid but no entry recorded yet. The entry itself
          // can only come from the entrant's form, so this goes on the audit
          // trail for the team to follow up if it stays that way.
          log.warn("Entry fee paid without a recorded entry yet: intent {} challenge {}",
              intentId, meta.path("challenge_id").asText(""));
          if (audit != null) {
            audit.event("entry_fee_paid", meta.path("challenge_id").asText(""),
                meta.path("user_id").asText(""), meta.path("email").asText(""),
                "Stripe payment " + intentId
                    + " succeeded; the entry is recorded when the entrant's form completes.");
          }
        }
      }
      return ResponseEntity.ok(Map.of("received", true));
    } catch (Exception e) {
      // A 5xx makes Stripe retry later, which is what we want for a failure here.
      log.error("Stripe webhook failed", e);
      return ResponseEntity.status(500).body(Map.of("error", "Webhook handling failed"));
    }
  }

  boolean validSignature(String header, String body) {
    if (header == null || header.isBlank()) {
      return false;
    }
    long timestamp = -1;
    List<String> v1 = new ArrayList<>();
    for (String part : header.split(",")) {
      String[] kv = part.trim().split("=", 2);
      if (kv.length != 2) {
        continue;
      }
      if ("t".equals(kv[0])) {
        try {
          timestamp = Long.parseLong(kv[1]);
        } catch (NumberFormatException e) {
          return false;
        }
      } else if ("v1".equals(kv[0])) {
        v1.add(kv[1]);
      }
    }
    if (timestamp < 0 || v1.isEmpty()
        || Math.abs(clock.instant().getEpochSecond() - timestamp) > TOLERANCE_SECONDS) {
      return false;
    }
    byte[] expected = hmac(timestamp + "." + body).getBytes(StandardCharsets.US_ASCII);
    for (String candidate : v1) {
      if (MessageDigest.isEqual(expected, candidate.getBytes(StandardCharsets.US_ASCII))) {
        return true;
      }
    }
    return false;
  }

  String hmac(String payload) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
