package com.fiftythree.challenges.upstream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.auth.LocalAccountService;
import com.fiftythree.challenges.compliance.ComplianceAuditService;
import com.fiftythree.challenges.lifecycle.LifecycleGateService;
import com.fiftythree.challenges.security.CustomSessionVerifier;
import com.fiftythree.challenges.security.JwtService;
import com.fiftythree.challenges.support.RateLimiter;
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

  private com.fiftythree.challenges.catalog.AdminChallengeActions challengeActions;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setChallengeActions(com.fiftythree.challenges.catalog.AdminChallengeActions a) {
    this.challengeActions = a;
  }

  private com.fiftythree.challenges.security.SessionCookies sessionCookies;

  @org.springframework.beans.factory.annotation.Autowired
  public void setSessionCookies(com.fiftythree.challenges.security.SessionCookies c) {
    this.sessionCookies = c;
  }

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
      "submit_judge_application", "categories",
      "check_email", "my_classes", "my_details");

  /** Proxied actions about a person: signed-in only, and always about themselves. */
  static final Set<String> SELF_ONLY = Set.of("check_email", "my_classes", "my_details");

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

  /** The password-reset actions, all answered by LocalAccountService. */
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
  private final LocalAccountService localAccounts;
  private final com.fiftythree.challenges.security.CallerResolver caller;

  /** Sign-in attempts per address. See AuthController for the reasoning. */
  private final RateLimiter resetLookups =
      new RateLimiter(10, java.time.Duration.ofMinutes(15));

  /** The visitor's address: the last X-Forwarded-For hop, which nginx appends itself. */
  private static String callerIp() {
    var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
    if (!(attrs instanceof org.springframework.web.context.request.ServletRequestAttributes s)) {
      return "unknown";
    }
    var req = s.getRequest();
    String fwd = req.getHeader("X-Forwarded-For");
    if (fwd != null && !fwd.isBlank()) {
      String[] hops = fwd.split(",");
      return hops[hops.length - 1].trim();
    }
    return req.getRemoteAddr();
  }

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
      LocalAccountService localAccounts,
      com.fiftythree.challenges.security.CallerResolver caller) {
    this.caller = caller;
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

  private static final java.util.Set<String> CACHED_ACTIONS =
      java.util.Set.of("categories", "challenges", "entry_totals");
  private final com.fiftythree.challenges.support.ShortCache<ResponseEntity<?>> publicReads =
      new com.fiftythree.challenges.support.ShortCache<>(10_000, 500);

  private static String cacheKey(String action, Map<String, Object> request) {
    StringBuilder key = new StringBuilder(action);
    new java.util.TreeMap<>(request).forEach((k, v) -> {
      if (!"session_token".equals(k) && !"action".equals(k)) {
        key.append('|').append(k).append('=').append(v);
      }
    });
    return key.toString();
  }

  private ResponseEntity<?> publicRead(String action, Map<String, Object> request) {
    return switch (action) {
      case "categories" -> categories(request);
      case "entry_totals" -> entryTotals();
      default -> read(action, request);
    };
  }

  @PostMapping("/api/apps/{appId}/functions/challengeApi")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String action = str(request.get("action"));
    if (action.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "Missing action"));
    }

    try {
      if (CACHED_ACTIONS.contains(action)) {
        // The same for every visitor, and most of the traffic at 500 users:
        // served from a 10-second cache (see ShortCache).
        ResponseEntity<?> cached = publicReads.get(cacheKey(action, request), () -> {
          ResponseEntity<?> fresh = publicRead(action, request);
          return fresh.getStatusCode().is2xxSuccessful() ? fresh : null;
        });
        return cached != null ? cached : publicRead(action, request);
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
      publicReads.clear();
      return write(action, request);
    } catch (com.fiftythree.challenges.auth.LocalAccountService.LoginBusyException busy) {
      return ResponseEntity.status(503).header("Retry-After", "5").body(Map.of("success", false,
          "error", "Sign-in is busy right now. Please try again in a few seconds."));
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

    if ("challenges".equals(action)) {
      // This site's own catalogue (migration/REMOVE-BASE44.md, Phase 1).
      ObjectNode body = mapper.createObjectNode();
      var list = mapper.createArrayNode();
      upstream.challenges(params).forEach(c -> {
        // Where the challenge is in its life, from the one resolver every
        // page uses (hero, cards, Explore, Vote).
        if (lifecycle != null && c instanceof ObjectNode o) {
          o.set("lifecycle", mapper.valueToTree(lifecycle.resolve(o)));
        }
        list.add(c);
      });
      body.set("challenges", list);
      body.put("count", list.size());
      return ResponseEntity.ok(filterChallenges(body));
    }

    if ("entries".equals(action)) {
      // This site's own entries (Phase 2), filtered and stripped below.
      String cid = firstNonBlank(str(request.get("challenge_id")), str(request.get("id")));
      ObjectNode body = mapper.createObjectNode();
      var list = mapper.createArrayNode();
      upstream.entries(cid, 500).forEach(list::add);
      body.set("entries", list);
      body.put("count", list.size());
      return ResponseEntity.ok(dropHiddenEntries(body));
    }
    if ("votes".equals(action)) {
      String cid = firstNonBlank(str(request.get("challenge_id")), str(request.get("id")));
      Map<String, Object> counts = new LinkedHashMap<>();
      long total = 0;
      for (JsonNode e : upstream.entries(cid, 500)) {
        long n = e.path("community_votes").asLong(0);
        counts.put(e.path("id").asText(""), n);
        total += n;
      }
      return ResponseEntity.ok(Map.of("counts", counts, "total", total));
    }

    // "classes": a parent-only feature with no data on this site.
    return ResponseEntity.ok(Map.of("classes", List.of(), "count", 0));
  }

  /** Whether a challenge may be shown to an anonymous caller. */
  private boolean isPubliclyVisible(String challengeId) {
    List<JsonNode> found = upstream.challenges(Map.of("id", challengeId));
    if (found.isEmpty()) {
      // Not a challenge of ours: nothing to show for it.
      return false;
    }
    return isPublicStatus(found.get(0));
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

    if ("login".equals(action)) {
      // Accounts are this site's own (migration/REMOVE-BASE44.md, Phase 3).
      // One message for every failure, so it cannot reveal which addresses
      // have accounts; it says how people from before the move get in.
      String email = str(request.get("email")).toLowerCase().trim();
      com.fiftythree.challenges.auth.AuthenticatedUser user =
          localAccounts.login(email, str(request.get("password"))).orElse(null);
      if (user == null) {
        return ResponseEntity.status(401).body(Map.of("success", false, "error",
            "Invalid email or password. If you joined before 30 November 2026, choose "
                + "\"Forgot password\" once to set a new password."));
      }
      loginAttempts.clear(email);
      return ResponseEntity.ok(sessionFor(user));
    }

    if ("submit_judge_application".equals(action)) {
      return judgeApplication(request);
    }

    // Classes were a parent-only feature with no data on this site.
    if ("my_classes".equals(action)) {
      return ResponseEntity.ok(Map.of("classes", List.of(), "count", 0));
    }
    if ("my_details".equals(action)) {
      return ResponseEntity.ok(myDetails(str(request.get("email"))));
    }
    if ("check_email".equals(action)) {
      return ResponseEntity.ok(Map.of("exists", localAccounts.hasConfirmedAccount(str(request.get("email")))));
    }
    // Sponsor applications use the sponsorApplication function.
    return ResponseEntity.status(400).body(Map.of("error", "Unknown action: " + action));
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
    // Retired: it minted a fresh credential from an old one without the
    // revocation and suspension checks, so a stolen token outlived "sign out
    // everywhere". Old browsers move to the cookie via authAdopt.
    return ResponseEntity.status(410).body(Map.of("error", "Please sign in again."));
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
  private com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setLifecycle(com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle) {
    this.lifecycle = lifecycle;
  }

  private com.fiftythree.challenges.engine.EntryQueryRepository myEntries;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setMyEntries(com.fiftythree.challenges.engine.EntryQueryRepository entries) {
    this.myEntries = entries;
  }

  /**
   * What forms may fill in for the signed-in person: the name given at sign-up
   * (or on their last entry), the date of birth recorded at sign-up, and the
   * state of their last entry. Only ever their own (SELF_ONLY).
   */
  private Map<String, Object> myDetails(String email) {
    Map<String, Object> out = new LinkedHashMap<>();
    String name = localAccounts.fullNameOf(email).orElse("");
    String state = "";
    if (myEntries != null) {
      com.fiftythree.challenges.entity.EntryEntity last = myEntries.findByCreatorEmail(email).stream()
          .filter(e -> e.getCreatedDate() != null)
          .max(java.util.Comparator.comparing(com.fiftythree.challenges.entity.EntryEntity::getCreatedDate))
          .orElse(null);
      if (last != null) {
        if (name.isEmpty() && last.getCreatorName() != null && !last.getCreatorName().contains("@")) {
          name = last.getCreatorName().trim();
        }
        state = last.getState() == null ? "" : last.getState();
      }
    }
    out.put("full_name", name);
    out.put("date_of_birth", ages == null ? "" : ages.dateOfBirthOnRecord(email).orElse(""));
    out.put("state", state);
    return out;
  }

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
  private Map<String, Object> sessionFor(com.fiftythree.challenges.auth.AuthenticatedUser user) {
    Map<String, Object> profile = new LinkedHashMap<>();
    profile.put("id", user.uid());
    profile.put("email", user.email());
    profile.put("full_name", user.name());
    profile.put("role", "user");
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("success", true);
    out.put("user", profile);
    // The session goes in the HttpOnly cookie only; no token in the body.
    sessionCookies.issue(user.email(), user.name(), user.uid());
    return out;
  }



  /**
   * "Become a judge": saved on this site's judges register as an application
   * (Phase 4). The address must be confirmed with an emailed code first.
   */
  private ResponseEntity<?> judgeApplication(Map<String, Object> request) {
    String email = str(request.get("email")).toLowerCase().trim();
    if (judgingStore == null || emailVerification == null) {
      return ResponseEntity.status(503).body(Map.of("success", false, "error", "Applications are unavailable."));
    }
    com.fiftythree.challenges.entity.EmailVerificationEntity verified;
    try {
      verified = emailVerification.check(email, "judge_application", str(request.get("verification_token")));
    } catch (IllegalStateException e) {
      return ResponseEntity.status(400).body(Map.of("success", false, "error", e.getMessage(),
          "needs_verification", true));
    }
    Map<String, Object> result = judgingStore.submitApplication(request, email);
    if (Boolean.TRUE.equals(result.get("success"))) {
      emailVerification.consume(verified);
      claimFiles(request.get("supporting_files"), request.get("works"));
      inviteToLogin(email, str(request.get("full_name")));
      return ResponseEntity.ok(result);
    }
    return ResponseEntity.status(Boolean.TRUE.equals(result.get("duplicate")) ? 409 : 400).body(result);
  }

  private com.fiftythree.challenges.auth.LocalAccountService loginInvites;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setLoginInvites(com.fiftythree.challenges.auth.LocalAccountService s) {
    this.loginInvites = s;
  }

  /** A login for someone who has just used a form without one (never fails the form). */
  private void inviteToLogin(String email, String name) {
    if (loginInvites == null || email == null || email.isBlank()) return;
    try {
      loginInvites.inviteContact(email, name);
    } catch (Exception e) {
      org.slf4j.LoggerFactory.getLogger(getClass()).warn("Login invitation for {} failed: {}", email, e.toString());
    }
  }

  private com.fiftythree.challenges.media.MediaStorage mediaStorage;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setMediaStorage(com.fiftythree.challenges.media.MediaStorage s) {
    this.mediaStorage = s;
  }

  /** Makes the form's uploaded files public now that it has been submitted. */
  private void claimFiles(Object... urls) {
    if (mediaStorage == null) return;
    for (Object u : urls) {
      if (u instanceof java.util.Collection<?> c) {
        for (Object item : c) {
          if (item instanceof Map<?, ?> m) {
            claimFiles(m.get("url"), m.get("file_url"));
          } else {
            claimFiles(item);
          }
        }
      } else if (u != null) {
        mediaStorage.claim(String.valueOf(u));
      }
    }
  }

  private com.fiftythree.challenges.judging.local.JudgingStore judgingStore;
  private com.fiftythree.challenges.verification.EmailVerificationService emailVerification;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setJudging(com.fiftythree.challenges.judging.local.JudgingStore judgingStore,
      com.fiftythree.challenges.verification.EmailVerificationService emailVerification) {
    this.judgingStore = judgingStore;
    this.emailVerification = emailVerification;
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
    if (challengeActions != null) {
      List<Map<String, Object>> local = challengeActions.categoryList();
      if (!local.isEmpty()) {
        return ResponseEntity.ok(Map.of("categories", local, "count", local.size()));
      }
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
    long entries = 0;
    for (JsonNode c : challenges) {
      entries += c.path("submission_count").asLong(0);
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
    // Every reset is this site's own (Phase 3). A link from the main 53 site
    // no longer works: the reply asks for a new one, which comes from here.
    String token = str(request.get("token"));
    if ("forgot_password".equals(action)) {
      // The reply says whether an account exists, so lookups are limited
      // per IP address: enough for a person, not for checking a list.
      if (!resetLookups.allow("ip:" + callerIp())) {
        return ResponseEntity.status(429).body(Map.of("success", false,
            "error", "Too many attempts. Please wait a few minutes and try again."));
      }
      LocalAccountService.Outcome outcome = localAccounts.requestReset(str(request.get("email")));
      if (outcome.status() == 404) {
        return ResponseEntity.status(404).body(Map.of("success", false, "no_account", true,
            "error", outcome.error()));
      }
      return localReset(outcome, Map.of("success", true));
    }
    if ("verify_reset".equals(action)) {
      LocalAccountService.Outcome outcome = localAccounts.checkReset(token);
      // The reset page reads `valid`, and expects a 200 either way.
      return ResponseEntity.ok(outcome.succeeded()
          ? Map.of("valid", true)
          : Map.of("valid", false, "error", outcome.error()));
    }
    return localReset(localAccounts.completeReset(token, firstNonBlank(
        str(request.get("new_password")), str(request.get("newPassword")))), Map.of("success", true));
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
