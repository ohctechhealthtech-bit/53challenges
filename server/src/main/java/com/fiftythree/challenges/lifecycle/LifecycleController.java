package com.fiftythree.challenges.lifecycle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.support.DocStore;
import com.fiftythree.challenges.support.RateLimiter;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code challengeLifecycle}: a challenge's lifecycle, fresh (the Vote page
 * asks again when its countdown reaches zero, rather than trusting the
 * browser's clock); and "Notify me when voting opens".
 *
 * <pre>
 *   {action: "get",       challenge_id}  -> {lifecycle, notify: {subscribed}}
 *   {action: "notify_me", challenge_id}  -> {ok, subscribed}   signed in only
 *   {action: "cancel_notify", challenge_id} -> {ok, subscribed: false}
 * </pre>
 *
 * The emails go out from a job every few minutes, once per person and
 * challenge, when the lifecycle says voting is open.
 */
@RestController
public class LifecycleController {

  private static final Logger log = LoggerFactory.getLogger(LifecycleController.class);
  static final String KIND = "voting_reminder";

  private final ChallengeLifecycle lifecycle;
  private final ChallengeCatalog catalog;
  private final DocStore docs;
  private final CallerResolver caller;
  private final MailService mail;
  private final String siteUrl;
  private final RateLimiter subscribes = new RateLimiter(20, Duration.ofHours(1));

  public LifecycleController(ChallengeLifecycle lifecycle, ChallengeCatalog catalog, DocStore docs,
      CallerResolver caller, MailService mail, @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.lifecycle = lifecycle;
    this.catalog = catalog;
    this.docs = docs;
    this.caller = caller;
    this.mail = mail;
    this.siteUrl = siteUrl.replaceAll("/+$", "");
  }

  @PostMapping("/api/apps/{appId}/functions/challengeLifecycle")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String action = str(request.get("action")).isEmpty() ? "get" : str(request.get("action"));
    String challengeId = str(request.get("challenge_id"));
    JsonNode challenge = challengeId.isEmpty() ? null : catalog.get(challengeId).orElse(null);
    if (challenge == null || !ChallengeCatalog.PUBLIC_STATUSES.contains(challenge.path("status").asText(""))) {
      return ResponseEntity.status(404).body(Map.of("error", "This challenge could not be found."));
    }
    String email = caller.email(str(request.get("session_token")));
    String key = challengeId + "|" + norm(email);
    switch (action) {
      case "get" -> {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("lifecycle", lifecycle.resolve(challenge));
        out.put("notify", Map.of("subscribed", email != null && docs.get(KIND, key).isPresent()));
        return ResponseEntity.ok(out);
      }
      case "notify_me" -> {
        if (email == null) {
          return ResponseEntity.status(401).body(Map.of("error", "Please sign in so we know where to send the reminder."));
        }
        if (!subscribes.allow(norm(email))) {
          return ResponseEntity.status(429).body(Map.of("error", "Too many requests. Please try again later."));
        }
        if (docs.get(KIND, key).isEmpty()) {
          ObjectNode d = docs.node();
          d.put("id", key);
          d.put("challenge_id", challengeId);
          d.put("email", norm(email));
          d.put("notified", false);
          docs.save(KIND, d, norm(email));
        }
        return ResponseEntity.ok(Map.of("ok", true, "subscribed", true));
      }
      case "cancel_notify" -> {
        if (email != null) docs.delete(KIND, key);
        return ResponseEntity.ok(Map.of("ok", true, "subscribed", false));
      }
      default -> {
        return ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      }
    }
  }

  /** Emails everyone waiting for a challenge whose voting has opened (each once). */
  @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT2M")
  public int sendDueReminders() {
    List<ObjectNode> waiting = docs.list(KIND).stream().filter(d -> !d.path("notified").asBoolean(false)).toList();
    if (waiting.isEmpty()) return 0;
    Set<String> open = new HashSet<>();
    Set<String> checked = new HashSet<>();
    int sent = 0;
    for (ObjectNode d : waiting) {
      String cid = d.path("challenge_id").asText();
      if (checked.add(cid)) {
        lifecycle.of(cid).ifPresent(l -> {
          Object v = l.get("voting");
          if (v instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("open"))) open.add(cid);
        });
      }
      if (!open.contains(cid)) continue;
      JsonNode c = catalog.get(cid).orElse(null);
      if (c == null) continue;
      String title = c.path("title").asText("the challenge");
      String closes = formatOfficial(c.path("voting_ends_at").asText(""), c.path("time_zone").asText(""));
      boolean ok = mail.send(d.path("email").asText(), "Voting is now open: " + title,
          "Voting has just opened for " + title + ".\n\n"
              + "Watch the entries and vote for your favourites — you can vote for as many as you like, once each."
              + (closes.isEmpty() ? "" : "\n\n  Voting closes: " + closes)
              + "\n\n" + siteUrl + "/challenges/" + cid + "/vote\n\n— The 53 Challenges team");
      d.put("notified", true);
      d.put("notified_at", Instant.now().toString());
      d.put("emailed", ok);
      docs.save(KIND, d, "system");
      if (ok) sent++;
    }
    if (sent > 0) log.info("Sent {} voting-open reminder(s)", sent);
    return sent;
  }

  /** "30-12-2026, 9:00 am AEDT" in the challenge's own zone. */
  static String formatOfficial(String iso, String zone) {
    if (iso == null || iso.isBlank()) return "";
    try {
      ZoneId z = ChallengeCatalog.TIME_ZONES.contains(zone) ? ZoneId.of(zone) : ZoneId.of(ChallengeCatalog.DEFAULT_TIME_ZONE);
      return DateTimeFormatter.ofPattern("dd-MM-yyyy, h:mm a z", Locale.forLanguageTag("en-AU"))
          .format(Instant.parse(iso).atZone(z));
    } catch (Exception e) {
      return "";
    }
  }

  private static String norm(String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
