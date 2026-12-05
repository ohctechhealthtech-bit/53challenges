package com.fiftythree.challenges.automation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.user.UserRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

/**
 * Tells the admins when finalist selection finishes or needs them.
 *
 * <p>Phase 1 sends a plain admin email. Phase 3 replaces this with the
 * tracked notification service (delivery records, retry, in-platform inbox),
 * which is also where entrant and judge messages will go.
 */
@Service
public class AutomationNotifier {

  private static final Logger log = LoggerFactory.getLogger(AutomationNotifier.class);

  private final MailService mail;
  private final UserRepository users;
  private final String siteUrl;

  public AutomationNotifier(MailService mail, UserRepository users,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.mail = mail;
    this.users = users;
    this.siteUrl = siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.replaceAll("/+$", "");
  }

  public void finalistsConfirmed(JsonNode challenge, int count) {
    String title = title(challenge);
    send("Finalists confirmed: " + title,
        "Public voting for " + title + " has closed. The votes were checked and frozen, and "
            + count + " finalists were selected under the published rules.\n\n"
            + "Review them in the admin dashboard (Results tab): " + link(challenge));
  }

  public void finalistsNeedReview(JsonNode challenge, String status, String reason) {
    String title = title(challenge);
    String what = FinalistSelector.INTEGRITY_REVIEW.equals(status)
        ? "Flagged votes could change who qualifies, so the finalist list is on hold."
        : "The published tie-break could not separate the entries at the cut-off, so the finalist list is on hold.";
    send("Action needed: finalists for " + title,
        "Public voting for " + title + " has closed. " + what + "\n\n" + (reason == null ? "" : reason + "\n\n")
            + "Nothing has been published and no entrant has been told anything.\n\n"
            + "Open the admin dashboard (Results tab) to review: " + link(challenge));
  }

  public void resultsReadyForApproval(JsonNode challenge) {
    String title = title(challenge);
    send("Results ready to approve: " + title,
        "Judging for " + title + " is complete and the results have been calculated under the published rules.\n\n"
            + "Any one admin can check and approve them in the admin dashboard (Results tab): " + link(challenge));
  }

  private static final java.util.Map<String, String> STAGE = java.util.Map.of(
      "active", "open for entries", "voting", "move to public voting", "judging", "move to judging",
      "completed", "finish");

  /** A due stage change is waiting on something only people can resolve. */
  public void lifecycleHeld(JsonNode challenge, String to, List<String> reasons, String hostEmail) {
    String title = title(challenge);
    String subject = "Waiting: " + title + " cannot " + STAGE.getOrDefault(to, "move on") + " yet";
    String body = title + " is due to " + STAGE.getOrDefault(to, "move to its next stage")
        + ", but these are still outstanding:\n\n- " + String.join("\n- ", reasons)
        + "\n\nIt moves on by itself within a minute of the last one being resolved. Nothing has been "
        + "approved automatically.\n\nOpen the challenge: " + siteUrl + "/dashboard?tab=challenges&challenge="
        + challenge.path("id").asText("");
    send(subject, body);
    if (hostEmail != null && !hostEmail.isBlank()) {
      String failure = mail.trySend(hostEmail, subject, body);
      if (failure != null) log.warn("Lifecycle hold email to the host not sent: {}", failure);
    }
  }

  private void send(String subject, String body) {
    List<String> admins = users.findAdminEmails(Limit.of(20));
    for (String to : admins) {
      String failure = mail.trySend(to, subject, body);
      if (failure != null) log.warn("Automation email to {} not sent: {}", to, failure);
    }
  }

  private String link(JsonNode c) {
    return siteUrl + "/dashboard?tab=results&challenge=" + c.path("id").asText("");
  }

  private static String title(JsonNode c) {
    String t = c.path("title").asText("");
    return t.isBlank() ? "a challenge" : t;
  }
}
