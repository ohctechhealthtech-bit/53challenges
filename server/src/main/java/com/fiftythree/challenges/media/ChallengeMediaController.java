package com.fiftythree.challenges.media;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.security.CallerResolver;
import java.time.Instant;
import java.util.ArrayList;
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
 * Page media and play steps for a challenge.
 *
 * <pre>
 *   get  {challenge_id}          -> {media}   anyone (empty object when none)
 *   save {challenge_id, media}   -> {media}   admin
 * </pre>
 *
 * Only known fields are kept, images and videos must be https links, and
 * text is length-capped. Nothing stored here is ever executed.
 */
@RestController
public class ChallengeMediaController {

  private static final Logger log = LoggerFactory.getLogger(ChallengeMediaController.class);
  static final List<String> URL_FIELDS = List.of(
      "hero_image", "card_image", "mobile_image", "poster", "demo_video", "promo_video", "captions", "prize_image");

  private final ChallengeMediaRepository repo;
  private final CallerResolver caller;
  private final ObjectMapper mapper;

  public ChallengeMediaController(ChallengeMediaRepository repo, CallerResolver caller, ObjectMapper mapper) {
    this.repo = repo;
    this.caller = caller;
    this.mapper = mapper;
  }

  @PostMapping("/api/apps/{appId}/functions/challengeMedia")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> req = body == null ? Map.of() : body;
    String id = text(req.get("challenge_id"), 64);
    if (id.isEmpty() || !id.matches("[A-Za-z0-9_-]+")) {
      return ResponseEntity.badRequest().body(Map.of("error", "challenge_id required"));
    }
    try {
      switch (text(req.get("action"), 20)) {
        case "get": {
          Map<String, Object> media = repo.findById(id).map(this::read).orElse(Map.of());
          return ResponseEntity.ok(Map.of("media", media));
        }
        case "save": {
          String token = text(req.get("session_token"), 4000);
          if (!caller.isAdmin(token)) {
            return ResponseEntity.status(403).body(Map.of("error", "Admin access required"));
          }
          Map<String, Object> clean = clean(req.get("media") instanceof Map<?, ?> m ? m : Map.of());
          ChallengeMediaEntity e = repo.findById(id).orElseGet(ChallengeMediaEntity::new);
          e.setChallengeId(id);
          e.setContent(mapper.writeValueAsString(clean));
          e.setUpdatedBy(caller.email(token));
          e.setUpdatedDate(Instant.now());
          repo.save(e);
          return ResponseEntity.ok(Map.of("media", clean));
        }
        default:
          return ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      }
    } catch (Exception e) {
      log.error("challengeMedia failed for {}", id, e);
      return ResponseEntity.status(500).body(Map.of("error", "Something went wrong. Please try again."));
    }
  }

  private Map<String, Object> read(ChallengeMediaEntity e) {
    try {
      return clean(mapper.readValue(e.getContent(), Map.class));
    } catch (Exception ex) {
      return Map.of();
    }
  }

  /** Any input -> the fixed media shape. */
  static Map<String, Object> clean(Map<?, ?> in) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (String f : URL_FIELDS) out.put(f, url(in.get(f)));
    out.put("image_alt", text(in.get("image_alt"), 300));
    out.put("prize_note", text(in.get("prize_note"), 300));
    out.put("eligibility", text(in.get("eligibility"), 200));
    out.put("duration", text(in.get("duration"), 80));
    List<Map<String, String>> gallery = new ArrayList<>();
    if (in.get("gallery") instanceof List<?> list) {
      for (Object o : list) {
        if (gallery.size() >= 12 || !(o instanceof Map<?, ?> g)) continue;
        String u = url(g.get("url"));
        if (u.isEmpty()) continue;
        gallery.add(Map.of("url", u, "alt", text(g.get("alt"), 200)));
      }
    }
    out.put("gallery", gallery);
    List<Map<String, String>> steps = new ArrayList<>();
    if (in.get("steps") instanceof List<?> list) {
      for (Object o : list) {
        if (steps.size() >= 5 || !(o instanceof Map<?, ?> s)) continue;
        String t = text(s.get("text"), 240);
        if (t.isEmpty()) continue;
        Map<String, String> step = new LinkedHashMap<>();
        step.put("title", text(s.get("title"), 60));
        step.put("text", t);
        step.put("image_url", url(s.get("image_url")));
        steps.add(step);
      }
    }
    out.put("steps", steps);
    return out;
  }

  static String text(Object v, int max) {
    if (v == null) return "";
    String s = String.valueOf(v).replace("\u0000", "").trim();
    return s.length() > max ? s.substring(0, max) : s;
  }

  static String url(Object v) {
    String s = text(v, 1000);
    return s.matches("(?i)https://[^\\s\"'<>]+") ? s : "";
  }
}
