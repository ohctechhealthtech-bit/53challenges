package com.fiftythree.challenges.sponsor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.auth.LocalAccountService;
import com.fiftythree.challenges.entity.SponsorProfileEntity;
import com.fiftythree.challenges.entity.SponsorProfileRepository;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.moderation.ModerationRouting;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.user.UserEntity;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The sponsor application process around the main site's own records.
 *
 * <ol>
 *   <li>Someone applies (sponsor form, email confirmed with a code). If they
 *       have no account on this site, one is made with a temporary password.
 *       They are emailed a confirmation, with the sign-in details if new.
 *   <li>Every admin is emailed that an application is waiting; the admin
 *       dashboard's Sponsors tab and the header bell show the count.
 *   <li>When an admin approves it, the main site creates the Sponsor record
 *       (the Sponsors list); this site also records them as a sponsor, so
 *       they show with that role in user management.
 * </ol>
 */
@Service
public class SponsorPipeline {

  private static final Logger log = LoggerFactory.getLogger(SponsorPipeline.class);
  private static final long COUNT_TTL_MS = 120_000;

  private final LocalAccountService accounts;
  private final MailService mail;
  private final ModerationRouting routing;
  private final ChallengeApiClient upstream;
  private final SponsorProfileRepository sponsors;
  private final String siteUrl;

  private volatile int pending = -1;
  private volatile long pendingAt;

  public SponsorPipeline(LocalAccountService accounts, MailService mail, ModerationRouting routing,
      ChallengeApiClient upstream, SponsorProfileRepository sponsors,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.accounts = accounts;
    this.mail = mail;
    this.routing = routing;
    this.upstream = upstream;
    this.sponsors = sponsors;
    this.siteUrl = (siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.trim())
        .replaceAll("/+$", "");
  }

  /**
   * After the main site accepted an application. Best effort throughout: the
   * application is already recorded, and an email that fails must not undo it.
   *
   * @param signedInEmail who submitted, when signed in (no account is made for them)
   */
  public void afterApplication(String email, String contactName, String organisation,
      String challengeTitle, String signedInEmail) {
    String to = email == null ? "" : email.trim().toLowerCase();
    if (!to.contains("@")) {
      return;
    }
    String name = contactName == null || contactName.isBlank() ? "there" : contactName.trim();
    String org = organisation == null ? "" : organisation.trim();

    Optional<String> temporary = Optional.empty();
    boolean signedInAsApplicant = signedInEmail != null && to.equalsIgnoreCase(signedInEmail.trim());
    if (!signedInAsApplicant) {
      try {
        temporary = accounts.provisionWithTemporaryPassword(to, contactName);
      } catch (Exception e) {
        log.error("Could not create an account for sponsor applicant {}", to, e);
      }
    }

    StringBuilder b = new StringBuilder();
    b.append("Hi ").append(name).append(",\n\n")
        .append("Thank you for applying to sponsor on 53 Challenges")
        .append(org.isEmpty() ? "" : " on behalf of " + org).append(". ")
        .append("We've received your application")
        .append(challengeTitle == null || challengeTitle.isBlank() ? "" : " (\"" + challengeTitle.trim() + "\")")
        .append(" and our partnerships team will review it shortly. We'll email you as soon as there's a decision.\n\n");
    if (temporary.isPresent()) {
      b.append("We've also set up your 53 Challenges account so you can follow your application:\n")
          .append("  Sign in: ").append(siteUrl).append("/login\n")
          .append("  User ID (email): ").append(to).append("\n")
          .append("  Temporary password: ").append(temporary.get()).append("\n\n")
          .append("Please change it after you first sign in: use \"Forgot password\" on the sign-in page to choose your own.\n\n");
    }
    b.append("— The 53 Challenges team");
    mail.send(to, "We've received your sponsorship application", b.toString());

    // Every admin hears about it; the dashboard and bell show the count too.
    String review = siteUrl + "/dashboard?tab=sponsors";
    for (UserEntity admin : routing.adminUsers()) {
      mail.send(admin.getEmail(), "New sponsor application waiting for approval",
          "A new sponsorship application is waiting for a decision.\n\n"
              + "  From: " + (contactName == null ? "" : contactName.trim()) + " <" + to + ">\n"
              + (org.isEmpty() ? "" : "  Organisation: " + org + "\n")
              + (challengeTitle == null || challengeTitle.isBlank() ? "" : "  Challenge idea: " + challengeTitle.trim() + "\n")
              + "\nReview it here:\n" + review + "\n\n— 53 Challenges");
    }
    pending = -1; // recount on the next bell check
  }

  /** Sponsor enquiries still waiting on a decision (new or contacted). Cached two minutes. */
  public int pendingCount() {
    if (pending >= 0 && System.currentTimeMillis() - pendingAt < COUNT_TTL_MS) {
      return pending;
    }
    int n = 0;
    try {
      ModerationRouting.Delegate d = routing.delegate(false);
      if (d != null) {
        JsonNode counts = upstream.postTo(upstream.sibling("adminChallengeApi"), Map.of(
            "action", "sponsors.list",
            "params", Map.of("actingEmail", d.email(), "acting_email", d.email()))).body()
            .path("data").path("application_counts");
        n = counts.path("new").asInt(0) + counts.path("in_review").asInt(0) + counts.path("contacted").asInt(0);
      }
    } catch (Exception e) {
      log.warn("Could not count pending sponsor applications: {}", e.toString());
    }
    pending = n;
    pendingAt = System.currentTimeMillis();
    return n;
  }

  /** After the main site approved an application: record them here as a sponsor too. */
  public void onApproved(String applicationId, String tier) {
    pending = -1;
    try {
      ModerationRouting.Delegate d = routing.delegate(false);
      if (d == null || applicationId == null || applicationId.isBlank()) {
        return;
      }
      JsonNode data = upstream.postTo(upstream.sibling("adminChallengeApi"), Map.of(
          "action", "sponsorApplications.get",
          "params", Map.of("id", applicationId, "actingEmail", d.email(), "acting_email", d.email())))
          .body().path("data");
      JsonNode app = data.has("application") ? data.path("application") : data;
      String email = app.path("contact_email").asText("").trim().toLowerCase();
      if (!email.contains("@")) {
        return;
      }
      String org = firstNonBlank(app.path("organisation_name").asText(""), app.path("company_name").asText(""));
      String contact = app.path("contact_name").asText("");
      Instant now = Instant.now();
      SponsorProfileEntity row = sponsors.findAll().stream()
          .filter(s -> email.equalsIgnoreCase(String.valueOf(s.getContactEmail())))
          .findFirst()
          .orElseGet(() -> {
            SponsorProfileEntity s = new SponsorProfileEntity();
            s.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
            s.setContactEmail(email);
            s.setCreatedDate(now);
            s.setIsSample(false);
            return s;
          });
      row.setName(firstNonBlank(org, contact, email));
      row.setOrganisation(org);
      row.setContactName(contact);
      // "active" is what the Sponsor Portal opens for; anything else reads as
      // "under review".
      row.setStatus("active");
      if (row.getCompetitionIds() == null || row.getCompetitionIds().isBlank()) {
        row.setCompetitionIds("[]");
      }
      row.setUpdatedDate(now);
      sponsors.save(row);
      log.info("Sponsor application {} approved; sponsor profile recorded for {}", applicationId, email);
    } catch (Exception e) {
      log.error("Approved sponsor application {} could not be recorded locally", applicationId, e);
    }
  }

  /**
   * Whether the main site lists this address as an active sponsor, and if so
   * records it here as an active sponsor profile. Covers sponsors approved
   * before approvals created the local record, and sponsors an admin added
   * directly in the Sponsors list.
   */
  public boolean syncFromMainSite(String rawEmail) {
    String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase();
    if (!email.contains("@")) {
      return false;
    }
    try {
      ModerationRouting.Delegate d = routing.delegate(false);
      if (d == null) {
        return false;
      }
      JsonNode list = upstream.postTo(upstream.sibling("adminChallengeApi"), Map.of(
          "action", "sponsors.list",
          "params", Map.of("actingEmail", d.email(), "acting_email", d.email()))).body()
          .path("data").path("sponsors");
      for (JsonNode sp : list) {
        if (email.equalsIgnoreCase(sp.path("contact_email").asText("").trim())
            && sp.path("is_active").asBoolean(true)) {
          Instant now = Instant.now();
          SponsorProfileEntity row = sponsors.findAll().stream()
              .filter(s -> email.equalsIgnoreCase(String.valueOf(s.getContactEmail())))
              .findFirst()
              .orElseGet(() -> {
                SponsorProfileEntity s = new SponsorProfileEntity();
                s.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
                s.setContactEmail(email);
                s.setCreatedDate(now);
                s.setIsSample(false);
                s.setCompetitionIds("[]");
                return s;
              });
          row.setName(firstNonBlank(sp.path("name").asText(""), row.getName(), email));
          row.setOrganisation(firstNonBlank(row.getOrganisation(), sp.path("name").asText("")));
          row.setContactName(firstNonBlank(sp.path("contact_name").asText(""), row.getContactName()));
          row.setStatus("active");
          row.setUpdatedDate(now);
          sponsors.save(row);
          log.info("Sponsor profile for {} synced from the main site's sponsor list", email);
          return true;
        }
      }
    } catch (Exception e) {
      log.warn("Could not check the main site's sponsor list for {}: {}", email, e.toString());
    }
    return false;
  }

  private static String firstNonBlank(String... v) {
    for (String s : v) {
      if (s != null && !s.isBlank()) return s.trim();
    }
    return "";
  }
}
