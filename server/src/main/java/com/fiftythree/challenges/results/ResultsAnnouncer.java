package com.fiftythree.challenges.results;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.user.UserRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

/**
 * Tells everyone with a stake in a challenge that its results are out, once
 * they are published (by an admin, or by the system for an automatic
 * challenge):
 *
 * <ul>
 *   <li>each <b>winner</b>, about their own award;
 *   <li>the <b>judges</b> who were on the panel, with the winners and thanks;
 *   <li>the <b>challenge manager</b> (the host, the admin who created it) and
 *       the admins, with the winners.
 * </ul>
 *
 * <p>Each person gets one email (a winner who is also a manager gets the
 * winner's). A failed send is logged and never undoes the publication.
 */
@Service
public class ResultsAnnouncer {

  private static final Logger log = LoggerFactory.getLogger(ResultsAnnouncer.class);

  private final MailService mail;
  private final UserRepository users;
  private final ChallengeCatalog catalog;
  private final ChallengeWinnerRepository winners;
  private final EntryQueryRepository entries;
  private final JudgingStore judging;
  private final String siteUrl;

  public ResultsAnnouncer(MailService mail, UserRepository users, ChallengeCatalog catalog,
      ChallengeWinnerRepository winners, EntryQueryRepository entries, JudgingStore judging,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.mail = mail;
    this.users = users;
    this.catalog = catalog;
    this.winners = winners;
    this.entries = entries;
    this.judging = judging;
    this.siteUrl = siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.trim().replaceAll("/+$", "");
  }

  /** One line per winner, as the emails list them. */
  record Line(String email, String name, String entryTitle, String award) {}

  /** Emails everyone about the published results of this version. Returns how many emails went out. */
  public int announce(String challengeId, int resultVersion) {
    JsonNode c = catalog.getFull(challengeId).orElse(null);
    if (c == null) return 0;
    String title = c.path("title").asText("").isBlank() ? "your challenge" : c.path("title").asText().trim();
    String link = siteUrl + "/challenges/" + challengeId;

    Map<String, EntryEntity> byId = new LinkedHashMap<>();
    for (EntryEntity e : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) byId.put(e.getId(), e);
    List<ChallengeWinnerEntity> rows = new ArrayList<>(winners.findFor(challengeId, resultVersion));
    rows.sort(Comparator.comparing((ChallengeWinnerEntity w) -> "official".equals(w.getAwardKey()) ? 0 : 1)
        .thenComparing(w -> w.getPlace() == null ? 99 : w.getPlace()));
    List<Line> lines = new ArrayList<>();
    for (ChallengeWinnerEntity w : rows) {
      EntryEntity e = byId.get(w.getEntryId());
      if (e == null) continue;
      lines.add(new Line(lower(e.getCreatorEmail()), nz(e.getCreatorName()),
          nz(e.getTitle()).isBlank() ? "an entry" : e.getTitle().trim(), award(w.getAwardKey(), w.getPlace())));
    }
    String list = lines.isEmpty() ? "  (no winners were recorded)\n"
        : String.join("", lines.stream().map(l -> "  " + l.award() + ": " + l.entryTitle()
            + (l.name().isBlank() ? "" : " by " + l.name()) + "\n").toList());

    Set<String> done = new LinkedHashSet<>();
    int sent = 0;
    // Winners: about their own award(s).
    Map<String, List<Line>> mine = new LinkedHashMap<>();
    for (Line l : lines) if (l.email().contains("@")) mine.computeIfAbsent(l.email(), k -> new ArrayList<>()).add(l);
    for (var e : mine.entrySet()) {
      Line first = e.getValue().get(0);
      String awards = String.join("", e.getValue().stream().map(l -> "  " + l.award() + ": " + l.entryTitle() + "\n").toList());
      sent += send(done, e.getKey(), "Congratulations! You're a winner in " + title,
          "Hi " + firstName(first.name()) + ",\n\n"
              + "The results of " + title + " are in, and you're a winner:\n" + awards + "\n"
              + "See the results and your entry here:\n" + link + "\n\n"
              + "We'll be in touch about your prize. Thank you for taking part!\n\n"
              + "— The 53 Challenges team");
    }
    // Judges on the panel.
    for (CompetitionAssignmentEntity a : judging.accepted(challengeId)) {
      sent += send(done, lower(a.getJudgeEmail()), "Results published: " + title,
          "Hi " + firstName(nz(a.getJudgeName())) + ",\n\n"
              + "Thank you for judging " + title + ". The results are now published:\n" + list + "\n"
              + link + "\n\n"
              + "— The 53 Challenges team");
    }
    // The challenge manager (host, the admin who created it) and the admins.
    Set<String> managers = new LinkedHashSet<>();
    for (JsonNode h : c.path("readiness").path("host_emails")) managers.add(lower(h.asText("")));
    managers.add(lower(c.path("created_by").asText("")));
    try {
      for (String a : users.findAdminEmails(Limit.of(20))) managers.add(lower(a));
    } catch (RuntimeException e) {
      log.warn("Admin list for results of {} unavailable: {}", challengeId, e.toString());
    }
    for (String m : managers) {
      sent += send(done, m, "Results published: " + title,
          "Hi,\n\n"
              + "The results of " + title + " are published and the winners and judges have been emailed.\n\n"
              + "Winners:\n" + list + "\n"
              + link + "\n\n"
              + "— The 53 Challenges team");
    }
    log.info("Results of {} (version {}) announced: {} email(s)", challengeId, resultVersion, sent);
    return sent;
  }

  private int send(Set<String> done, String to, String subject, String body) {
    if (to == null || !to.contains("@") || !done.add(to)) return 0;
    String failure = mail.trySend(to, subject, body);
    if (failure != null) {
      log.warn("Results email to {} not sent: {}", to, failure);
      return 0;
    }
    return 1;
  }

  /** "1st place", "People's Choice" ... */
  static String award(String key, Integer place) {
    String p = place == null ? "" : switch (place) {
      case 1 -> "1st";
      case 2 -> "2nd";
      case 3 -> "3rd";
      default -> place + "th";
    };
    return switch (key == null ? "" : key) {
      case "official" -> p + " place";
      case "peoples_choice" -> "People's Choice" + (place != null && place > 1 ? " (" + p + ")" : "");
      default -> {
        String k = key == null ? "Award" : key.replace('_', ' ');
        yield Character.toUpperCase(k.charAt(0)) + k.substring(1) + (p.isEmpty() ? "" : " (" + p + ")");
      }
    };
  }

  private static String firstName(String name) {
    String n = nz(name).trim();
    return n.isEmpty() ? "there" : n.split("\\s+")[0];
  }

  private static String lower(String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
