package com.fiftythree.challenges.viral;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.security.CallerResolver;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 53 Second Viral Challenges.
 *
 * <pre>
 *   list            -> {challenges}   published ones, anyone
 *   get {slug|id|upstream_challenge_id} -> {challenge}  published (admins: any)
 *   admin_list      -> {challenges}   every status, admin
 *   save {challenge}                  create or update, admin
 *   duplicate {id}                    copy as a new draft, admin
 *   set_status {id, status}           draft | published | archived, admin
 *   link {id, upstream_challenge_id}  the challenge entries/votes go to, admin
 *   delete {id}                       admin
 *   entry_checks {challenge_id}       consent/video checks per entry, admin
 * </pre>
 *
 * Publishing needs the hook, description, steps, the hero, card and share
 * images with alt text, and a linked challenge: a challenge is not complete
 * until its images show the actual activity.
 */
@RestController
public class ViralChallengeController {

  private static final Logger log = LoggerFactory.getLogger(ViralChallengeController.class);
  private static final Set<String> STATUSES = Set.of("draft", "published", "archived");

  private final ViralChallengeRepository repo;
  private final ViralEntryCheckRepository checks;
  private final CallerResolver caller;
  private final ObjectMapper mapper;

  public ViralChallengeController(ViralChallengeRepository repo, ViralEntryCheckRepository checks,
      CallerResolver caller, ObjectMapper mapper) {
    this.repo = repo;
    this.checks = checks;
    this.caller = caller;
    this.mapper = mapper;
  }

  private final com.fiftythree.challenges.support.ShortCache<List<Map<String, Object>>> publishedList =
      new com.fiftythree.challenges.support.ShortCache<>(10_000, 4);

  @PostMapping("/api/apps/{appId}/functions/viralChallenges")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> req = body == null ? Map.of() : body;
    String action = str(req.get("action"));
    try {
      if ("list".equals(action)) {
        // Public and the same for everyone: a 10-second cache (ShortCache).
        List<Map<String, Object>> out = publishedList.get("list", () -> {
          List<Map<String, Object>> fresh = new ArrayList<>();
          for (ViralChallengeEntity v : repo.findByStatusOrderBySortOrderAscCreatedDateAsc("published")) {
            fresh.add(view(v, false));
          }
          return List.copyOf(fresh);
        });
        return ResponseEntity.ok(Map.of("challenges", out));
      }
      if ("get".equals(action)) {
        boolean admin = caller.isAdmin(str(req.get("session_token")));
        Optional<ViralChallengeEntity> v = find(req);
        if (v.isEmpty() || (!admin && !"published".equals(v.get().getStatus()))) {
          return ResponseEntity.status(404).body(Map.of("error", "Challenge not found."));
        }
        return ResponseEntity.ok(Map.of("challenge", view(v.get(), admin)));
      }

      String token = str(req.get("session_token"));
      if (!caller.isAdmin(token)) {
        return ResponseEntity.status(403).body(Map.of("error", "Admin access required"));
      }
      String me = caller.email(token);
      // An admin edit shows on the public list at once, not after the cache TTL.
      publishedList.clear();
      return switch (action) {
        case "admin_list" -> {
          List<Map<String, Object>> out = new ArrayList<>();
          for (ViralChallengeEntity v : repo.findAllByOrderBySortOrderAscCreatedDateAsc()) out.add(view(v, true));
          yield ResponseEntity.ok(Map.of("challenges", out));
        }
        case "save" -> save(req.get("challenge") instanceof Map<?, ?> m ? m : Map.of(), me);
        case "duplicate" -> duplicate(str(req.get("id")), me);
        case "set_status" -> setStatus(str(req.get("id")), str(req.get("status")));
        case "link" -> link(str(req.get("id")), str(req.get("upstream_challenge_id")));
        case "delete" -> {
          repo.deleteById(str(req.get("id")));
          yield ResponseEntity.ok(Map.of("ok", true));
        }
        case "entry_checks" -> ResponseEntity.ok(Map.of("checks",
            checks.findByChallengeIdOrderByCreatedDateDesc(str(req.get("challenge_id")))));
        default -> ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      };
    } catch (Exception e) {
      log.error("viralChallenges {} failed", action, e);
      return ResponseEntity.status(500).body(Map.of("error", "Something went wrong. Please try again."));
    }
  }

  private Optional<ViralChallengeEntity> find(Map<String, Object> req) {
    String slug = str(req.get("slug"));
    if (!slug.isEmpty()) return repo.findBySlug(slug);
    String up = str(req.get("upstream_challenge_id"));
    if (!up.isEmpty()) return repo.findFirstByUpstreamChallengeId(up);
    String id = str(req.get("id"));
    return id.isEmpty() ? Optional.empty() : repo.findById(id);
  }

  private ResponseEntity<?> save(Map<?, ?> in, String me) throws Exception {
    String id = str(in.get("id"));
    ViralChallengeEntity v = id.isEmpty() ? null : repo.findById(id).orElse(null);
    String title = ViralContent.text(in.get("title"), 255);
    if (title.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "A title is required."));
    String slug = slugify(str(in.get("slug")).isEmpty() ? title : str(in.get("slug")));
    Optional<ViralChallengeEntity> clash = repo.findBySlug(slug);
    if (clash.isPresent() && (v == null || !clash.get().getId().equals(v.getId()))) {
      return ResponseEntity.status(409).body(Map.of("error", "Another challenge already uses the address \"" + slug + "\"."));
    }
    Instant now = Instant.now();
    if (v == null) {
      v = new ViralChallengeEntity();
      v.setId(newId());
      v.setStatus("draft");
      v.setCreatedBy(me);
      v.setCreatedDate(now);
    }
    Map<String, Object> content = ViralContent.clean(in.get("content") instanceof Map<?, ?> c ? c : Map.of());
    if ("published".equals(v.getStatus()) && !ViralContent.missingForPublish(content).isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error",
          "A published challenge still needs: " + String.join(", ", ViralContent.missingForPublish(content))
              + ". Move it back to Draft to save it without these."));
    }
    v.setTitle(title);
    v.setSlug(slug);
    v.setContent(mapper.writeValueAsString(content));
    v.setFeatured(ViralContent.truthy(in.get("featured")));
    v.setSortOrder(in.get("sort_order") instanceof Number n ? n.intValue() : (v.getSortOrder() == null ? 0 : v.getSortOrder()));
    v.setUpdatedDate(now);
    repo.save(v);
    return ResponseEntity.ok(Map.of("challenge", view(v, true)));
  }

  private ResponseEntity<?> duplicate(String id, String me) throws Exception {
    ViralChallengeEntity src = repo.findById(id).orElse(null);
    if (src == null) return ResponseEntity.status(404).body(Map.of("error", "Challenge not found."));
    ViralChallengeEntity v = new ViralChallengeEntity();
    v.setId(newId());
    String base = src.getSlug() + "-copy";
    String slug = base;
    for (int i = 2; repo.findBySlug(slug).isPresent(); i++) slug = base + "-" + i;
    v.setSlug(slug);
    v.setTitle(ViralContent.text(src.getTitle() + " (copy)", 255));
    v.setStatus("draft");
    v.setContent(src.getContent());
    v.setFeatured(false);
    v.setSortOrder(src.getSortOrder() == null ? 0 : src.getSortOrder() + 1);
    v.setCreatedBy(me);
    v.setCreatedDate(Instant.now());
    v.setUpdatedDate(Instant.now());
    repo.save(v);
    return ResponseEntity.ok(Map.of("challenge", view(v, true)));
  }

  private ResponseEntity<?> setStatus(String id, String status) throws Exception {
    ViralChallengeEntity v = repo.findById(id).orElse(null);
    if (v == null) return ResponseEntity.status(404).body(Map.of("error", "Challenge not found."));
    if (!STATUSES.contains(status)) return ResponseEntity.badRequest().body(Map.of("error", "Unknown status."));
    if ("published".equals(status)) {
      List<String> missing = new ArrayList<>(ViralContent.missingForPublish(content(v)));
      if (str(v.getUpstreamChallengeId()).isEmpty()) missing.add("a linked challenge for entries and votes");
      if (!missing.isEmpty()) {
        return ResponseEntity.badRequest().body(Map.of("error", "Before publishing, add: " + String.join(", ", missing) + "."));
      }
    }
    v.setStatus(status);
    v.setUpdatedDate(Instant.now());
    repo.save(v);
    return ResponseEntity.ok(Map.of("challenge", view(v, true)));
  }

  private ResponseEntity<?> link(String id, String upstreamId) {
    ViralChallengeEntity v = repo.findById(id).orElse(null);
    if (v == null) return ResponseEntity.status(404).body(Map.of("error", "Challenge not found."));
    String up = ViralContent.text(upstreamId, 64);
    if (!up.isEmpty()) {
      Optional<ViralChallengeEntity> other = repo.findFirstByUpstreamChallengeId(up);
      if (other.isPresent() && !other.get().getId().equals(id)) {
        return ResponseEntity.status(409).body(Map.of("error", "That challenge is already linked to \"" + other.get().getTitle() + "\"."));
      }
    }
    v.setUpstreamChallengeId(up.isEmpty() ? null : up);
    v.setUpdatedDate(Instant.now());
    repo.save(v);
    return ResponseEntity.ok(Map.of("challenge", view(v, true)));
  }

  private Map<String, Object> content(ViralChallengeEntity v) {
    try {
      Map<?, ?> raw = mapper.readValue(v.getContent(), Map.class);
      return ViralContent.clean(raw);
    } catch (Exception e) {
      return ViralContent.clean(Map.of());
    }
  }

  /** Admins get everything; the public view leaves out the image prompts. */
  private Map<String, Object> view(ViralChallengeEntity v, boolean admin) {
    Map<String, Object> c = new LinkedHashMap<>(content(v));
    if (!admin) {
      c.remove("image_prompts");
      if (c.get("steps") instanceof List<?> steps) {
        List<Map<String, Object>> lean = new ArrayList<>();
        for (Object s : steps) {
          if (s instanceof Map<?, ?> m) {
            lean.add(Map.of("text", str(m.get("text")), "image_url", str(m.get("image_url"))));
          }
        }
        c.put("steps", lean);
      }
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", v.getId());
    out.put("slug", v.getSlug());
    out.put("title", v.getTitle());
    out.put("status", v.getStatus());
    out.put("upstream_challenge_id", str(v.getUpstreamChallengeId()));
    out.put("featured", Boolean.TRUE.equals(v.getFeatured()));
    out.put("sort_order", v.getSortOrder() == null ? 0 : v.getSortOrder());
    out.put("created_date", v.getCreatedDate() == null ? null : v.getCreatedDate().toString());
    out.put("updated_date", v.getUpdatedDate() == null ? null : v.getUpdatedDate().toString());
    out.put("content", c);
    if (admin) out.put("missing_for_publish", ViralContent.missingForPublish(c));
    return out;
  }

  static String slugify(String s) {
    String out = s.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
    if (out.length() > 100) out = out.substring(0, 100).replaceAll("-+$", "");
    return out.isEmpty() ? "challenge" : out;
  }

  private static String newId() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 24);
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
