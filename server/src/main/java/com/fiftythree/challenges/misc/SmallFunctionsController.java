package com.fiftythree.challenges.misc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.security.CustomSessionVerifier;
import com.fiftythree.challenges.user.UserRepository;
import com.fiftythree.challenges.support.ApiErrors;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Four small Base44 functions that share no state and warrant no class each:
 * {@code sessionRole}, {@code exclusionGuard}, {@code whatsMyIp},
 * {@code hostServices} and {@code hostPackages}.
 *
 * <p>Each keeps its own URL so nginx can cut them over one at a time, exactly
 * as with the larger ones.
 */
@RestController
public class SmallFunctionsController {

  private static final Logger log = LoggerFactory.getLogger(SmallFunctionsController.class);

  private static final Set<String> HOST_SERVICE_ACTIONS = Set.of("list", "get");

  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

  private final CustomSessionVerifier customSession;
  private final UserRepository users;
  private final ObjectMapper mapper;
  private final HostPackagesService hostPackagesService;
  private final com.fiftythree.challenges.host.MastersService masters;
  private final CallerResolver caller;

  public SmallFunctionsController(
      CustomSessionVerifier customSession,
      UserRepository users,
      ObjectMapper mapper,
      HostPackagesService hostPackagesService,
      com.fiftythree.challenges.host.MastersService masters,
      CallerResolver caller) {
    this.customSession = customSession;
    this.users = users;
    this.mapper = mapper;
    this.masters = masters;
    this.hostPackagesService = hostPackagesService;
    this.caller = caller;
  }

  // ---------------------------------------------------------------- sessionRole

  /**
   * The app's own role for a Challenge-API login.
   *
   * <p>Custom logins carry whatever the upstream API returns, which knows
   * nothing of this app's admin role — so admin screens used to lock out people
   * who are admins here. The token is verified server-side and the role read
   * from the local User record.
   */
  private com.fiftythree.challenges.security.CallerResolver sessionCaller;

  @org.springframework.beans.factory.annotation.Autowired
  public void setSessionCaller(com.fiftythree.challenges.security.CallerResolver c) {
    this.sessionCaller = c;
  }

  @PostMapping("/api/apps/{appId}/functions/sessionRole")
  public ResponseEntity<?> sessionRole(@RequestBody(required = false) Map<String, Object> body) {
    try {
      Map<String, Object> request = body == null ? Map.of() : body;
      // Through CallerResolver: a logged-out, revoked or suspended session
      // is refused like any other.
      String email = sessionCaller == null ? null : sessionCaller.email(str(request.get("session_token")));
      if (email == null) {
        return ResponseEntity.status(401).body(Map.of("error", "Invalid session"));
      }
      String role = users.findRoleByEmail(email).orElse("user");
      return ResponseEntity.ok(Map.of("email", email, "role", role));
    } catch (Exception e) {
      log.error("sessionRole failed", e);
      return ApiErrors.internal(e);
    }
  }

  // ------------------------------------------------------------- exclusionGuard

  /**
   * Whether an email is barred from entering this season.
   *
   * <p>From the exclusion list (Admin > Exclusions). Entry submission, paid
   * entries and voting check the same list on the server.
   */
  private com.fiftythree.challenges.operations.ExclusionService exclusionService;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setExclusionService(com.fiftythree.challenges.operations.ExclusionService s) {
    this.exclusionService = s;
  }

  @PostMapping("/api/apps/{appId}/functions/exclusionGuard")
  public ResponseEntity<?> exclusionGuard(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String email = str(request.get("email")).toLowerCase().trim();

    Map<String, Object> out = new LinkedHashMap<>();
    // Admin > Exclusions (Phase 5): organisers, judges, staff and family.
    boolean blocked = exclusionService != null && !email.isEmpty() && exclusionService.isExcluded(email);
    out.put("blocked", blocked);
    out.put("reason", blocked ? exclusionService.reasonFor(email) : null);
    if (!email.isEmpty()) {
      out.put("email", email);
    }
    return ResponseEntity.ok(out);
  }

  // ------------------------------------------------------------------ whatsMyIp

  /** The server's outbound IP, for whitelisting it with third parties. */
  @PostMapping("/api/apps/{appId}/functions/whatsMyIp")
  public ResponseEntity<?> whatsMyIp(@RequestBody(required = false) Map<String, Object> body) {
    // Admin-only. This is the diagnostic for finding the address to allow on a
    // Plesk API key, and it was reachable by anyone: it reports the server's
    // outbound address along with whatever ipinfo.io adds about the host, and
    // it spends an outbound request per call on a caller's say-so.
    String sessionToken = str((body == null ? Map.of() : body).get("session_token"));
    if (caller.email(sessionToken) == null) {
      return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
    }
    if (!caller.isAdmin(sessionToken)) {
      return ResponseEntity.status(403).body(Map.of("error", "Admin only"));
    }

    // Both are asked at once and neither is allowed to fail the response: this
    // is a diagnostic, and one provider being down should still leave the other
    // answer visible.
    CompletableFuture<String> icanhazip = getText("https://icanhazip.com/");
    CompletableFuture<String> ipinfo = getText("https://ipinfo.io/json");

    Map<String, Object> out = new LinkedHashMap<>();
    String plain = icanhazip.join();
    out.put("icanhazip", plain == null ? null : plain.trim());

    String info = ipinfo.join();
    JsonNode parsed = null;
    if (info != null) {
      try {
        parsed = mapper.readTree(info);
      } catch (Exception e) {
        log.warn("ipinfo returned non-JSON: {}", e.toString());
      }
    }
    out.put("ipinfo", parsed);
    return ResponseEntity.ok(out);
  }

  private CompletableFuture<String> getText(String url) {
    HttpRequest request = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(8))
        .GET()
        .build();
    return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
        .thenApply(HttpResponse::body)
        .exceptionally(e -> null);
  }

  // --------------------------------------------------------------- hostServices

  /**
   * The add-on services (Admin > Masters & packages), read-only: list and get.
   */
  @PostMapping("/api/apps/{appId}/functions/hostServices")
  public ResponseEntity<?> hostServices(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String action = str(request.get("action"));
    if (action.isEmpty()) {
      action = "list";
    }
    if (!HOST_SERVICE_ACTIONS.contains(action)) {
      return ResponseEntity.badRequest().body(Map.of("error", "Unsupported action: " + action));
    }

    if ("get".equals(action)) {
      String key = str(request.get("key")).isEmpty() ? str(request.get("id")) : str(request.get("key"));
      return masters.service(key)
          .<ResponseEntity<?>>map(svc -> ResponseEntity.ok(Map.of("service", svc)))
          .orElseGet(() -> ResponseEntity.status(404).body(Map.of("error", "Service not found")));
    }
    var list = masters.services(Boolean.TRUE.equals(request.get("include_inactive")));
    return ResponseEntity.ok(Map.of("services", list, "count", list.size()));
  }

  // --------------------------------------------------------------- hostPackages

  /** Hosting packages, normalised for the pricing page. */
  @PostMapping("/api/apps/{appId}/functions/hostPackages")
  public ResponseEntity<?> hostPackages() {
    try {
      List<Map<String, Object>> packages = hostPackagesService.activePackages();
      return ResponseEntity.ok(Map.of("count", packages.size(), "packages", packages));
    } catch (HostPackagesService.PackagesUnavailableException e) {
      return ResponseEntity.status(502).body(Map.of("error", e.getMessage()));
    }
  }

  // ----------------------------------------------------------------- plumbing

  private static void putIfPresent(Map<String, Object> map, String key, String value) {
    if (value != null && !value.isEmpty()) {
      map.put(key, value);
    }
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
