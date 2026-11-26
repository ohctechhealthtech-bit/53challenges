package com.fiftythree.challenges.upstream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.auth.LocalAccountService;
import com.fiftythree.challenges.auth.PlatformAuthClient;
import com.fiftythree.challenges.auth.UpstreamAuthClient;
import com.fiftythree.challenges.compliance.ComplianceAuditService;
import com.fiftythree.challenges.lifecycle.LifecycleGateService;
import com.fiftythree.challenges.security.CustomSessionVerifier;
import com.fiftythree.challenges.security.JwtService;
import com.fiftythree.challenges.support.RateLimiter;
import com.fiftythree.challenges.upstream.ChallengeApiClient.UpstreamResponse;
import com.fiftythree.challenges.support.ApiErrors;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Java replacement for {@code challengeApi}: the public proxy to the
 * upstream Challenge API.
 *
 * <p>This is the busiest function in the app and it carries the login path, so
 * three things are done here rather than trusted to the caller:
 *
 * <ul>
 *   <li><b>Draft, archived and deleted challenges are filtered out.</b> The
 *       upstream keyed endpoint returns them; anonymous visitors must not see
 *       them. Filtered twice — before the call by forcing status, and after it
 *       on the response.
 *   <li><b>Gated writes are refused before being forwarded.</b> Even a caller
 *       bypassing the UI cannot push an entry or vote into a challenge that is
 *       blocked pending legal review.
 *   <li><b>A successful login is given a server-signed session token</b>, so
 *       backend functions derive identity from a signature rather than from
 *       whatever the client claims.
 * </ul>
 */
@RestController
public class ChallengeApiController {

  private static final Logger log = LoggerFactory.getLogger(ChallengeApiController.class);

  private static final Set<String> GET_ACTIONS =
      Set.of("challenges", "entries", "votes", "classes");

  private static final List<String> GET_PARAMS = List.of(
      "id", "challenge_id", "status", "limit", "category", "division", "state",
      "phase", "sort", "page", "offset", "include_inactive", "user_email",
      "featured", "stage", "season");

  /**
   * Writes that must pass the compliance gate first.
   *
   * <p>publish_challenge and update_challenge are listed defensively — the
   * frontend does not use them today, but if they ever appear they are gated
   * rather than newly unguarded.
   */
  private static final Set<String> GATED_WRITE_ACTIONS =
      Set.of("submit_entry", "cast_vote", "publish_challenge", "update_challenge");

  /**
   * The only writes forwarded to the parent API (which receives our API key
   * with them). Anything else used to be passed straight through, anonymously
   * - including cast_vote and submit_entry, which must go through castVote and
   * submitChallengeEntry so the voter / entrant comes from the session.
   */
  static final Set<String> PROXY_WRITES = Set.of(
      "login", "forgot_password", "reset_password", "verify_reset",
      "submit_judge_application", "submit_sponsor_application", "categories",
      "check_email", "my_classes");

  /** Proxied actions about a person: signed-in only, and always about themselves. */
  static final Set<String> SELF_ONLY = Set.of("check_email", "my_classes");

  /** Never visible to an anonymous caller. */
  private static final Set<String> BLOCKED_STATUSES = Set.of("draft", "archived", "deleted");

  /** "Create account", handled here: codes go out through our own mail server. */
  private static final Set<String> SIGNUP_ACTIONS =
      Set.of("register", "verify_registration", "resend_registration");

  /** Google sign-in was removed; these must not fall through to the upstream. */
  /**
   * Google sign-in is answered here, never forwarded upstream (where the
   * parent's own Google sign-in would otherwise accept them).
   */
  private static final Set<String> GOOGLE_ACTIONS = Set.of("google_login", "google_config");

  /** Our action names mapped onto the parent's forgotPassword contract. */
  private static final Map<String, String> RESET_ACTIONS = Map.of(
      "forgot_password", "request",
      "verify_reset", "verify",
      "reset_password", "reset");

  /** How many upstream entry counts to fetch at once for the totals view. */
  private static final int TOTALS_BATCH = 6;


  private final ChallengeApiClient upstream;
  private final LifecycleGateService gates;
  private final ComplianceAuditService audit;
  private final CustomSessionVerifier sessions;
  private final JwtService jwt;
  private final PlatformAuthClient platform;
  private final LocalAccountService localAccounts;
  private final com.fiftythree.challenges.security.CallerResolver caller;

  /** Sign-in attempts per address. See AuthController for the reasoning. */
  private final RateLimiter loginAttempts =
      new RateLimiter(10, java.time.Duration.ofMinutes(15));
  private final ObjectMapper mapper;

  public ChallengeApiController(
      ChallengeApiClient upstream,
      LifecycleGateService gates,
      ComplianceAuditService audit,
      CustomSessionVerifier sessions,
      JwtService jwt,
      ObjectMapper mapper,
      PlatformAuthClient platform,
      LocalAccountService localAccounts,
      com.fiftythree.challenges.security.CallerResolver caller) {
    this.caller = caller;
    this.platform = platform;
    this.localAccounts = localAccounts;
    this.upstream = upstream;
    this.gates = gates;
    this.audit = audit;
    this.sessions = sessions;
    this.jwt = jwt;
    this.mapper = mapper;
  }


  /** Challenges hidden on this site (optional, so tests can build without it). */
  private com.fiftythree.challenges.hidden.HiddenChallenges hidden;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setHiddenChallenges(com.fiftythree.challenges.hidden.HiddenChallenges hidden) {
    this.hidden = hidden;
  }

  private boolean hidden(String challengeId) {
    return hidden != null && hidden.isHidden(challengeId);
  }

  @PostMapping("/api/apps/{appId}/functions/challengeApi")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String action = str(request.get("action"));
    if (action.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "Missing action"));
    }

    try {
      if ("categories".equals(action)) {
        return categories(request);
      }
      if ("entry_totals".equals(action)) {
        return entryTotals();
      }
      if ("exchange_token".equals(action)) {
        return exchangeToken(request);
      }
      if (SIGNUP_ACTIONS.contains(action)) {
        return signup(action, request);
      }
      if ("sign_out_everywhere".equals(action)) {
        return signOutEverywhere(request);
      }
      if (GOOGLE_ACTIONS.contains(action)) {
        return google(action, request);
      }
      if (RESET_ACTIONS.containsKey(action)) {
        return passwordReset(action, request);
      }
      if (GET_ACTIONS.contains(action)) {
        return read(action, request);
      }
      return write(action, request);
    } catch (Exception e) {
      log.error("challengeApi action '{}' failed", action, e);
      return ApiErrors.internal(e);
    }
  }

  // ───────────────────────────────── reads ─────────────────────────────────

  private ResponseEntity<?> read(String action, Map<String, Object> request) {
    Map<String, String> params = new LinkedHashMap<>();
    for (String key : GET_PARAMS) {
      String value = str(request.get(key));
      if (!value.isEmpty()) {
        params.put(key, value);
      }
    }

    if ("challenges".equals(action)) {
      // Forced before the call: the upstream then filters, which protects even
      // if the response-side filter below ever fails to run. A caller cannot
      // ask for drafts by passing status=draft, and include_inactive is
      // stripped so inactive challenges never leak through the public proxy —
      // admins use challengeEngine for that.
      String status = params.getOrDefault("status", "").toLowerCase().trim();
      if (status.isEmpty() || BLOCKED_STATUSES.contains(status)) {
        params.put("status", "active");
      }
      params.remove("include_inactive");
    }

    if ("entries".equals(action)) {
      // A draft challenge's entries must not be exposed either, so the parent
      // challenge's own status is checked first.
      String cid = firstNonBlank(str(request.get("challenge_id")), str(request.get("id")));
      if (!cid.isEmpty() && (hidden(cid) || !isPubliclyVisible(cid))) {
        return ResponseEntity.ok(Map.of("entries", List.of(), "count", 0));
      }
    }

    UpstreamResponse res =
        upstream.getFrom(upstream.sibling("publicChallengeApi"), action, params);

    if ("challenges".equals(action) && res.status() / 100 == 2) {
      return ResponseEntity.ok(filterChallenges(res.body()));
    }
    if ("entries".equals(action) && res.status() / 100 == 2) {
      return ResponseEntity.ok(dropHiddenEntries(res.body()));
    }
    return ResponseEntity.status(res.status()).body(res.body());
  }

  /** Whether a challenge may be shown to an anonymous caller. */
  private boolean isPubliclyVisible(String challengeId) {
    UpstreamResponse res = upstream.getFrom(upstream.sibling("publicChallengeApi"),
        "challenges", Map.of("id", challengeId));
    JsonNode challenge = res.body().path("challenges").isArray()
        && res.body().path("challenges").size() > 0
        ? res.body().path("challenges").get(0)
        : res.body().path("challenge");
    if (challenge.isMissingNode() || challenge.isNull()) {
      // Unknown upstream: let the entries call answer for itself rather than
      // hiding a challenge this proxy simply could not look up.
      return true;
    }
    return isPublicStatus(challenge);
  }

  /** Removes non-public challenges from a response and corrects the count. */
  private JsonNode filterChallenges(JsonNode body) {
    if (!(body instanceof ObjectNode parsed)) {
      return body;
    }
    if (parsed.path("challenges").isArray()) {
      var kept = mapper.createArrayNode();
      for (JsonNode c : parsed.path("challenges")) {
        if (isPublicStatus(c)) {
          kept.add(c);
        }
      }
      parsed.set("challenges", kept);
      if (parsed.has("count")) {
        parsed.put("count", kept.size());
      }
      return parsed;
    }
    if (parsed.path("challenge").isObject() && !isPublicStatus(parsed.path("challenge"))) {
      ObjectNode empty = mapper.createObjectNode();
      empty.set("challenges", mapper.createArrayNode());
      empty.put("count", 0);
      return empty;
    }
    return parsed;
  }

  private boolean isPublicStatus(JsonNode challenge) {
    return !BLOCKED_STATUSES.contains(
        challenge.path("status").asText("").toLowerCase().trim())
        && !hidden(challenge.path("id").asText(""));
  }

  /**
   * Public entry lists: drops entries of hidden challenges and children's
   * entries without guardian approval, and strips private fields (contact,
   * guardian, date of birth, NDIS ...) — this list is open to anyone, and the
   * browser was the only thing filtering children out.
   */
  private JsonNode dropHiddenEntries(JsonNode body) {
    if (!(body instanceof ObjectNode parsed)) {
      return body;
    }
    if (parsed.path("entry").isObject()) {
      ObjectNode one = (ObjectNode) parsed.path("entry");
      if (com.fiftythree.challenges.support.PublicEntryView.isUnapprovedChild(one)) {
        parsed.remove("entry");
      } else {
        com.fiftythree.challenges.support.PublicEntryView.sanitize(one);
      }
    }
    if (!parsed.path("entries").isArray()) {
      return parsed;
    }
    var kept = mapper.createArrayNode();
    for (JsonNode e : parsed.path("entries")) {
      if (hidden(e.path("challenge_id").asText(""))
          || com.fiftythree.challenges.support.PublicEntryView.isUnapprovedChild(e)) {
        continue;
      }
      kept.add(e instanceof ObjectNode o
          ? com.fiftythree.challenges.support.PublicEntryView.sanitize(o) : e);
    }
    if (kept.size() != parsed.path("entries").size()) {
      parsed.set("entries", kept);
      if (parsed.has("count")) parsed.put("count", kept.size());
    }
    return parsed;
  }

  // ──────────────────────────────── writes ─────────────────────────────────

  private ResponseEntity<?> write(String action, Map<String, Object> request) {
    if (!PROXY_WRITES.contains(action)) {
      return ResponseEntity.status(400).body(Map.of("error", "Unknown action: " + action));
    }
    if (SELF_ONLY.contains(action)) {
      String self = caller.email(str(request.get("session_token")));
      if (self == null) {
        return ResponseEntity.status(401).body(Map.of("error", "Please sign in."));
      }
      Map<String, Object> own = new LinkedHashMap<>(request);
      own.put("email", self);
      request = own;
    }
    if (GATED_WRITE_ACTIONS.contains(action)) {
      String challengeId = challengeIdFrom(request);
      if (!challengeId.isEmpty()) {
        boolean blocked = "cast_vote".equals(action)
            ? gates.isVoteBlocked(challengeId)
            : gates.isEntryBlocked(challengeId);
        if (blocked) {
          // Refused here, before anything reaches upstream: this proxy is the
          // containment layer when a client bypasses the UI.
          // The actor comes from the session this proxy was already handed, so
          // the gate log says who was refused rather than only that someone was.
          CustomSessionVerifier.Session actor =
              sessions.verify(str(request.get("session_token")));
          audit.gateLog("", challengeId, "enforcement_block", action,
              "challengeApi proxy blocked a '" + action + "' for a launch-blocked challenge.",
              actor == null ? "" : actor.email());
          return ResponseEntity.status(403).body(Map.of(
              "error", "This challenge is temporarily blocked pending legal/compliance review."));
        }
      }
    }

    if ("login".equals(action) && caller.isSuspended(str(request.get("email")))) {
      // Suspended in user management: no session, whichever account system
      // holds the password.
      return ResponseEntity.status(403).body(Map.of(
          "success", false, "error", "This account is suspended. Please contact 53 Challenges."));
    }

    if ("login".equals(action)) {
      // The site's real sign-in path — the one a password-guessing attempt
      // would use, since /api/auth/login is not what the frontend calls.
      // Counted by address for the same reason as there.
      String attempted = str(request.get("email")).toLowerCase().trim();
      if (!attempted.isEmpty() && !loginAttempts.allow(attempted)) {
        return ResponseEntity.status(429).body(Map.of(
            "error", "Too many sign-in attempts. Please wait a few minutes and try again."));
      }
    }

    Map<String, Object> payload = new LinkedHashMap<>(request);
    UpstreamResponse res = upstream.postTo(upstream.sibling("publicChallengeApi"), payload);

    if ("login".equals(action)) {
      String email = str(request.get("email")).toLowerCase().trim();
      JsonNode body = res.body();
      boolean upstreamOk = res.status() / 100 == 2 && body.path("success").asBoolean(false);
      boolean needsVerification = body.path("requiresVerification").asBoolean(false)
          || body.path("requires_verification").asBoolean(false);
      if (upstreamOk) {
        loginAttempts.clear(email);
        return ResponseEntity.ok(attachSessionToken(body));
      }
      if (!needsVerification) {
        // Accounts made through "Create account" are not upstream, so the
        // upstream refusing them says nothing. They are ours (local_account),
        // or — for sign-ups from before that existed — the Base44 platform's.
        String password = str(request.get("password"));
        UpstreamAuthClient.AuthenticatedUser user =
            localAccounts.login(email, password).orElse(null);
        if (user == null) {
          user = platform.login(email, password);
        }
        if (user != null) {
          loginAttempts.clear(email);
          return ResponseEntity.ok(sessionFor(user));
        }
      }
      return ResponseEntity.status(res.status()).body(body);
    }
    return ResponseEntity.status(res.status()).body(res.body());
  }


  /**
   * Trades a valid session token for a JWT.
   *
   * <p>Only needed by browsers that signed in before login began issuing both
   * credentials. Without it those users would appear anonymous to the entity
   * API — their data silently missing — until the session expired and they
   * signed in again.
   *
   * <p>This grants nothing new: the session token is already server-signed
   * proof of the same identity, and an invalid one is refused outright.
   */
  private ResponseEntity<?> exchangeToken(Map<String, Object> request) {
    CustomSessionVerifier.Session session =
        sessions.verify(str(request.get("session_token")));
    if (session == null) {
      return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
    }
    return ResponseEntity.ok(Map.of(
        "success", true,
        "access_token", jwt.issue(session.email(), session.name(), session.uid())));
  }
  /**
   * "Create account": register emails a code through our own mail server,
   * verify_registration confirms it and signs the person in (same reply as a
   * login), resend_registration emails a new code.
   */
  private ResponseEntity<?> signup(String action, Map<String, Object> request) {
    String email = str(request.get("email"));
    // Age gate, on the server: "Create account" needs a date of birth showing
    // 16 or over. It is checked (not recorded) when the code is requested —
    // the address is not proven yet, so nothing is written against it — and
    // recorded once the code proves the person owns the address.
    boolean needsAge = !"resend_registration".equals(action);
    if (needsAge) {
      if (ages == null) {
        return ResponseEntity.status(503).body(Map.of(
            "success", false, "error", "Sign-up is not available right now. Please try again later."));
      }
      var age = ages.check(str(request.get("date_of_birth")));
      if (age.invalid()) {
        return ResponseEntity.status(400).body(Map.of(
            "success", false, "needs_age_confirmation", true,
            "error", "Please enter your date of birth."));
      }
      if (age.blocked()) {
        return ResponseEntity.status(403).body(Map.of(
            "success", false, "underage", true,
            "error", com.fiftythree.challenges.misc.AgeAttestationService.UNDERAGE_MESSAGE));
      }
    }
    LocalAccountService.Outcome outcome = switch (action) {
      case "register" -> localAccounts.register(
          email, str(request.get("password")), str(request.get("full_name")));
      case "verify_registration" -> localAccounts.verify(
          email, str(request.get("code")), str(request.get("password")));
      default -> localAccounts.resend(email);
    };
    if (!outcome.succeeded()) {
      return ResponseEntity.status(outcome.status())
          .body(Map.of("success", false, "error", outcome.error()));
    }
    if (outcome.user() != null) {
      // The code proved the address: record the date of birth. The first one
      // on record wins, so this can still refuse (an earlier under-16 record).
      var age = ages.record(outcome.user().email(), str(request.get("date_of_birth")));
      if (age.blocked()) {
        return ResponseEntity.status(403).body(Map.of(
            "success", false, "underage", true,
            "error", com.fiftythree.challenges.misc.AgeAttestationService.UNDERAGE_MESSAGE));
      }
      return ResponseEntity.ok(sessionFor(outcome.user()));
    }
    return ResponseEntity.ok(Map.of("success", true));
  }

  /** "Sign in with Google" (optional: off until GOOGLE_CLIENT_ID is set). */
  private com.fiftythree.challenges.auth.GoogleIdTokenVerifier googleVerifier;

  /** Records and checks the date of birth for new Google accounts (optional, so tests can build without it). */
  private com.fiftythree.challenges.misc.AgeAttestationService ages;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setAgeAttestationService(com.fiftythree.challenges.misc.AgeAttestationService ages) {
    this.ages = ages;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setGoogleVerifier(com.fiftythree.challenges.auth.GoogleIdTokenVerifier googleVerifier) {
    this.googleVerifier = googleVerifier;
  }

  /**
   * google_config -> {enabled, client_id} for the button;
   * google_login {credential} -> the same reply as a password login.
   * The token must be Google-signed, for this site's client, unexpired and
   * carry a verified email; the account is signed in, or created on first use.
   */
  private ResponseEntity<?> google(String action, Map<String, Object> request) {
    boolean on = googleVerifier != null && googleVerifier.enabled();
    if ("google_config".equals(action)) {
      return ResponseEntity.ok(on
          ? Map.of("enabled", true, "client_id", googleVerifier.clientId())
          : Map.of("enabled", false));
    }
    if (!on) {
      return ResponseEntity.status(503).body(Map.of(
          "success", false, "error", "Google sign-in is not available. Please use your email and password."));
    }
    var google = googleVerifier.verify(str(request.get("credential"))).orElse(null);
    if (google == null) {
      return ResponseEntity.status(401).body(Map.of(
          "success", false, "error", "We couldn't confirm your Google sign-in. Please try again."));
    }
    if (caller.isSuspended(google.email())) {
      return ResponseEntity.status(403).body(Map.of(
          "success", false, "error", "This account is suspended. Please contact 53 Challenges."));
    }
    // Age gate: Google says nothing about age, so a NEW account (no confirmed
    // account here yet) needs a date of birth first, under the same 16+ rule
    // as email sign-up. It is recorded (age_attestation) either way, so an
    // under-age attempt leaves a trail. Existing accounts sign straight in.
    if (!localAccounts.hasConfirmedAccount(google.email())) {
      String dob = str(request.get("date_of_birth")).trim();
      if (dob.isEmpty()) {
        return ResponseEntity.status(409).body(Map.of(
            "success", false, "needs_age_confirmation", true, "email", google.email(),
            "error", "Please confirm your date of birth to create your account."));
      }
      if (ages == null) {
        return ResponseEntity.status(503).body(Map.of(
            "success", false, "error", "Google sign-up is not available right now. Please create an account with your email."));
      }
      com.fiftythree.challenges.misc.AgeAttestationService.Result age = ages.record(google.email(), dob);
      if (age.invalid()) {
        return ResponseEntity.status(400).body(Map.of(
            "success", false, "needs_age_confirmation", true, "error", "Please enter a real date of birth."));
      }
      if (age.blocked()) {
        return ResponseEntity.status(403).body(Map.of(
            "success", false, "underage", true,
            "error", com.fiftythree.challenges.misc.AgeAttestationService.UNDERAGE_MESSAGE));
      }
    }
    return localAccounts.signInWithVerifiedEmail(google.email(), google.name())
        .<ResponseEntity<?>>map(user -> ResponseEntity.ok(sessionFor(user)))
        .orElseGet(() -> ResponseEntity.status(400).body(Map.of(
            "success", false, "error", "That Google account has no usable email address.")));
  }

  /** The login reply for an account verified somewhere other than upstream. */
  private Map<String, Object> sessionFor(UpstreamAuthClient.AuthenticatedUser user) {
    Map<String, Object> profile = new LinkedHashMap<>();
    profile.put("id", user.uid());
    profile.put("email", user.email());
    profile.put("full_name", user.name());
    profile.put("role", "user");
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("success", true);
    out.put("user", profile);
    out.put("session_token", sessions.sign(user.email(), user.name(), user.uid()));
    out.put("access_token", jwt.issue(user.email(), user.name(), user.uid()));
    return out;
  }

  /** Attaches both credentials — session token and JWT — to a successful login. */
  private JsonNode attachSessionToken(JsonNode body) {
    if (!(body instanceof ObjectNode parsed)) {
      return body;
    }
    String email = parsed.path("user").path("email").asText("");
    if (!parsed.path("success").asBoolean(false) || email.isEmpty()) {
      return parsed;
    }
    String name = parsed.path("user").path("full_name").asText("");
    String uid = parsed.path("user").path("id").asText("");
    parsed.put("session_token", sessions.sign(email, name, uid));
    // The same identity as a JWT, which is what the entity API reads. The SDK
    // sends it as a bearer header, where a body field cannot reach; the
    // session token stays because every ported function still expects it.
    parsed.put("access_token", jwt.issue(email, name, uid));
    return parsed;
  }

  // ───────────────────────────── other actions ─────────────────────────────

  /**
   * The category list.
   *
   * <p>Upstream has no categories endpoint yet, so the list is derived from
   * live challenge data — real categories rather than a hardcoded list. The
   * upstream endpoint is tried first, so this starts using it automatically
   * once it exists.
   */
  private ResponseEntity<?> categories(Map<String, Object> request) {
    Map<String, String> params = new LinkedHashMap<>();
    if (truthy(request.get("include_inactive"))) {
      params.put("include_inactive", "true");
    }
    UpstreamResponse direct =
        upstream.getFrom(upstream.sibling("publicChallengeApi"), "categories", params);
    if (direct.status() / 100 == 2 && direct.body().path("categories").isArray()) {
      return ResponseEntity.ok(direct.body());
    }

    Map<String, String[]> seen = new LinkedHashMap<>();
    for (JsonNode c : upstream.challenges(Map.of("limit", "500"))) {
      String raw = c.path("category").asText("").trim();
      if (raw.isEmpty()) {
        continue;
      }
      String normalised = raw.toLowerCase().replace('_', '-');
      seen.putIfAbsent(normalised, new String[] {raw, c.path("cover_image").asText("")});
    }

    List<Map<String, Object>> categories = new ArrayList<>();
    int order = 0;
    for (Map.Entry<String, String[]> e : seen.entrySet()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("key", e.getKey().replace('-', '_'));
      row.put("label", titleCase(e.getValue()[0].replace('_', ' ')));
      row.put("description", "");
      row.put("image_url", e.getValue()[1]);
      row.put("sort_order", order++);
      row.put("is_active", true);
      categories.add(row);
    }
    return ResponseEntity.ok(Map.of("categories", categories, "count", categories.size()));
  }

  /**
   * Dashboard totals.
   *
   * <p>One request here instead of one per challenge from the browser, which
   * used to trip the platform rate limit. The upstream calls still happen, but
   * batched and server-side.
   */
  private ResponseEntity<?> entryTotals() {
    List<JsonNode> challenges = upstream.challenges(Map.of("limit", "500"));
    int entries = 0;
    for (int i = 0; i < challenges.size(); i += TOTALS_BATCH) {
      for (JsonNode c : challenges.subList(i, Math.min(i + TOTALS_BATCH, challenges.size()))) {
        entries += upstream.entries(c.path("id").asText(""), 500).size();
      }
    }
    return ResponseEntity.ok(Map.of("challenges", challenges.size(), "entries", entries));
  }

  /**
   * Password reset, which lives on a sibling function rather than as an action.
   *
   * <p>No API key is sent: the parent's forgotPassword is a public endpoint,
   * and forwarding the key would widen where it travels for no benefit.
   */
  /** Ends every session of the signed-in person, on every device (this one too). */
  private ResponseEntity<?> signOutEverywhere(Map<String, Object> request) {
    String email = caller.email(str(request.get("session_token")));
    if (email == null) {
      return ResponseEntity.status(401).body(Map.of("error", "Please sign in."));
    }
    if (revocations == null || !revocations.revokeAll(email)) {
      return ResponseEntity.status(503).body(Map.of(
          "error", "Signing out other devices is not available right now."));
    }
    return ResponseEntity.ok(Map.of("success", true));
  }

  private com.fiftythree.challenges.security.SessionRevocations revocations;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setRevocations(com.fiftythree.challenges.security.SessionRevocations revocations) {
    this.revocations = revocations;
  }

  private ResponseEntity<?> passwordReset(String action, Map<String, Object> request) {
    // Accounts made through "Create account" are ours, and so are the reset
    // links we send for them (marked by their prefix). Everything else is the
    // main 53 site's, and goes there exactly as before.
    String token = str(request.get("token"));
    if ("forgot_password".equals(action) && localAccounts.ownsAccount(str(request.get("email")))) {
      return localReset(localAccounts.requestReset(str(request.get("email"))), Map.of("success", true));
    }
    if ("verify_reset".equals(action) && LocalAccountService.isLocalResetToken(token)) {
      LocalAccountService.Outcome outcome = localAccounts.checkReset(token);
      // The reset page reads `valid`, and expects a 200 either way.
      return ResponseEntity.ok(outcome.succeeded()
          ? Map.of("valid", true)
          : Map.of("valid", false, "error", outcome.error()));
    }
    if ("reset_password".equals(action) && LocalAccountService.isLocalResetToken(token)) {
      return localReset(localAccounts.completeReset(token, firstNonBlank(
          str(request.get("new_password")), str(request.get("newPassword")))), Map.of("success", true));
    }
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("action", RESET_ACTIONS.get(action));
    if ("forgot_password".equals(action)) {
      payload.put("email", str(request.get("email")));
    }
    if ("verify_reset".equals(action)) {
      payload.put("token", str(request.get("token")));
    }
    if ("reset_password".equals(action)) {
      payload.put("token", str(request.get("token")));
      payload.put("newPassword", firstNonBlank(
          str(request.get("new_password")), str(request.get("newPassword"))));
    }
    UpstreamResponse res = upstream.postTo(upstream.sibling("forgotPassword"), payload);
    return ResponseEntity.status(res.status()).body(res.body());
  }

  private static ResponseEntity<?> localReset(LocalAccountService.Outcome outcome, Map<String, Object> ok) {
    return outcome.succeeded()
        ? ResponseEntity.ok(ok)
        : ResponseEntity.status(outcome.status()).body(Map.of("success", false, "error", outcome.error()));
  }

  // ─────────────────────────────── plumbing ────────────────────────────────

  /** The challenge a gated write refers to, wherever the caller put it. */
  private static String challengeIdFrom(Map<String, Object> request) {
    String direct = str(request.get("challenge_id"));
    if (!direct.isEmpty()) {
      return direct;
    }
    if (request.get("entry") instanceof Map<?, ?> entry) {
      return str(entry.get("challenge_id"));
    }
    return "";
  }

  private static String titleCase(String value) {
    StringBuilder out = new StringBuilder(value.length());
    boolean atWordStart = true;
    for (char c : value.toCharArray()) {
      out.append(atWordStart ? Character.toUpperCase(c) : c);
      atWordStart = !Character.isLetterOrDigit(c);
    }
    return out.toString();
  }

  private static boolean truthy(Object v) {
    return Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v));
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return "";
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
