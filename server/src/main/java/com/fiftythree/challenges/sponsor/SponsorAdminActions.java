package com.fiftythree.challenges.sponsor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.mail.MailService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Admin > Sponsors on this site's own data ({@code sponsors.*},
 * {@code sponsorApplications.*}; envelope {@code {ok, data}}).
 */
@Component
public class SponsorAdminActions {

  public static final Set<String> ACTIONS = Set.of("sponsors.list", "sponsors.get", "sponsors.create",
      "sponsors.update", "sponsors.delete", "sponsorApplications.get", "sponsorApplications.decide",
      "sponsorApplications.contact");

  private static final List<String> AD_TYPES = List.of("product", "pamphlet", "banner", "offer");
  private static final Set<String> SPONSOR_FIELDS = Set.of("name", "tier", "logo_url", "website_url",
      "contact_name", "contact_email", "description", "season", "is_active", "contribution_amount", "sort_order",
      "ad_assets");

  private final SponsorStore store;
  private final SponsorPipeline pipeline;
  private final MailService mail;
  private final String siteUrl;

  public SponsorAdminActions(SponsorStore store, SponsorPipeline pipeline, MailService mail,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this.store = store;
    this.pipeline = pipeline;
    this.mail = mail;
    this.siteUrl = siteUrl.replaceAll("/+$", "");
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  public ResponseEntity<?> handle(String action, Map<String, Object> p, String actor) {
    try {
      return ResponseEntity.ok(Map.of("ok", true, "data", data(action, p, actor)));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.status(400).body(Map.of("ok", false,
          "error", Map.of("code", "invalid", "message", e.getMessage())));
    }
  }

  private Object data(String action, Map<String, Object> p, String actor) {
    String id = str(p.get("id"));
    return switch (action) {
      case "sponsors.list" -> list(p);
      case "sponsors.get" -> Map.of("sponsor", store.sponsor(id)
          .orElseThrow(() -> new IllegalArgumentException("This sponsor no longer exists.")));
      case "sponsors.create" -> Map.of("sponsor", saveSponsor(store.node(), map(p.get("sponsor")), actor));
      case "sponsors.update" -> Map.of("sponsor", saveSponsor(store.sponsor(id)
          .orElseThrow(() -> new IllegalArgumentException("This sponsor no longer exists.")), map(p.get("sponsor")), actor));
      case "sponsors.delete" -> {
        store.deleteSponsor(id);
        yield Map.of("deleted", true);
      }
      case "sponsorApplications.get" -> {
        ObjectNode a = application(id);
        if (!a.path("is_read").asBoolean(false)) {
          a.put("is_read", true);
          store.saveApplication(a, actor);
        }
        yield Map.of("application", a);
      }
      case "sponsorApplications.decide" -> Map.of("application", decide(application(id), p, actor));
      case "sponsorApplications.contact" -> Map.of("application", contact(application(id), p, actor));
      default -> throw new IllegalArgumentException("Unknown action " + action);
    };
  }

  private ObjectNode application(String id) {
    return store.application(id).orElseThrow(() -> new IllegalArgumentException("This application no longer exists."));
  }

  private Map<String, Object> list(Map<String, Object> p) {
    String tier = str(p.get("tier"));
    String active = str(p.get("active"));
    String season = str(p.get("season"));
    String search = str(p.get("search")).toLowerCase(Locale.ROOT);
    String appStatus = str(p.get("applicationStatus"));

    List<ObjectNode> all = store.sponsors();
    List<ObjectNode> shown = new ArrayList<>();
    Map<String, Integer> byTier = new TreeMap<>();
    int activeCount = 0;
    int withAds = 0;
    double contributionTotal = 0;
    for (ObjectNode s : all) {
      boolean isActive = s.path("is_active").asBoolean(true);
      int ads = s.path("ad_assets").size();
      s.put("ad_asset_count", ads);
      byTier.merge(s.path("tier").asText("community"), 1, Integer::sum);
      if (isActive) activeCount++;
      if (ads > 0) withAds++;
      contributionTotal += s.path("contribution_amount").asDouble(0);
      if (!tier.isEmpty() && !tier.equals(s.path("tier").asText())) continue;
      if (!active.isEmpty() && Boolean.parseBoolean(active) != isActive) continue;
      if (!season.isEmpty() && !season.equals(s.path("season").asText())) continue;
      if (!search.isEmpty() && !(s.path("name").asText("") + " " + s.path("contact_name").asText(""))
          .toLowerCase(Locale.ROOT).contains(search)) continue;
      shown.add(s);
    }
    shown.sort((a, b) -> Double.compare(a.path("sort_order").asDouble(0), b.path("sort_order").asDouble(0)));

    Map<String, Object> counts = new LinkedHashMap<>();
    counts.put("total", all.size());
    counts.put("active", activeCount);
    counts.put("hidden", all.size() - activeCount);
    counts.put("with_ads", withAds);
    counts.put("contribution_total", contributionTotal);
    counts.put("by_tier", byTier);

    List<ObjectNode> applications = store.applications();
    Map<String, Integer> appCounts = new LinkedHashMap<>();
    SponsorStore.APPLICATION_STATUSES.forEach(s -> appCounts.put(s, 0));
    int unread = 0;
    for (ObjectNode a : applications) {
      appCounts.merge(a.path("status").asText("new"), 1, Integer::sum);
      if (!a.path("is_read").asBoolean(false)) unread++;
    }
    appCounts.put("unread", unread);
    appCounts.put("total", applications.size());
    List<ObjectNode> apps = appStatus.isEmpty() ? applications
        : applications.stream().filter(a -> appStatus.equals(a.path("status").asText("new"))).toList();

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("note", "");
    out.put("count", shown.size());
    out.put("tiers", SponsorStore.TIERS);
    out.put("counts", counts);
    out.put("application_counts", appCounts);
    out.put("application_statuses", SponsorStore.APPLICATION_STATUSES);
    out.put("prospect_count", store.pendingCount());
    out.put("ad_asset_types", AD_TYPES);
    out.put("sponsors", shown);
    out.put("applications", apps);
    return out;
  }

  private ObjectNode saveSponsor(ObjectNode s, Map<String, Object> values, String actor) {
    values.forEach((k, v) -> {
      if (SPONSOR_FIELDS.contains(k)) s.set(k, store.docs().mapper().valueToTree(v));
    });
    if (s.path("name").asText("").isBlank()) throw new IllegalArgumentException("A sponsor needs a name.");
    String tier = s.path("tier").asText("");
    if (tier.isEmpty()) s.put("tier", "community");
    else if (!SponsorStore.TIERS.contains(tier)) throw new IllegalArgumentException("Unknown tier " + tier);
    if (!s.has("is_active")) s.put("is_active", true);
    if (s.path("ad_assets").isArray()) {
      for (JsonNode a : s.path("ad_assets")) {
        String type = a.path("type").asText("");
        if (!type.isEmpty() && !AD_TYPES.contains(type)) throw new IllegalArgumentException("Unknown ad type " + type);
      }
    } else {
      s.putArray("ad_assets");
    }
    return store.saveSponsor(s, actor);
  }

  private ObjectNode decide(ObjectNode a, Map<String, Object> p, String actor) {
    String decision = str(p.get("decision"));
    String status = a.path("status").asText("new");
    if (!SponsorStore.PENDING.contains(status)) {
      throw new IllegalArgumentException("This application has already been " + status + ".");
    }
    String to = a.path("contact_email").asText("");
    String name = a.path("contact_name").asText("there");
    if (Set.of("approve", "approved").contains(decision)) {
      String tier = str(p.get("tier")).isEmpty() ? a.path("suggested_tier").asText("community") : str(p.get("tier"));
      if (!SponsorStore.TIERS.contains(tier)) throw new IllegalArgumentException("Choose a tier.");
      a.put("status", "approved");
      a.put("tier", tier);
      a.put("decided_by", actor);
      a.put("decided_at", Instant.now().toString());
      store.saveApplication(a, actor);
      // The sponsor appears in the Sponsors list.
      ObjectNode s = store.activeSponsorFor(to).orElseGet(store::node);
      s.put("name", first(a.path("organisation_name").asText(""), name));
      s.put("tier", tier);
      s.put("contact_name", a.path("contact_name").asText(""));
      s.put("contact_email", to);
      s.put("website_url", a.path("website").asText(""));
      s.put("season", String.valueOf(java.time.Year.now().getValue()));
      s.put("is_active", true);
      s.put("application_id", a.path("id").asText());
      if (!s.has("ad_assets")) s.putArray("ad_assets");
      store.saveSponsor(s, actor);
      pipeline.onApproved(a.path("id").asText(), tier);
      mail.send(to, "Your 53 Challenges sponsorship application is approved",
          "Hi " + name + ",\n\nGood news: your sponsorship application has been approved at the "
              + tier + " tier. Sign in to your Sponsor Portal to get started:\n" + siteUrl + "/login\n\n— The 53 Challenges team");
    } else if (Set.of("reject", "rejected").contains(decision)) {
      String reason = str(p.get("reason"));
      if (reason.isEmpty()) throw new IllegalArgumentException("Give a reason for declining.");
      a.put("status", "rejected");
      a.put("decision_reason", reason);
      a.put("decided_by", actor);
      a.put("decided_at", Instant.now().toString());
      store.saveApplication(a, actor);
      pipeline.recount();
      mail.send(to, "Your 53 Challenges sponsorship application",
          "Hi " + name + ",\n\nThank you for applying to sponsor on 53 Challenges. We're not able to go ahead "
              + "this time:\n\n" + reason + "\n\n— The 53 Challenges team");
    } else {
      throw new IllegalArgumentException("Approve or reject.");
    }
    return a;
  }

  private ObjectNode contact(ObjectNode a, Map<String, Object> p, String actor) {
    String subject = str(p.get("subject"));
    String message = str(p.get("message"));
    if (subject.isEmpty() || message.isEmpty()) throw new IllegalArgumentException("A subject and a message are needed.");
    boolean sent = mail.send(a.path("contact_email").asText(""), subject, message + "\n\n— The 53 Challenges team");
    ArrayNode log = a.path("messages").isArray() ? (ArrayNode) a.path("messages") : a.putArray("messages");
    ObjectNode m = log.addObject();
    m.put("subject", subject);
    m.put("message", message);
    m.put("sent_by", actor);
    m.put("sent_at", Instant.now().toString());
    m.put("emailed", sent);
    if (Set.of("new", "in_review").contains(a.path("status").asText("new"))) a.put("status", "contacted");
    a.put("is_read", true);
    return store.saveApplication(a, actor);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> map(Object v) {
    return v instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
  }

  private static String first(String... v) {
    for (String s : v) if (s != null && !s.isBlank()) return s.trim();
    return "";
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
