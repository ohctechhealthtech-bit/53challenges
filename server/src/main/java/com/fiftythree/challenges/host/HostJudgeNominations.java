package com.fiftythree.challenges.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.entity.JudgeProfileEntity;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.mail.MailService;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Judges a host names in their request ("add my own judges").
 *
 * <p>When the request is sent, each one is put on the judges register (new
 * people inactive, with the nomination on record) and emailed: a new person
 * gets a link to join as a judge, where they fill in their details and
 * consents and become a judge; someone already a judge is told the admin will
 * invite them. When an admin converts the request, the judges who have joined
 * start chosen on the challenge's panel; the rest show as waiting.
 *
 * <p>The request keeps {@code host_judge_invites} (who was emailed, when, and
 * any send error). A failed email never fails the host's request.
 */
@Service
public class HostJudgeNominations {

  private static final Logger log = LoggerFactory.getLogger(HostJudgeNominations.class);

  private final JudgingStore judges;
  private final HostRequestStore requests;
  private final MailService mail;
  private final String siteUrl;

  public HostJudgeNominations(JudgingStore judges, HostRequestStore requests, MailService mail,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.judges = judges;
    this.requests = requests;
    this.mail = mail;
    this.siteUrl = siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.trim().replaceAll("/+$", "");
  }

  /**
   * Nominates and emails the request's judges. With {@code onlyWaiting}, only
   * those who have not joined yet are emailed again (an admin's "resend").
   * Returns how many emails went out.
   */
  public int invite(String requestId, boolean onlyWaiting, String actor) {
    ObjectNode r = requests.get(requestId).orElse(null);
    if (r == null) return 0;
    JsonNode a = r.path("answers");
    String title = first(HostRequestStore.text(r, "working_title"), HostRequestStore.text(a, "challenge_title"),
        "a 53 Challenges challenge");
    String host = first(HostRequestStore.text(a, "organisation_name"), HostRequestStore.text(r, "company_name"),
        HostRequestStore.text(r, "contact_name"), "A host");
    Map<String, ObjectNode> before = new LinkedHashMap<>();
    for (JsonNode n : r.path("host_judge_invites")) {
      if (n instanceof ObjectNode o) before.put(o.path("email").asText(""), o);
    }
    ArrayNode out = requests.node().arrayNode();
    int sent = 0;
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (JsonNode j : a.path("host_judges")) {
      String email = j.path("email").asText("").trim().toLowerCase(Locale.ROOT);
      String name = j.path("name").asText("").trim();
      if (!email.contains("@") || name.isEmpty() || !seen.add(email)) continue;
      ObjectNode row = before.containsKey(email) ? before.get(email).deepCopy() : requests.node();
      row.put("name", name);
      row.put("email", email);
      try {
        JudgeProfileEntity p = judges.nominate(name, email, requestId, title, host, actor);
        boolean active = "active".equals(p.getStatus());
        boolean due = !onlyWaiting ? !row.hasNonNull("emailed_at") : !active;
        if (due) {
          String error = mail.trySend(email, subject(title, active), body(name, title, host, requestId, email, active));
          row.put("emailed_at", Instant.now().toString());
          if (error == null) {
            row.remove("email_error");
            sent++;
          } else {
            row.put("email_error", error);
          }
        }
      } catch (RuntimeException e) {
        log.warn("Could not nominate judge for host request {}: {}", requestId, e.getMessage());
        row.put("email_error", e.getMessage());
      }
      out.add(row);
    }
    if (!out.isEmpty()) {
      r.set("host_judge_invites", out);
      requests.save(r, actor);
    }
    return sent;
  }

  /** Each judge the host named, with whether they have joined (are an active judge) yet. */
  public List<Map<String, Object>> status(ObjectNode r) {
    Map<String, JsonNode> invites = new LinkedHashMap<>();
    for (JsonNode n : r.path("host_judge_invites")) invites.put(n.path("email").asText(""), n);
    List<Map<String, Object>> out = new ArrayList<>();
    for (JsonNode j : r.path("answers").path("host_judges")) {
      String email = j.path("email").asText("").trim().toLowerCase(Locale.ROOT);
      if (!email.contains("@") || out.stream().anyMatch(m -> email.equals(m.get("email")))) continue;
      boolean joined = judges.activeJudge(email).isPresent();
      JsonNode inv = invites.get(email);
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("name", j.path("name").asText("").trim());
      m.put("email", email);
      m.put("status", joined ? "joined" : inv == null || !inv.hasNonNull("emailed_at") ? "not_invited" : "waiting");
      m.put("emailed_at", inv == null ? "" : inv.path("emailed_at").asText(""));
      m.put("email_error", inv == null ? "" : inv.path("email_error").asText(""));
      out.add(m);
    }
    return out;
  }

  static String subject(String title, boolean alreadyJudge) {
    return alreadyJudge ? "You've been asked to judge: " + title : "You're invited to join as a judge: " + title;
  }

  String body(String name, String title, String host, String requestId, String email, boolean alreadyJudge) {
    String first = name.split("\\s+")[0];
    if (alreadyJudge) {
      return "Hi " + first + ",\n\n"
          + host + " has asked for you to judge " + title + " on 53 Challenges.\n\n"
          + "You're already a 53 Challenges judge, so there is nothing to do yet. Once the challenge is set up "
          + "we'll send you the judging invitation, and you accept it in your Judging Control Room:\n"
          + siteUrl + "/judge\n\n"
          + "— The 53 Challenges team";
    }
    String link = siteUrl + "/become-a-judge?nominated=1"
        + "&email=" + enc(email) + "&name=" + enc(name) + "&for=" + enc(requestId)
        + "&challenge=" + enc(title) + "&host=" + enc(host);
    return "Hi " + first + ",\n\n"
        + host + " has asked for you to judge their challenge, " + title + ", on 53 Challenges.\n\n"
        + "To accept, join as a judge here. It takes a few minutes: confirm your email, add a few details "
        + "about your experience and agree to the judging, child-safety and privacy policies.\n"
        + link + "\n\n"
        + "Once you've joined you're a 53 Challenges judge, and we'll send you the invitation for " + title
        + " when the challenge is set up.\n\n"
        + "If you weren't expecting this, you can ignore this email.\n\n"
        + "— The 53 Challenges team";
  }

  private static String enc(String s) {
    return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
  }

  private static String first(String... values) {
    for (String v : values) if (v != null && !v.isBlank()) return v.trim();
    return "";
  }
}
