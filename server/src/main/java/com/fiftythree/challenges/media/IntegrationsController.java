package com.fiftythree.challenges.media;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.llm.LlmClient;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.support.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * What Base44's "Core" integrations did, on this server (Phase 7):
 *
 * <pre>
 *   POST functions/integration/UploadFile     multipart "file"  → {file_url}
 *   POST functions/integration/InvokeLLM      {prompt, response_json_schema?} → the model's answer
 *   POST functions/integration/SendEmail      {to, subject, body}  admin only
 *   POST functions/integration/GenerateImage  not offered: 501 with a message
 * </pre>
 *
 * Served under the functions path, which reaches this application on the
 * main domain and every subdomain.
 */
@RestController
public class IntegrationsController {

  private static final Logger log = LoggerFactory.getLogger(IntegrationsController.class);

  private final MediaStorage storage;
  private final CallerResolver caller;
  private final ObjectMapper mapper;
  private LlmClient llm;
  private MailService mail;
  /** Uploads per address (signed in) or per network (guests). */
  private final RateLimiter uploads = new RateLimiter(60, Duration.ofHours(1));
  private final RateLimiter prompts = new RateLimiter(40, Duration.ofHours(1));

  public IntegrationsController(MediaStorage storage, CallerResolver caller, ObjectMapper mapper) {
    this.storage = storage;
    this.caller = caller;
    this.mapper = mapper;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setServices(LlmClient llm, MailService mail) {
    this.llm = llm;
    this.mail = mail;
  }

  @PostMapping(value = "/api/apps/{appId}/functions/integration/UploadFile", consumes = "multipart/form-data")
  public ResponseEntity<?> upload(@RequestParam("file") MultipartFile file,
      @RequestParam(value = "purpose", required = false) String purpose, HttpServletRequest request) {
    String who = caller.email(null);
    String key = who != null ? who : "ip:" + clientIp(request);
    if (!uploads.allow(key)) {
      return ResponseEntity.status(429).body(Map.of("error", "Too many uploads. Please wait a while and try again."));
    }
    if (file == null || file.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "No file was received."));
    }
    try {
      // A form's file waits until the form is submitted (MediaStorage.claim).
      String url = storage.store(file.getOriginalFilename(), file.getContentType(), file.getInputStream(),
          MediaStorage.Hold.forPurpose(purpose));
      return ResponseEntity.ok(Map.of("file_url", url));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    } catch (Exception e) {
      log.error("Upload failed", e);
      return ResponseEntity.status(500).body(Map.of("error", "The upload could not be saved. Please try again."));
    }
  }

  @PostMapping("/api/apps/{appId}/functions/integration/{name}")
  public ResponseEntity<?> call(@PathVariable("name") String name,
      @RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> b = body == null ? Map.of() : body;
    String who = caller.email(null);
    switch (name) {
      case "InvokeLLM": {
        if (who == null) return ResponseEntity.status(401).body(Map.of("error", "Please sign in."));
        if (!prompts.allow(who)) return ResponseEntity.status(429).body(Map.of("error", "Too many AI requests. Please wait a while."));
        if (llm == null || !llm.isConfigured()) {
          return ResponseEntity.status(503).body(Map.of("error", "AI suggestions are not set up on this site yet."));
        }
        String prompt = String.valueOf(b.getOrDefault("prompt", "")).trim();
        if (prompt.isEmpty() || prompt.length() > 30_000) {
          return ResponseEntity.badRequest().body(Map.of("error", "The request is empty or too long."));
        }
        JsonNode schema = b.get("response_json_schema") == null ? null : mapper.valueToTree(b.get("response_json_schema"));
        try {
          JsonNode out = llm.invoke(prompt, schema);
          // Base44 returned the parsed object for a schema, else the text.
          return ResponseEntity.ok(schema == null && out.isTextual() ? out.asText() : out);
        } catch (LlmClient.LlmUnavailableException e) {
          return ResponseEntity.status(503).body(Map.of("error", e.getMessage()));
        }
      }
      case "SendEmail": {
        if (!caller.isAdmin(null)) return ResponseEntity.status(403).body(Map.of("error", "Admins only."));
        String to = String.valueOf(b.getOrDefault("to", "")).trim();
        String subject = String.valueOf(b.getOrDefault("subject", "")).trim();
        String html = String.valueOf(b.getOrDefault("body", ""));
        if (!to.contains("@") || subject.isEmpty()) {
          return ResponseEntity.badRequest().body(Map.of("error", "A recipient and a subject are required."));
        }
        if (mail == null || !mail.isConfigured()) {
          return ResponseEntity.status(503).body(Map.of("error", "Outbound mail is not configured."));
        }
        String text = html.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]+>", "").trim();
        boolean sent = mail.sendRich(to, subject, text, html);
        log.info("Admin {} sent an email to {}: {}", who, to, sent ? "ok" : "failed");
        return sent ? ResponseEntity.ok(Map.of("success", true))
            : ResponseEntity.status(502).body(Map.of("error", "The email could not be sent."));
      }
      case "GenerateImage":
        return ResponseEntity.status(501).body(Map.of("error",
            "AI image generation is not available. Use the prompt in your image tool and upload the result."));
      default:
        return ResponseEntity.status(404).body(Map.of("error", "Unknown integration"));
    }
  }

  private static String clientIp(HttpServletRequest r) {
    String f = r.getHeader("X-Forwarded-For");
    return f != null && !f.isBlank() ? f.split(",")[0].trim() : r.getRemoteAddr();
  }
}
