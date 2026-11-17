package com.fiftythree.challenges.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Checks credentials issued by the Base44 platform for this app.
 *
 * <p>"Create account" still uses the platform's own register and verify-otp
 * endpoints, which hand back a platform access token. Nothing in this app can
 * read that token any more: the entity API (including {@code User/me}) is
 * answered here now, not by Base44. So the account was created and verified,
 * and the person still landed signed out.
 *
 * <p>This asks the platform who a token belongs to — the platform is the only
 * party that can verify its own token — so the caller can be given this app's
 * own session in exchange, exactly as a Google sign-in is.
 *
 * <p>The app id is fixed by configuration, never taken from the request. A
 * token from some other Base44 app identifies an account in that app, which
 * proves nothing about who the person is here.
 */
@Component
public class PlatformAuthClient {

  private static final Logger log = LoggerFactory.getLogger(PlatformAuthClient.class);

  /** The app this deployment serves, when BASE44_APP_ID is not set. */
  static final String DEFAULT_APP_ID = "6a683318ec3c2cc96e77b420";

  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final ObjectMapper mapper = new ObjectMapper();
  private final String base;

  public PlatformAuthClient(
      @Value("${app.base44.app-id:}") String appId,
      @Value("${app.base44.fallback-url:https://base44.app}") String platformUrl) {
    String id = appId == null || appId.isBlank() ? DEFAULT_APP_ID : appId.trim();
    String url = platformUrl == null || platformUrl.isBlank() ? "https://base44.app" : platformUrl.trim();
    this.base = url.replaceAll("/+$", "") + "/api/apps/" + id;
  }

  /** The account a platform access token belongs to, or null when it is not valid. */
  public UpstreamAuthClient.AuthenticatedUser userForToken(String accessToken) {
    if (accessToken == null || accessToken.isBlank()) {
      return null;
    }
    try {
      HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/entities/User/me"))
          .timeout(Duration.ofSeconds(20))
          .header("Authorization", "Bearer " + accessToken.trim())
          .GET()
          .build();
      HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() / 100 != 2) {
        return null;
      }
      return toUser(mapper.readTree(response.body()));
    } catch (Exception e) {
      log.warn("Base44 platform token check failed: {}", e.toString());
      return null;
    }
  }

  /**
   * Signs in with an email and password held by the platform — the accounts
   * "Create account" makes. Null when the platform refuses them.
   */
  public UpstreamAuthClient.AuthenticatedUser login(String email, String password) {
    if (email == null || email.isBlank() || password == null || password.isEmpty()) {
      return null;
    }
    try {
      String body = mapper.writeValueAsString(Map.of("email", email, "password", password));
      HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/auth/login"))
          .timeout(Duration.ofSeconds(20))
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(body))
          .build();
      HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() / 100 != 2) {
        return null;
      }
      String token = mapper.readTree(response.body()).path("access_token").asText("");
      // The login reply carries a user too, but the token is checked the same
      // way as any other rather than trusting a second shape of response.
      return token.isEmpty() ? null : userForToken(token);
    } catch (Exception e) {
      log.warn("Base44 platform login failed: {}", e.toString());
      return null;
    }
  }

  static UpstreamAuthClient.AuthenticatedUser toUser(JsonNode user) {
    String email = user.path("email").asText("").toLowerCase().trim();
    if (email.isEmpty()) {
      return null;
    }
    // An account whose address was never confirmed proves nothing about who
    // holds it. The platform only issues a token after verify-otp or a login it
    // accepts, so this is a second check, applied whenever the field is there.
    if (user.has("is_verified") && !user.path("is_verified").asBoolean(true)) {
      return null;
    }
    String name = user.path("full_name").asText("");
    if (name.isBlank()) {
      name = email.substring(0, email.indexOf('@'));
    }
    return new UpstreamAuthClient.AuthenticatedUser(email, name, user.path("id").asText(""));
  }
}
