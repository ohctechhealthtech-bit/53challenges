package com.fiftythree.challenges.moderation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.user.UserEntity;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Emails each reviewer about entries waiting on them.
 *
 * <p>Admins are reminded about entries on admin-managed challenges; a host
 * about entries on their own host-managed challenges (see ModerationRouting).
 * The first reminder goes as soon as something is waiting, then at most one
 * every 12 hours while anything still is. When a reviewer's queue empties,
 * their record is cleared, so the next new entry reminds them straight away.
 */
@Service
public class ApprovalReminderService {

  private static final Logger log = LoggerFactory.getLogger(ApprovalReminderService.class);

  static final Duration EVERY = Duration.ofHours(12);
  private static final int LISTED = 10;

  private final ModerationRouting routing;
  private final ApprovalReminderRepository reminders;
  private final MailService mail;
  private final String siteUrl;
  private final boolean enabled;
  private final Clock clock;

  @Autowired
  public ApprovalReminderService(ModerationRouting routing, ApprovalReminderRepository reminders,
      MailService mail,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl,
      @Value("${app.approval-reminders.enabled:true}") boolean enabled) {
    this(routing, reminders, mail, siteUrl, enabled, Clock.systemUTC());
  }

  ApprovalReminderService(ModerationRouting routing, ApprovalReminderRepository reminders, MailService mail,
      String siteUrl, boolean enabled, Clock clock) {
    this.routing = routing;
    this.reminders = reminders;
    this.mail = mail;
    this.siteUrl = (siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.trim())
        .replaceAll("/+$", "");
    this.enabled = enabled;
    this.clock = clock;
  }

  /** Runs every 30 minutes; each reviewer still hears at most once per 12 hours. */
  @Scheduled(fixedDelayString = "PT30M", initialDelayString = "PT3M")
  public void tick() {
    if (!enabled) {
      return;
    }
    try {
      run();
    } catch (Exception e) {
      log.error("Approval reminder run failed", e);
    }
  }

  /** One pass. Returns how many reminders were sent. */
  int run() {
    ModerationRouting.Delegate d = routing.delegate(true);
    if (d == null) {
      return 0;
    }
    // Who is waited on, and for what.
    Map<String, List<JsonNode>> byReviewer = new LinkedHashMap<>();
    Map<String, Boolean> asHost = new LinkedHashMap<>();
    List<String> admins = new ArrayList<>();
    for (UserEntity u : routing.adminUsers()) {
      admins.add(ModerationRouting.norm(u.getEmail()));
    }
    for (JsonNode e : d.entries()) {
      ModerationRouting.Route r = routing.route(e);
      if (r.forAdmins()) {
        for (String a : admins) {
          byReviewer.computeIfAbsent(a, k -> new ArrayList<>()).add(e);
          asHost.putIfAbsent(a, false);
        }
      } else {
        byReviewer.computeIfAbsent(r.hostEmail(), k -> new ArrayList<>()).add(e);
        asHost.putIfAbsent(r.hostEmail(), true);
      }
    }

    Instant now = clock.instant();
    int sent = 0;
    for (Map.Entry<String, List<JsonNode>> w : byReviewer.entrySet()) {
      String to = w.getKey();
      List<JsonNode> pending = w.getValue();
      Optional<ApprovalReminderEntity> last = reminders.findById(to);
      boolean due = last.isEmpty() || !last.get().getLastSentAt().plus(EVERY).isAfter(now);
      if (!due) {
        continue;
      }
      boolean host = Boolean.TRUE.equals(asHost.get(to)) && !admins.contains(to);
      if (mail.send(to, subject(pending.size()), body(pending, host))) {
        ApprovalReminderEntity rec = last.orElseGet(ApprovalReminderEntity::new);
        rec.setRecipientEmail(to);
        rec.setLastSentAt(now);
        rec.setLastCount(pending.size());
        rec.setUpdatedDate(now);
        reminders.save(rec);
        sent++;
      }
    }
    // Nothing waiting on them any more: forget, so a new entry reminds at once.
    for (ApprovalReminderEntity rec : reminders.findAll()) {
      if (!byReviewer.containsKey(rec.getRecipientEmail())) {
        reminders.delete(rec);
      }
    }
    if (sent > 0) {
      log.info("Sent {} approval reminder(s)", sent);
    }
    return sent;
  }

  private static String subject(int n) {
    return n == 1 ? "1 entry is waiting for your approval" : n + " entries are waiting for your approval";
  }

  private String body(List<JsonNode> pending, boolean host) {
    StringBuilder b = new StringBuilder();
    b.append(pending.size() == 1 ? "An entry is" : pending.size() + " entries are")
        .append(" waiting for your review on 53 Challenges:\n\n");
    for (int i = 0; i < Math.min(LISTED, pending.size()); i++) {
      JsonNode e = pending.get(i);
      b.append("- ").append(text(e, "title", "Untitled entry"))
          .append(" (").append(text(e, "challenge_title", "challenge")).append(")");
      String who = text(e, "creator_name", "");
      if (!who.isEmpty()) {
        b.append(" by ").append(who);
      }
      b.append("\n");
    }
    if (pending.size() > LISTED) {
      b.append("- and ").append(pending.size() - LISTED).append(" more\n");
    }
    b.append("\nReview them here:\n")
        .append(siteUrl).append(host ? "/host-dashboard" : "/dashboard?tab=approvals").append("\n\n")
        .append("Entries only become public and votable once approved. We'll remind you every 12 hours "
            + "while any are still waiting.\n\n— 53 Challenges");
    return b.toString();
  }

  private static String text(JsonNode n, String field, String fallback) {
    String v = n.path(field).asText("").trim();
    return v.isEmpty() ? fallback : v;
  }
}
