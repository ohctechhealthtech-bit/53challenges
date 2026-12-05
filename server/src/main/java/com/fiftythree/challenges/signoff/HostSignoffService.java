package com.fiftythree.challenges.signoff;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.entity.ChallengeRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fiftythree.challenges.mail.MailService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Who holds a challenge back, and when it is released.
 *
 * <p>The rule, replacing the admin "interim compliance gate":
 * <ul>
 *   <li>A challenge an admin creates directly is not held. It opens and
 *       closes on its own dates.
 *   <li>A challenge made from a host's request is registered here when the
 *       admin converts or approves the request. It takes no entries or votes
 *       until the host confirms the policy checklist and signs off from their
 *       dashboard; that sign-off is what makes it live.
 * </ul>
 * A challenge with no record here is not held — including every challenge
 * that existed before this rule.
 */
@Service
public class HostSignoffService {

  private org.springframework.beans.factory.ObjectProvider<com.fiftythree.challenges.readiness.StageGateGuard> readinessGuard;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setReadinessGuard(
      org.springframework.beans.factory.ObjectProvider<com.fiftythree.challenges.readiness.StageGateGuard> g) {
    this.readinessGuard = g;
  }

  private com.fiftythree.challenges.readiness.StageGateGuard readinessGuard() {
    return readinessGuard == null ? null : readinessGuard.getIfAvailable();
  }

  private static final Logger log = LoggerFactory.getLogger(HostSignoffService.class);

  public static final String AWAITING = "awaiting_signoff";
  public static final String LIVE = "live";

  /** One item the host must confirm. */
  public record Item(String key, String label) {}

  /** What the host confirms before going live. Every item is required. */
  public static final List<Item> CHECKLIST = List.of(
      new Item("terms_accepted",
          "I have read and accept the competition terms, rules and the 53 Challenges policies for this challenge."),
      new Item("prize_funding_confirmed",
          "The prizes described for this challenge are funded and will be provided to the winners."),
      new Item("permits_responsibility",
          "I am responsible for any permits or approvals this competition needs where it runs."),
      new Item("guardian_consent_rules",
          "Under-18 entrants need a parent or guardian's consent, and I will not collect their details any other way."),
      new Item("voting_rules_accepted",
          "I accept how voting and judging work for this challenge, and that results are final once published."));

  private final HostSignoffRepository signoffs;
  private final ChallengeRepository challenges;
  private final ObjectMapper mapper;
  private final MailService mail;
  private final String siteUrl;
  private final Clock clock;

  @Autowired
  public HostSignoffService(HostSignoffRepository signoffs, ChallengeRepository challenges, ObjectMapper mapper,
      MailService mail, @Value("${app.site-url:https://53challenges.com}") String siteUrl) {
    this(signoffs, challenges, mapper, mail, siteUrl, Clock.systemUTC());
  }

  HostSignoffService(HostSignoffRepository signoffs, ChallengeRepository challenges, ObjectMapper mapper,
      MailService mail, String siteUrl, Clock clock) {
    this.signoffs = signoffs;
    this.challenges = challenges;
    this.mapper = mapper;
    this.mail = mail;
    this.siteUrl = (siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.trim()).replaceAll("/+$", "");
    this.clock = clock;
  }

  /** True while a host-requested challenge is waiting for its host. */
  public boolean isAwaiting(String challengeId) {
    if (challengeId == null || challengeId.isBlank()) {
      return false;
    }
    return signoffs.findByChallengeId(challengeId.trim())
        .map(s -> !LIVE.equals(s.getStatus()))
        .orElse(false);
  }

  /** The ids, out of those given, that are waiting for their host. One query. */
  public Set<String> awaitingAmong(Collection<String> challengeIds) {
    Set<String> out = new LinkedHashSet<>();
    if (challengeIds == null || challengeIds.isEmpty()) {
      return out;
    }
    for (HostSignoffEntity s : signoffs.findByChallengeIdIn(challengeIds)) {
      if (!LIVE.equals(s.getStatus())) {
        out.add(s.getChallengeId());
      }
    }
    return out;
  }

  /**
   * Holds a host-requested challenge for its host. Called when an admin
   * converts or approves the request. Does nothing if it is already recorded.
   */
  public void register(String challengeId, String requestId, String source, String hostEmail,
      String title, String registeredBy) {
    String cid = challengeId == null ? "" : challengeId.trim();
    String email = norm(hostEmail);
    if (cid.isEmpty() || email.isEmpty()) {
      // Without a host there is nobody to sign off; holding it would leave it
      // closed for good. Logged so an admin can see why it went straight live.
      log.warn("Host challenge {} not held for sign-off: no host email on request {}", cid, requestId);
      return;
    }
    if (signoffs.findByChallengeId(cid).isPresent()) {
      return;
    }
    Instant now = clock.instant();
    HostSignoffEntity s = new HostSignoffEntity();
    s.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    s.setChallengeId(cid);
    s.setRequestId(clip(requestId, 64));
    s.setRequestSource(source == null || source.isBlank() ? "parent" : source);
    s.setHostEmail(email);
    s.setChallengeTitle(clip(title, 255));
    s.setStatus(AWAITING);
    s.setRegisteredBy(clip(registeredBy, 255));
    s.setCreatedDate(now);
    s.setUpdatedDate(now);
    signoffs.save(s);
    log.info("Host challenge {} held for sign-off by {}", cid, email);
    // Best effort: the dashboard shows it either way.
    String name = s.getChallengeTitle() == null || s.getChallengeTitle().isBlank() ? "Your challenge" : s.getChallengeTitle();
    mail.send(email, name + " is ready for your sign-off",
        "Good news — we've set up " + name + " on 53 Challenges from your request.\n\n"
            + "It stays closed to entries and votes until you review the competition terms and policies, "
            + "sign off and make it live. You can do that from your host dashboard:\n"
            + siteUrl + "/host-dashboard\n\n"
            + "— The 53 Challenges team");
  }

  /** The host's challenges, awaiting first, for their dashboard. */
  public List<Map<String, Object>> forHost(String hostEmail) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (HostSignoffEntity s : signoffs.findByHostEmailOrderByCreatedDateDesc(norm(hostEmail))) {
      out.add(view(s));
    }
    out.sort((a, b) -> Boolean.compare(LIVE.equals(a.get("status")), LIVE.equals(b.get("status"))));
    return out;
  }

  /** What signing off produced: the record, or an error with its status. */
  public record Result(int status, String error, Map<String, Object> signoff) {
    static Result fail(int status, String error) { return new Result(status, error, null); }
    public boolean ok() { return error == null; }
  }

  /** The host confirms every item, signs with their name, and the challenge goes live. */
  public Result signOff(String challengeId, String callerEmail, Map<?, ?> confirmed, String signedName) {
    Optional<HostSignoffEntity> found = signoffs.findByChallengeId(challengeId == null ? "" : challengeId.trim());
    if (found.isEmpty()) {
      return Result.fail(404, "This challenge is not waiting for a host sign-off.");
    }
    HostSignoffEntity s = found.get();
    // Only the host the request came from. An admin cannot sign for them.
    if (!s.getHostEmail().equals(norm(callerEmail))) {
      return Result.fail(403, "Only the host who requested this challenge can sign it off.");
    }
    if (LIVE.equals(s.getStatus())) {
      return new Result(200, null, view(s));
    }
    List<String> missing = new ArrayList<>();
    Map<String, Object> record = new LinkedHashMap<>();
    for (Item item : CHECKLIST) {
      boolean ticked = confirmed != null && Boolean.TRUE.equals(asBool(confirmed.get(item.key())));
      if (!ticked) {
        missing.add(item.key());
      }
      record.put(item.key(), ticked);
    }
    if (!missing.isEmpty()) {
      return Result.fail(400, "Please confirm every item before signing off.");
    }
    String name = signedName == null ? "" : signedName.trim();
    if (name.length() < 2) {
      return Result.fail(400, "Type your full name to sign.");
    }

    Instant now = clock.instant();
    record.put("checklist_version", 1);
    try {
      s.setChecklist(mapper.writeValueAsString(record));
    } catch (Exception e) {
      s.setChecklist(record.toString());
    }
    s.setSignedName(clip(name, 255));
    s.setSignedBy(norm(callerEmail));
    s.setSignedAt(now);
    s.setStatus(LIVE);
    s.setUpdatedDate(now);
    signoffs.save(s);
    openNative(s.getChallengeId(), now);
    log.info("Host {} signed off challenge {} — live", s.getSignedBy(), s.getChallengeId());
    return new Result(200, null, view(s));
  }

  /**
   * A challenge this app created itself (from /host-apply) also needs its own
   * stage moved on; one on the main site opens on its dates once released.
   */
  private void openNative(String challengeId, Instant now) {
    challenges.findById(challengeId).ifPresent((ChallengeEntity c) -> {
      if (!"native".equals(c.getSource())) {
        return;
      }
      String stage = c.getLifecycleStatus() == null ? "" : c.getLifecycleStatus();
      if (Set.of("entry_open", "voting_open", "closed").contains(stage)) {
        return;
      }
      var guard = readinessGuard();
      if (guard != null && !guard.allows(c.getId(), "active", "host-signoff", "host_signoff.release")) {
        return; // held at its stage until readiness passes (audit-logged)
      }
      boolean startsLater = c.getStartsAt() != null && c.getStartsAt().isAfter(now);
      c.setLifecycleStatus(startsLater ? "published" : "entry_open");
      c.setStatus("active");
      c.setUpdatedDate(now);
      challenges.save(c);
    });
  }

  private Map<String, Object> view(HostSignoffEntity s) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("challenge_id", s.getChallengeId());
    out.put("challenge_title", s.getChallengeTitle());
    out.put("status", s.getStatus());
    out.put("signed_name", s.getSignedName());
    out.put("signed_at", s.getSignedAt() == null ? null : s.getSignedAt().toString());
    out.put("created_date", s.getCreatedDate() == null ? null : s.getCreatedDate().toString());
    List<Map<String, String>> items = new ArrayList<>();
    for (Item i : CHECKLIST) {
      items.add(Map.of("key", i.key(), "label", i.label()));
    }
    out.put("checklist", items);
    return out;
  }

  private static Object asBool(Object v) {
    if (v instanceof Boolean b) {
      return b;
    }
    return "true".equalsIgnoreCase(String.valueOf(v));
  }

  static String norm(String email) {
    return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
  }

  private static String clip(String v, int max) {
    String s = v == null ? "" : v.trim();
    return s.length() <= max ? s : s.substring(0, max);
  }
}
