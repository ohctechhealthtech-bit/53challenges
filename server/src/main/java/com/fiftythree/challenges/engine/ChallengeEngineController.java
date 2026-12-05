package com.fiftythree.challenges.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.vote.VoteRepository;
import com.fiftythree.challenges.support.ApiErrors;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * The Java replacement for the {@code challengeEngine} Base44 function.
 *
 * <p>Challenges live in this site's own catalogue
 * ({@link com.fiftythree.challenges.catalog.ChallengeCatalog}); entry
 * moderation works on this app's own {@code entry} table.
 *
 * <pre>
 *   list             -> {challenges}                       (public)
 *   get              -> {challenge}                        (public)
 *   entries          -> {entries} with live vote counts    (public, filtered)
 *   results          -> {published, winners} for one challenge (public; published results only)
 *   champions        -> {champions} first places of every published result (public)
 *   verification     -> {verification: {id: {level, since}}} badge per challenge (public)
 *   create           -> {challenge}                        (admin)
 *   moderate_entry   -> {ok, entry}                        (admin)
 *   moderate_entries -> {ok, results, succeeded, failed}   (admin)
 * </pre>
 */
@RestController
public class ChallengeEngineController {

  private static final Logger log = LoggerFactory.getLogger(ChallengeEngineController.class);

  private static final Set<String> PUBLIC_ACTIONS = Set.of("list", "get", "entries", "results", "champions", "verification");
  private static final Set<String> MODERATION_STATUSES = Set.of("approved", "rejected", "pending");
  private static final List<String> CHALLENGE_STATUSES =
      List.of("draft", "active", "voting", "judging", "completed", "archived");

  /**
   * Divisions that make an entrant a child in the eyes of the consent rules.
   * Kept alongside {@code is_minor} because either can be set independently.
   */
  private static final Set<String> CHILD_DIVISIONS = Set.of("children", "teens");

  private final EntryQueryRepository entries;
  private final VoteRepository votes;
  private final com.fiftythree.challenges.catalog.ChallengeCatalog catalog;
  private final CallerResolver caller;

  /**
   * Spring Boot's own mapper, injected rather than constructed.
   *
   * <p>A bare {@code new ObjectMapper()} has no JSR-310 module, so every entity
   * carrying an {@code Instant} — which is all of them, via created_date —
   * fails to serialise with "Java 8 date/time type not supported". The
   * auto-configured bean has it registered and writes ISO-8601 strings, which
   * is what the Base44 responses contained and what the client parses.
   */
  private final ObjectMapper mapper;

  public ChallengeEngineController(
      EntryQueryRepository entries,
      VoteRepository votes,
      com.fiftythree.challenges.catalog.ChallengeCatalog catalog,
      CallerResolver caller,
      ObjectMapper mapper) {
    this.entries = entries;
    this.votes = votes;
    this.catalog = catalog;
    this.caller = caller;
    this.mapper = mapper;
  }

  private com.fiftythree.challenges.hidden.HiddenChallenges hidden;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setHiddenChallenges(com.fiftythree.challenges.hidden.HiddenChallenges hidden) {
    this.hidden = hidden;
  }

  private com.fiftythree.challenges.results.ResultsService results;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setResultsService(com.fiftythree.challenges.results.ResultsService results) {
    this.results = results;
  }

  private com.fiftythree.challenges.results.ResultVerificationService verification;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setResultVerificationService(com.fiftythree.challenges.results.ResultVerificationService v) {
    this.verification = v;
  }

  @PostMapping("/api/apps/{appId}/functions/challengeEngine")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String action = str(request.get("action"));
    String sessionToken = str(request.get("session_token"));

    try {
      String email = caller.email(sessionToken);
      if (email == null && !PUBLIC_ACTIONS.contains(action)) {
        return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
      }
      boolean isAdmin = caller.isAdmin(sessionToken);

      switch (action) {
        case "list": {
          // Inactive challenges only for an admin. This asked for them
          // unconditionally on an action that takes no session, and the SPA
          // then dropped the non-live ones in the browser — so a draft was
          // sent to anyone who asked and merely not drawn. Filtering after
          // delivery is not filtering.
          List<? extends JsonNode> list = catalog.list(Map.of("limit", "200"), isAdmin);
          list.forEach(this::withLifecycle);
          return ResponseEntity.ok(Map.of("challenges", list));
        }
        case "get": {
          String id = str(request.get("id"));
          if (id.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "id required"));
          }
          // Unlike the listing above, this keeps include_inactive for everyone:
          // a finished challenge is inactive and its results page has to render
          // for the public. The difference is that this needs the id, so it
          // answers a question rather than handing out a catalogue.
          JsonNode match = catalog.get(id)
              .filter(c -> isAdmin || !"draft".equals(c.path("status").asText(""))
                  && !"deleted".equals(c.path("status").asText("")))
              .orElse(null);
          if (!isAdmin && hidden != null && hidden.isHidden(id)) {
            match = null;
          }
          if (match != null) withLifecycle(match);
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("challenge", match);
          return ResponseEntity.ok(out);
        }
        case "entries":
          if (!isAdmin && hidden != null && hidden.isHidden(str(request.get("challenge_id")))) {
            return ResponseEntity.ok(Map.of("entries", List.of()));
          }
          return entries(str(request.get("challenge_id")), isAdmin);
        case "results":
          return ResponseEntity.ok(publishedResults(str(request.get("challenge_id")), isAdmin));
        case "champions":
          return ResponseEntity.ok(Map.of("champions", champions(isAdmin)));
        case "verification":
          return ResponseEntity.ok(Map.of("verification", verificationFor(request.get("challenge_ids"), isAdmin)));
        case "create":
          return isAdmin ? create(request) : adminOnly();
        case "moderate_entry":
          return isAdmin ? moderateOne(request) : adminOnly();
        case "moderate_entries":
          return isAdmin ? moderateMany(request) : adminOnly();
        default:
          return ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      }
    } catch (Exception e) {
      log.error("challengeEngine action '{}' failed", action, e);
      return ApiErrors.internal(e);
    }
  }

  private static ResponseEntity<?> adminOnly() {
    return ResponseEntity.status(403).body(Map.of("error", "Admin only"));
  }

  private ResponseEntity<?> entries(String challengeId, boolean isAdmin) {
    if (challengeId.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "challenge_id required"));
    }

    List<EntryEntity> rows = isAdmin
        ? entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)
        : entries.findApprovedByChallengeId(challengeId);

    // Live per-entry counts from the vote table, so cards, banner and detail
    // page all show the same number without a second round trip.
    Map<String, Long> counts = new LinkedHashMap<>();
    for (Object[] row : votes.countsByEntry(challengeId)) {
      counts.put((String) row[0], (Long) row[1]);
    }

    List<Map<String, Object>> out = new ArrayList<>();
    for (EntryEntity e : rows) {
      if (!isAdmin && !publiclyListable(e)) {
        continue;
      }
      Map<String, Object> safe = publicEntry(e);
      Long live = counts.get(e.getId());
      safe.put("vote_count", live != null ? live : (e.getVoteCount() == null ? 0 : e.getVoteCount()));
      out.add(safe);
    }
    return ResponseEntity.ok(Map.of("entries", out));
  }

  /** Children and teens stay hidden until a guardian has approved. */
  /**
   * An entry as a client may see it.
   *
   * <p>Named field by field, not serialised and trimmed. This was
   * {@code convertValue(entry)} with {@code creator_email} removed — a
   * denylist over an entity that also carries the guardian's name, email,
   * mobile and address. The listing below has no authentication, so that
   * shape put a child's household contact details in a public response the
   * moment an entry was approved, and every field added to the entity later
   * would have joined them.
   *
   * <p>Whether a reader is an admin changes which entries they see, not which
   * fields: nothing here is admin-only, and an admin who needs the rest has
   * the entity API for it.
   *
   * <p>is_minor and guardian_approval_status are deliberately absent, though
   * the client filters on them too. Publishing them would say which entries
   * are a child's, to anyone who asks. publiclyListable() above already
   * withholds a child's entry that has no guardian approval, and it runs
   * before this does — the server's filter is the one that matters, and it
   * does not need the client to repeat it.
   */
  private static Map<String, Object> publicEntry(EntryEntity e) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", e.getId());
    out.put("challenge_id", nz(e.getChallengeId()));
    out.put("challenge_title", nz(e.getChallengeTitle()));
    out.put("title", nz(e.getTitle()));
    out.put("description", nz(e.getDescription()));
    // A child's entry shows a first name only and no city.
    boolean child = isChild(e);
    out.put("creator_name", child
        ? com.fiftythree.challenges.support.PublicEntryView.firstNameOnly(e.getCreatorName())
        : nz(e.getCreatorName()));
    out.put("category", nz(e.getCategory()));
    out.put("division", nz(e.getDivision()));
    out.put("state", nz(e.getState()));
    out.put("city", child ? "" : nz(e.getCity()));
    out.put("work_type", nz(e.getWorkType()));
    out.put("media_type", com.fiftythree.challenges.entry.EntryMediaType.of(e.getWorkType(), e.getWorkLink()));
    out.put("work_text", nz(e.getWorkText()));
    out.put("work_link", nz(e.getWorkLink()));
    out.put("status", nz(e.getStatus()));
    out.put("is_winner", Boolean.TRUE.equals(e.getIsWinner()));
    out.put("is_finalist", Boolean.TRUE.equals(e.getIsFinalist()));
    out.put("finalist_week", e.getFinalistWeek());
    out.put("submitted_at", e.getSubmittedAt() != null ? e.getSubmittedAt() : e.getCreatedDate());
    return out;
  }

  /**
   * The winners recorded by the Results tab, once (and only while) they are
   * published. Calculated, submitted, approved or corrected-but-unpublished
   * results stay private: {@code published} is false and no winner is sent.
   */
  Map<String, Object> publishedResults(String challengeId, boolean isAdmin) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("published", false);
    out.put("winners", List.of());
    if (results == null || challengeId.isEmpty() || !publicChallenge(challengeId, isAdmin)) {
      return out;
    }
    var state = results.state(challengeId);
    if (!"published".equals(state.getStatus())) {
      return out;
    }
    out.put("published", true);
    out.put("published_at", state.getPublishedAt());
    out.put("result_version", state.getResultVersion());
    out.put("verification", badge(state));
    out.put("winners", winnerRows(state, false));
    return out;
  }

  /** The result's badge, from the one place that decides it. */
  private Map<String, Object> badge(com.fiftythree.challenges.results.ChallengeResultEntity state) {
    var status = verification == null
        ? com.fiftythree.challenges.results.ResultVerification.Status.NONE
        : verification.forPublished(state);
    return com.fiftythree.challenges.results.ResultVerificationService.publicView(status);
  }

  /**
   * Badges for up to 100 challenges, for winners shown outside a published
   * result (historical ones). Hidden and draft challenges answer "none", as
   * does any challenge whose result is still in progress.
   */
  Map<String, Object> verificationFor(Object rawIds, boolean isAdmin) {
    Map<String, Object> out = new LinkedHashMap<>();
    if (!(rawIds instanceof List<?> ids)) {
      return out;
    }
    for (Object o : ids.stream().limit(100).toList()) {
      String id = str(o);
      if (id.isEmpty() || out.containsKey(id)) continue;
      var status = verification != null && publicChallenge(id, isAdmin)
          ? verification.forAnyChallenge(id)
          : com.fiftythree.challenges.results.ResultVerification.Status.NONE;
      out.put(id, com.fiftythree.challenges.results.ResultVerificationService.publicView(status));
    }
    return out;
  }

  /** First places from every published result, newest publication first. */
  List<Map<String, Object>> champions(boolean isAdmin) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (results == null) {
      return out;
    }
    List<com.fiftythree.challenges.results.ChallengeResultEntity> states =
        new ArrayList<>(results.publishedStates());
    states.sort((a, b) -> {
      Instant x = a.getPublishedAt(), y = b.getPublishedAt();
      if (x == null || y == null) return x == null ? (y == null ? 0 : 1) : -1;
      return y.compareTo(x);
    });
    for (var state : states) {
      JsonNode c = catalog.get(state.getChallengeId()).orElse(null);
      if (c == null || !publicChallenge(state.getChallengeId(), isAdmin)) {
        continue;
      }
      Map<String, Object> challenge = new LinkedHashMap<>();
      challenge.put("id", state.getChallengeId());
      challenge.put("title", c.path("title").asText(""));
      challenge.put("theme", c.path("theme").asText(""));
      challenge.put("category", c.path("category").asText(""));
      Map<String, Object> badge = badge(state);
      for (Map<String, Object> w : winnerRows(state, true)) {
        w.put("challenge", challenge);
        w.put("verification", badge);
        w.put("published_at", state.getPublishedAt());
        out.add(w);
      }
    }
    return out;
  }

  private com.fiftythree.challenges.guardian.GuardianConsentService consent;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setGuardianConsentService(com.fiftythree.challenges.guardian.GuardianConsentService consent) {
    this.consent = consent;
  }

  /**
   * A winning entry as the public may see it, or null.
   *
   * <p>Winning puts a child's work in front of far more people than the
   * gallery does (vote page, Hall of Fame, homepage), so guardian approval of
   * the entry is not enough on its own: a minor's entry is shown only when the
   * guardian granted publication of the entry, and the first name only when
   * they also granted public display of the name. Without a consent service
   * (or a record) a minor's winning entry is withheld, never shown by default.
   */
  Map<String, Object> winnerEntry(EntryEntity e) {
    if (e == null || !publiclyListable(e)) {
      return null;
    }
    Map<String, Object> view = publicEntry(e);
    if (!Boolean.TRUE.equals(e.getIsMinor())) {
      return view;
    }
    var c = consent == null ? null : consent.forEntry(e);
    if (c == null || !"granted".equals(nz(c.getStatus()))
        || !Boolean.TRUE.equals(c.getScopesPublicationOfEntryMedia())) {
      return null;
    }
    if (!Boolean.TRUE.equals(c.getScopesPublicDisplayName())) {
      view.put("creator_name", "");
    }
    return view;
  }

  private boolean publicChallenge(String challengeId, boolean isAdmin) {
    if (!isAdmin && hidden != null && hidden.isHidden(challengeId)) {
      return false;
    }
    return catalog.get(challengeId)
        .filter(c -> isAdmin || !"draft".equals(c.path("status").asText(""))
            && !"deleted".equals(c.path("status").asText("")))
        .isPresent();
  }

  /**
   * One row per recorded winner, with the entry in its public shape. A winner
   * whose entry may not be shown publicly (a child's, without guardian
   * approval) keeps its place but carries no entry.
   */
  private List<Map<String, Object>> winnerRows(
      com.fiftythree.challenges.results.ChallengeResultEntity state, boolean firstPlaceOnly) {
    List<com.fiftythree.challenges.results.ChallengeWinnerEntity> rows =
        results.winnersFor(state.getChallengeId(), state.getResultVersion());
    Map<String, String> labels = new LinkedHashMap<>();
    for (JsonNode a : results.parse(state.getCalculation()).path("awards")) {
      labels.put(a.path("key").asText(), a.path("label").asText(""));
    }
    Map<String, Integer> perPlace = new LinkedHashMap<>();
    for (var w : rows) perPlace.merge(w.getAwardKey() + "#" + w.getPlace(), 1, Integer::sum);
    Map<String, EntryEntity> byId = new LinkedHashMap<>();
    for (EntryEntity e : entries.findByIdIn(rows.stream().map(w -> w.getEntryId()).toList())) {
      byId.put(e.getId(), e);
    }
    List<Map<String, Object>> out = new ArrayList<>();
    for (var w : rows) {
      int place = w.getPlace() == null ? 0 : w.getPlace();
      if (firstPlaceOnly && place != 1) {
        continue;
      }
      EntryEntity e = byId.get(w.getEntryId());
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("award_key", nz(w.getAwardKey()));
      m.put("award_label", labels.getOrDefault(nz(w.getAwardKey()), ""));
      m.put("place", place);
      m.put("joint", perPlace.getOrDefault(w.getAwardKey() + "#" + w.getPlace(), 1) > 1);
      m.put("score", w.getScore());
      m.put("entry", winnerEntry(e));
      out.add(m);
    }
    return out;
  }

  private static boolean publiclyListable(EntryEntity e) {
    if (isChild(e) && !"approved".equals(nz(e.getGuardianApprovalStatus()))) {
      return false;
    }
    return true;
  }

  private static boolean isChild(EntryEntity e) {
    return Boolean.TRUE.equals(e.getIsMinor())
        || CHILD_DIVISIONS.contains(nz(e.getDivision()).toLowerCase());
  }

  private ResponseEntity<?> create(Map<String, Object> request) {
    Object rawData = request.get("data");
    Map<String, Object> d = rawData instanceof Map<?, ?> map
        ? mapper.convertValue(map, new com.fasterxml.jackson.core.type.TypeReference<>() {})
        : Map.of();

    Map<String, Object> payload = new LinkedHashMap<>();
    String theme = firstNonBlank(str(d.get("theme")), str(d.get("title")));
    payload.put("theme", theme);
    payload.put("title", firstNonBlank(str(d.get("title")), str(d.get("theme"))));
    payload.put("description", firstNonBlank(str(d.get("brief")), str(d.get("description"))));
    payload.put("start_date", day(d.get("starts_at")));
    payload.put("end_date", day(d.get("submission_ends_at")));
    putIfPresent(payload, "voting_end_date", day(d.get("voting_ends_at")));
    putIfPresent(payload, "category", str(d.get("category")));
    putIfPresent(payload, "state", str(d.get("state")));
    putIfPresent(payload, "season", str(d.get("season")));
    payload.put("stage", firstNonBlank(str(d.get("stage")), "state"));
    String status = str(d.get("status"));
    payload.put("status", CHALLENGE_STATUSES.contains(status) ? status : "draft");
    putIfPresent(payload, "cover_image", str(d.get("cover_image")));
    if (d.get("divisions") instanceof List<?> divs && !divs.isEmpty()) {
      payload.put("age_divisions", divs);
    }
    payload.put("content_type",
        "host_managed".equals(str(d.get("content_type"))) ? "host_managed" : "admin_managed");

    if (blank(payload.get("theme")) || blank(payload.get("description"))
        || blank(payload.get("start_date")) || blank(payload.get("end_date"))) {
      return ResponseEntity.badRequest().body(Map.of(
          "error", "Title, brief, start date and submissions close date are required."));
    }

    try {
      JsonNode created = catalog.create(payload, caller.email(str(request.get("session_token"))));
      return ResponseEntity.ok(Map.of("challenge", created));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

  }

  private ResponseEntity<?> moderateOne(Map<String, Object> request) {
    String entryId = str(request.get("entry_id"));
    String status = str(request.get("status"));
    if (entryId.isEmpty() || !MODERATION_STATUSES.contains(status)) {
      return ResponseEntity.badRequest()
          .body(Map.of("error", "entry_id and a valid status are required"));
    }

    EntryEntity entry = entries.findById(entryId).orElse(null);
    if (entry == null) {
      return ResponseEntity.status(404).body(Map.of("error", "Entry no longer exists"));
    }
    String guard = guardianBlock(entry, status);
    if (guard != null) {
      return ResponseEntity.status(403).body(Map.of("error", guard));
    }

    apply(entry, status, Instant.now(), "single-" + System.currentTimeMillis());
    entries.save(entry);

    return ResponseEntity.ok(Map.of("ok", true, "entry", publicEntry(entry)));
  }

  /**
   * Deliberately NOT transactional. Each entry is saved on its own and the
   * per-entry outcome is reported back, so one failure does not discard the
   * moderation work already done — which is what the original did, and what the
   * admin UI expects when it renders the results list. Wrapping the loop in a
   * transaction would turn a partial success into a total rollback and make the
   * per-entry "ok" flags a lie.
   *
   * <p>(A @Transactional here would in any case have done nothing: this is
   * called from handle() in the same class, and self-invocation never passes
   * through the Spring proxy that applies it.)
   */
  private ResponseEntity<?> moderateMany(Map<String, Object> request) {
    List<?> raw = request.get("entry_ids") instanceof List<?> l ? l : List.of();
    List<String> ids = raw.stream().map(ChallengeEngineController::str)
        .filter(s -> !s.isEmpty()).toList();
    String status = str(request.get("status"));
    if (ids.isEmpty() || !MODERATION_STATUSES.contains(status)) {
      return ResponseEntity.badRequest()
          .body(Map.of("error", "entry_ids and a valid status are required"));
    }

    String batchId = "batch-" + System.currentTimeMillis();
    Instant moderatedAt = Instant.now();
    List<Map<String, Object>> results = new ArrayList<>();

    for (String entryId : ids) {
      EntryEntity entry = entries.findById(entryId).orElse(null);
      if (entry == null) {
        results.add(Map.of("entry_id", entryId, "ok", false, "error", "Entry no longer exists"));
        continue;
      }
      if (status.equals(nz(entry.getStatus()))) {
        results.add(Map.of("entry_id", entryId, "ok", false, "skipped", true,
            "error", "Already " + status));
        continue;
      }
      String guard = guardianBlock(entry, status);
      if (guard != null) {
        results.add(Map.of("entry_id", entryId, "ok", false, "error", guard));
        continue;
      }
      apply(entry, status, moderatedAt, batchId);
      entries.save(entry);
      results.add(Map.of("entry_id", entryId, "ok", true, "status", status));
    }

    long succeeded = results.stream().filter(r -> Boolean.TRUE.equals(r.get("ok"))).count();
    return ResponseEntity.ok(Map.of(
        "ok", true,
        "results", results,
        "succeeded", succeeded,
        "failed", results.size() - succeeded));
  }

  /**
   * The reason this entry may not be approved, or null when it may.
   *
   * <p>A child's entry cannot be published before a guardian has approved it.
   * This is the one rule here with a consequence beyond the product, so it is
   * checked on both the single and batch paths rather than trusted to the
   * caller.
   */
  private static String guardianBlock(EntryEntity entry, String status) {
    if (!"approved".equals(status)) {
      return null;
    }
    if (isChild(entry) && !"approved".equals(nz(entry.getGuardianApprovalStatus()))) {
      return "Cannot approve a children/teens or minor entry until "
          + "guardian_approval_status is approved.";
    }
    return null;
  }

  private static void apply(EntryEntity entry, String status, Instant at, String batchId) {
    entry.setStatus(status);
    entry.setModeratedAt(at);
    entry.setModerationBatchId(batchId);
  }

  private static void putIfPresent(Map<String, Object> map, String key, String value) {
    if (value != null && !value.isEmpty()) {
      map.put(key, value);
    }
  }

  /** ISO timestamp to a plain date, matching the upstream payload format. */
  private static String day(Object v) {
    String s = str(v);
    return s.length() >= 10 ? s.substring(0, 10) : "";
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return "";
  }

  private static boolean blank(Object v) {
    return v == null || String.valueOf(v).isBlank();
  }

  private static String nz(String v) {
    return v == null ? "" : v;
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }

  private com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setLifecycle(com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle) {
    this.lifecycle = lifecycle;
  }

  /** Adds where the challenge is in its life (one resolver for every page). */
  private void withLifecycle(JsonNode c) {
    if (lifecycle != null && c instanceof com.fasterxml.jackson.databind.node.ObjectNode o) {
      try {
        o.set("lifecycle", new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(lifecycle.resolve(o)));
      } catch (Exception e) {
        // A page without the lifecycle falls back to the dates; never fail the read.
      }
    }
  }
}
