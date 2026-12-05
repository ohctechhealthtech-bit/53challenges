package com.fiftythree.challenges.judging.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.mail.MailService;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The email a judge gets when they are invited to judge a challenge.
 *
 * <p>Before this, an invitation only appeared in the Judging Control Room, so
 * a judge who didn't happen to sign in never knew they had been asked. The
 * email says which challenge, when voting closes (in the challenge's own
 * Australian time zone) and links to the control room, where they accept or
 * decline. It carries no entrant information: judging is blind.
 *
 * <p>A failed send never undoes the invitation; the caller records the
 * outcome so an admin can see it and resend.
 */
@Service
public class JudgeInviteMailer {

  private static final ZoneId DEFAULT_ZONE = ZoneId.of("Australia/Sydney");
  private static final DateTimeFormatter WHEN =
      DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a z", Locale.forLanguageTag("en-AU"));

  private final MailService mail;
  private final String siteUrl;

  public JudgeInviteMailer(MailService mail, @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.mail = mail;
    this.siteUrl = siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.trim().replaceAll("/+$", "");
  }

  /** Sends the invitation. Returns null when it went out, otherwise why it didn't. */
  public String send(CompetitionAssignmentEntity a, JsonNode challenge) {
    String title = text(challenge, "title", a.getCompetitionTitle(), "a 53 Challenges competition");
    return mail.trySend(a.getJudgeEmail(), subject(title), body(a, challenge, title));
  }

  /** Tells a judge their invitation was withdrawn. Returns null when it went out, otherwise why it didn't. */
  public String sendWithdrawn(CompetitionAssignmentEntity a, JsonNode challenge) {
    String title = text(challenge, "title", a.getCompetitionTitle(), "a 53 Challenges competition");
    String name = a.getJudgeName() == null || a.getJudgeName().isBlank() ? "there" : a.getJudgeName().trim().split("\\s+")[0];
    return mail.trySend(a.getJudgeEmail(), "Judging invitation withdrawn: " + title,
        "Hi " + name + ",\n\n"
            + "Your invitation to judge " + title + " on 53 Challenges has been withdrawn, so there is nothing "
            + "you need to do. Thank you for your time — we hope to invite you to judge another challenge soon.\n\n"
            + "— The 53 Challenges team");
  }

  static String subject(String title) {
    return "You're invited to judge: " + title;
  }

  String body(CompetitionAssignmentEntity a, JsonNode c, String title) {
    String name = a.getJudgeName() == null || a.getJudgeName().isBlank() ? "there" : a.getJudgeName().trim().split("\\s+")[0];
    StringBuilder details = new StringBuilder();
    details.append("  Challenge: ").append(title).append('\n');
    String category = text(c, "category", null, "");
    if (!category.isEmpty()) details.append("  Category: ").append(pretty(category)).append('\n');
    String stage = text(c, "stage", null, "");
    if (!stage.isEmpty()) details.append("  Level: ").append(pretty(stage)).append('\n');
    String closes = when(c, "voting_ends_at", "voting_end_date");
    if (!closes.isEmpty()) details.append("  Public voting closes: ").append(closes).append('\n');

    return "Hi " + name + ",\n\n"
        + "You've been invited to judge " + title + " on 53 Challenges.\n\n"
        + details
        + "\n"
        + "Please accept or decline the invitation in your Judging Control Room. Once you accept, "
        + "the entries open there for scoring:\n"
        + siteUrl + "/judge\n\n"
        + "Judging is blind: you'll see each entry, not who made it. If you have a conflict of interest "
        + "with anyone taking part (for example a family member or student has entered), please decline "
        + "and let us know.\n\n"
        + "— The 53 Challenges team";
  }

  /** A stored instant shown in the challenge's time zone (Sydney when none is set). */
  private static String when(JsonNode c, String... keys) {
    if (c == null) return "";
    for (String k : keys) {
      String raw = c.path(k).asText("");
      if (raw.isBlank()) continue;
      try {
        Instant at = raw.length() <= 10 ? Instant.parse(raw + "T00:00:00Z") : Instant.parse(raw);
        return WHEN.format(at.atZone(zone(c)));
      } catch (Exception ignored) {
        // Not an ISO instant; try the next key.
      }
    }
    return "";
  }

  private static ZoneId zone(JsonNode c) {
    String tz = c.path("time_zone").asText("");
    try {
      return tz.isBlank() ? DEFAULT_ZONE : ZoneId.of(tz);
    } catch (Exception e) {
      return DEFAULT_ZONE;
    }
  }

  private static String text(JsonNode c, String key, String fallback, String empty) {
    String v = c == null ? "" : c.path(key).asText("");
    if (!v.isBlank()) return v.trim();
    return fallback == null || fallback.isBlank() ? empty : fallback.trim();
  }

  private static String pretty(String s) {
    String t = s.replace('_', ' ').replace('-', ' ').trim();
    return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
  }
}
