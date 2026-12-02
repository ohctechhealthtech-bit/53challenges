package com.fiftythree.challenges.misc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.entity.EmailVerificationEntity;
import com.fiftythree.challenges.verification.EmailVerificationService;
import com.fiftythree.challenges.support.ApiErrors;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Java replacement for {@code sponsorApplication}: forwards sponsorship
 * enquiries to the parent site so the API key never reaches the browser.
 *
 * <p>Public by necessity — a prospective sponsor has no account — so the
 * emailed verification code is the only thing establishing that the person
 * filling this in controls the address they gave.
 */
@RestController
public class SponsorApplicationController {

  private static final Logger log = LoggerFactory.getLogger(SponsorApplicationController.class);

  private static final String PURPOSE = "sponsor_application";

  private static final List<String> REQUIRED = List.of(
      "organisation_name", "contact_name", "contact_email",
      "challenge_title", "challenge_description");

  private final com.fiftythree.challenges.sponsor.SponsorStore sponsorStore;
  private final EmailVerificationService verification;

  private final com.fiftythree.challenges.sponsor.SponsorPipeline pipeline;
  private final com.fiftythree.challenges.security.CallerResolver caller;

  public SponsorApplicationController(
      com.fiftythree.challenges.sponsor.SponsorStore sponsorStore, EmailVerificationService verification,
      com.fiftythree.challenges.sponsor.SponsorPipeline pipeline,
      com.fiftythree.challenges.security.CallerResolver caller) {
    this.sponsorStore = sponsorStore;
    this.verification = verification;
    this.pipeline = pipeline;
    this.caller = caller;
  }

  @PostMapping("/api/apps/{appId}/functions/sponsorApplication")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String action = firstNonBlank(str(request.get("action")), "submit");
    if (!"submit".equals(action)) {
      return ResponseEntity.badRequest().body(Map.of("error", "Unknown action: " + action));
    }

    for (String field : REQUIRED) {
      if (str(request.get(field)).trim().isEmpty()) {
        return ResponseEntity.badRequest()
            .body(Map.of("error", field.replace('_', ' ') + " is required"));
      }
    }

    String email = str(request.get("contact_email"));

    // Checked, not consumed, until the enquiry has actually been accepted
    // — otherwise a failure there leaves the sponsor unable to retry
    // and unable to request a new code.
    EmailVerificationEntity token;
    try {
      token = verification.check(email, PURPOSE, str(request.get("verification_token")));
    } catch (RuntimeException e) {
      return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    try {
      if (sponsorStore.pendingFrom(email).isPresent()) {
        return ResponseEntity.status(409).body(Map.of(
            "error", "We already have an application from this email waiting for a decision.",
            "duplicate", true));
      }
      com.fasterxml.jackson.databind.node.ObjectNode app = sponsorStore.node();
      app.put("organisation_type", firstNonBlank(str(request.get("organisation_type")), "Sponsor / Brand"));
      for (String f : java.util.List.of("organisation_name", "contact_name", "phone", "website",
          "challenge_title", "challenge_description", "audience", "audience_size", "estimated_budget",
          "launch_timing", "suggested_tier", "attachment_url")) {
        app.put(f, str(request.get(f)).trim());
      }
      app.put("contact_email", email.trim().toLowerCase(java.util.Locale.ROOT));
      app.put("geographic_scope", firstNonBlank(str(request.get("geographic_scope")), "National"));
      app.put("status", "new");
      app.put("is_read", false);
      app.put("submitted_at", java.time.Instant.now().toString());
      app = sponsorStore.saveApplication(app, email);

      verification.consume(token);
      claimFiles(app.path("attachment_url").asText(""));
      // Account for a new applicant, confirmation email, alert to the admins.
      pipeline.afterApplication(email, str(request.get("contact_name")),
          str(request.get("organisation_name")), str(request.get("challenge_title")),
          caller.email(str(request.get("session_token"))));
      return ResponseEntity.ok(Map.of(
          "success", true,
          "application_id", app.path("id").asText("")));
    } catch (Exception e) {
      log.error("sponsorApplication failed", e);
      return ApiErrors.internal(e);
    }
  }

  private com.fiftythree.challenges.media.MediaStorage mediaStorage;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setMediaStorage(com.fiftythree.challenges.media.MediaStorage s) {
    this.mediaStorage = s;
  }

  /** Makes the form's uploaded files public now that it has been submitted. */
  private void claimFiles(Object... urls) {
    if (mediaStorage == null) return;
    for (Object u : urls) {
      if (u instanceof java.util.Collection<?> c) {
        for (Object item : c) {
          if (item instanceof Map<?, ?> m) {
            claimFiles(m.get("url"), m.get("file_url"));
          } else {
            claimFiles(item);
          }
        }
      } else if (u != null) {
        mediaStorage.claim(String.valueOf(u));
      }
    }
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return "";
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
