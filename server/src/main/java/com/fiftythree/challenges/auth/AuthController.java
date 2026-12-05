package com.fiftythree.challenges.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fiftythree.challenges.llm.LlmClient;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.support.RateLimiter;
import java.time.Duration;
import com.fiftythree.challenges.payments.StripeClient;
import com.fiftythree.challenges.security.JwtService;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.Valid;
import java.sql.Connection;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AuthController {

  private static final Logger log = LoggerFactory.getLogger(AuthController.class);

  private final LocalAccountService accounts;
  private final JwtService jwt;
  private final DataSource dataSource;
  private final String buildStamp;
  private final StripeClient stripe;
  private final MailService mail;
  private final LlmClient llm;

  public AuthController(
      LocalAccountService accounts,
      JwtService jwt,
      DataSource dataSource,
      ObjectProvider<BuildProperties> build,
      StripeClient stripe,
      MailService mail,
      LlmClient llm) {
    this.stripe = stripe;
    this.mail = mail;
    this.llm = llm;
    this.accounts = accounts;
    this.jwt = jwt;
    this.dataSource = dataSource;
    // Absent when the app runs from an IDE rather than a packaged jar, which
    // is fine: the stamp exists to identify a deployed artefact.
    BuildProperties properties = build.getIfAvailable();
    this.buildStamp = properties == null || properties.getTime() == null
        ? "dev"
        : DateTimeFormatter.ISO_INSTANT.format(properties.getTime());
  }

  /**
   * Health probe — process up AND database reachable.
   *
   * <p>The database check is not decoration. This endpoint originally reported
   * {@code ok} without touching the datasource, and {@code /api/auth/me}
   * returns a role that falls back to "user" when the lookup throws. Between
   * them, both endpoints answered 200 for hours while the JDBC URL was
   * malformed and no query had ever succeeded. A health check that cannot fail
   * is not a health check.
   *
   * <p>Returns 503 when the database is unreachable, so the failure is visible
   * to a probe rather than only in the logs.
   */
  @GetMapping("/health")
  public ResponseEntity<Map<String, Object>> health() {
    try (Connection connection = dataSource.getConnection()) {
      if (connection.isValid(2)) {
        return ResponseEntity.ok(status("ok", "ok"));
      }
      return ResponseEntity.status(503).body(status("degraded", "invalid connection"));
    } catch (Exception e) {
      // Exception, not SQLException: a pool that cannot hand out a connection
      // throws unchecked types too, and one escaping here produces an empty
      // response — the least useful possible answer from a health check.
      //
      // The message goes to the log, not the response. This endpoint needs no
      // session, and a driver message is happy to name the host, the database
      // and the user it failed to authenticate as. The caller only needs to
      // know the answer is no; whoever is on the machine can read why.
      log.error("Health check could not reach the database", e);
      return ResponseEntity.status(503).body(status("degraded", "database unavailable"));
    }
  }

  /**
   * The health payload, including which build is answering.
   *
   * <p>The build stamp is here because working out which jar is live has
   * repeatedly meant sshing in to check a file size. A deploy that silently
   * did not take looks exactly like one that did, and the difference only
   * shows up later as a feature that is missing for no reason.
   */
  private Map<String, Object> status(String status, String database) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("status", status);
    out.put("database", database);
    out.put("build", buildStamp);
    // Which optional integrations have credentials, as booleans only. Whether
    // a key is present is operational information worth being able to check
    // from outside; the key itself never appears here, and neither does any
    // hint of its value.
    Map<String, Boolean> integrations = new LinkedHashMap<>();
    integrations.put("stripe", stripe.isConfigured());
    integrations.put("mail", mail.isConfigured());
    integrations.put("llm", llm.isConfigured());
    out.put("integrations", integrations);
    return out;
  }

  /**
   * Sign-in attempts per address.
   *
   * <p>There was no limit at all, which makes this the cheapest place to try
   * a list of leaked passwords. Counting by address rather than by IP is the
   * trade that matters here: an attacker spreads across addresses easily and
   * across accounts less so, and it means one noisy network cannot lock out
   * everyone behind it.
   *
   * <p>Ten in fifteen minutes is far above real use — a person who has
   * forgotten their password tries three or four times — and far below the
   * rate any guessing attack needs.
   */
  private final RateLimiter loginAttempts = new RateLimiter(10, Duration.ofMinutes(15));

  @PostMapping("/auth/login")
  public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
    String email = request.email().toLowerCase().trim();
    if (!loginAttempts.allow(email)) {
      return ResponseEntity.status(429).body(Map.of(
          "error", "Too many sign-in attempts. Please wait a few minutes and try again."));
    }

    com.fiftythree.challenges.auth.AuthenticatedUser user;
    try {
      user = accounts.login(email, request.password()).orElse(null);
    } catch (LocalAccountService.LoginBusyException busy) {
      // A burst of sign-ins: say so, rather than "wrong password".
      return ResponseEntity.status(503).header("Retry-After", "5").body(Map.of(
          "error", "Sign-in is busy right now. Please try again in a few seconds."));
    }
    if (user == null) {
      // One message for both "no such account" and "wrong password", so the
      // endpoint cannot be used to enumerate registered addresses.
      return ResponseEntity.status(401).body(Map.of("error", "Invalid email or password."));
    }
    // A successful sign-in clears the count, so someone who mistyped twice and
    // then got it right is not left part-way to locked out.
    loginAttempts.clear(email);

    if (callerResolver != null && callerResolver.isSuspended(user.email())) {
      return ResponseEntity.status(403).body(Map.of("error", "This account is suspended."));
    }
    // The session goes in the HttpOnly cookie only.
    sessionCookies.issue(user.email(), user.name(), user.uid());
    return ResponseEntity.ok(Map.of(
        "success", true,
        "user", Map.of("email", user.email(), "full_name", user.name(), "id", user.uid())));
  }

  /** The signed-in caller, for the client to confirm a token is still good. */
  @GetMapping("/auth/me")
  public ResponseEntity<?> me(Authentication authentication) {
    // Through CallerResolver, so a logged-out, revoked or suspended session
    // gets no answer either.
    String email = callerResolver == null ? null : callerResolver.email(null);
    if (email == null) {
      return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
    }
    return ResponseEntity.ok(Map.of(
        "email", email,
        "authorities", authentication.getAuthorities()));
  }

  private com.fiftythree.challenges.security.SessionCookies sessionCookies;
  private com.fiftythree.challenges.security.CallerResolver callerResolver;

  @org.springframework.beans.factory.annotation.Autowired
  public void setSessionCookies(com.fiftythree.challenges.security.SessionCookies c,
      com.fiftythree.challenges.security.CallerResolver r) {
    this.sessionCookies = c;
    this.callerResolver = r;
  }

  public record LoginRequest(
      @NotBlank @Email String email,
      @NotBlank String password) {}
}
