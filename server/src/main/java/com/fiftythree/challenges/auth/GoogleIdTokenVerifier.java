package com.fiftythree.challenges.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Checks a "Sign in with Google" ID token.
 *
 * <p>Google's tokeninfo endpoint validates the signature and decodes the
 * token; this then requires that it was issued by Google, for THIS site's
 * client ID (a token minted for another app is refused), is not expired, and
 * carries a verified email address. Disabled (always refuses) until
 * GOOGLE_CLIENT_ID is set.
 */
@Component
public class GoogleIdTokenVerifier {

  private static final Logger log = LoggerFactory.getLogger(GoogleIdTokenVerifier.class);
  static final Set<String> ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");

  public record GoogleUser(String email, String name, String subject) {}

  private final String clientId;
  private final Clock clock;
  private final ObjectMapper mapper;
  private final Function<String, JsonNode> tokeninfo;

  @Autowired
  public GoogleIdTokenVerifier(@Value("${google.client-id:}") String clientId, ObjectMapper mapper) {
    this(clientId, Clock.systemUTC(), mapper, null);
  }

  GoogleIdTokenVerifier(String clientId, Clock clock, ObjectMapper mapper, Function<String, JsonNode> tokeninfo) {
    this.clientId = clientId == null ? "" : clientId.trim();
    this.clock = clock;
    this.mapper = mapper;
    this.tokeninfo = tokeninfo != null ? tokeninfo : this::fetch;
  }

  public boolean enabled() {
    return !clientId.isEmpty();
  }

  /** The public client ID the browser needs for the button ("" when disabled). */
  public String clientId() {
    return clientId;
  }

  public Optional<GoogleUser> verify(String idToken) {
    if (!enabled() || idToken == null || idToken.isBlank() || idToken.length() > 4096) {
      return Optional.empty();
    }
    JsonNode c = tokeninfo.apply(idToken.trim());
    if (c == null || c.isMissingNode() || c.has("error") || c.has("error_description")) {
      return Optional.empty();
    }
    if (!clientId.equals(c.path("aud").asText(""))) {
      log.warn("Google token refused: issued for another client");
      return Optional.empty();
    }
    if (!ISSUERS.contains(c.path("iss").asText(""))) {
      return Optional.empty();
    }
    long exp = c.path("exp").asLong(0);
    if (exp <= clock.instant().getEpochSecond()) {
      return Optional.empty();
    }
    String verified = c.path("email_verified").asText("");
    String email = c.path("email").asText("").trim().toLowerCase();
    if (!"true".equalsIgnoreCase(verified) || email.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new GoogleUser(email, c.path("name").asText(""), c.path("sub").asText("")));
  }

  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();

  private JsonNode fetch(String idToken) {
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(
              "https://oauth2.googleapis.com/tokeninfo?id_token=" + URLEncoder.encode(idToken, StandardCharsets.UTF_8)))
          .timeout(Duration.ofSeconds(10)).GET().build();
      HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() != 200) return null;
      return mapper.readTree(res.body());
    } catch (Exception e) {
      log.warn("Google tokeninfo failed: {}", e.toString());
      return null;
    }
  }
}
