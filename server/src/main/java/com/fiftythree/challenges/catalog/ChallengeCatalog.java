package com.fiftythree.challenges.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.entity.ChallengeRepository;
import com.fiftythree.challenges.hidden.HiddenChallenges;
import com.fiftythree.challenges.vote.VoteRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The site's own challenge catalogue: the system of record for challenges,
 * replacing the parent Base44 platform.
 *
 * <p>Challenges are rows in {@code challenge} (always {@code source='native'},
 * so the existing native entry, vote and moderation paths serve every one of
 * them) plus a JSON settings document in {@code challenge_settings}.
 *
 * <p>Every challenge is returned in the shape the parent platform used
 * (start_date, end_date, voting_end_date, description, age_divisions,
 * entry_fee, judge_weight ...) together with the native fields (starts_at,
 * submission_ends_at, voting_ends_at, brief, lifecycle_status), so both the
 * admin screens and the public pages read it unchanged.
 *
 * <p>Status. An admin-managed challenge ({@code managed_by = "admin"}) has the
 * status an admin chose, and its lifecycle_status mirrors it. Any other
 * challenge (a host proposal) follows its lifecycle gates, and its status is
 * derived from lifecycle_status.
 */
@Service
public class ChallengeCatalog {

  private static final Logger log = LoggerFactory.getLogger(ChallengeCatalog.class);

  public static final List<String> STATUSES =
      List.of("draft", "active", "voting", "completed", "archived");
  /** Statuses a visitor may see. */
  public static final Set<String> PUBLIC_STATUSES = Set.of("active", "voting", "completed");
  public static final List<String> STAGES = List.of("state", "national", "grand_final");
  public static final List<String> STATES =
      List.of("NSW", "VIC", "QLD", "WA", "SA", "TAS", "ACT", "NT");
  public static final List<String> DIVISIONS = List.of("children", "teens", "adults", "ndis");
  public static final List<Map<String, String>> ENTRY_TYPES = List.of(
      Map.of("value", "image", "label", "Image"),
      Map.of("value", "video", "label", "Video"),
      Map.of("value", "audio", "label", "Audio"),
      Map.of("value", "document", "label", "Document"),
      Map.of("value", "text", "label", "Written Text"),
      Map.of("value", "link", "label", "External Link"));

  /** Settings kept in challenge_settings, with their defaults. */
  private static final Map<String, Object> SETTING_DEFAULTS = defaults();

  /** Fields stored in challenge columns; never copied into the settings document. */
  private static final Set<String> COLUMN_FIELDS = Set.of(
      "id", "title", "theme", "description", "brief", "category", "category_id", "state",
      "season", "stage", "status", "round_stage", "start_date", "end_date", "voting_end_date",
      "voting_start_date", "voting_starts_at",
      "starts_at", "submission_ends_at", "voting_ends_at", "cover_image", "content_type",
      "age_divisions", "divisions", "niche_tags", "lifecycle_status", "source", "upstream_id",
      "host_organisation_id", "parent_challenge_id", "created_date", "updated_date",
      "created_by", "created_by_id", "is_sample",
      // computed on every read
      "submission_count", "pending_count", "total_votes", "judge_count", "judges_accepted",
      "season_archived", "is_native",
      // request plumbing
      "actingEmail", "acting_email", "acting_for", "session_token", "challenge",
      // competition rules: validated and locked separately (see applyRules)
      "results_rules", "rules_locked", "rules_version", "results_rules_text");

  private final ChallengeRepository challenges;
  private final ChallengeSettingsRepository settings;
  private final VoteRepository votes;
  private final ObjectMapper mapper;
  private HiddenChallenges hidden;

  public ChallengeCatalog(ChallengeRepository challenges, ChallengeSettingsRepository settings,
      VoteRepository votes, ObjectMapper mapper) {
    this.challenges = challenges;
    this.settings = settings;
    this.votes = votes;
    this.mapper = mapper;
  }

  @Autowired(required = false)
  public void setHidden(HiddenChallenges hidden) {
    this.hidden = hidden;
  }

  // ───────────────────────────────── reads ─────────────────────────────────

  /**
   * Challenges matching the filters, newest first unless {@code sort} says
   * otherwise. Filters: id, status, stage, season, state, category, search,
   * sort, limit. Without {@code includeInactive} only public challenges that
   * are not hidden on this site are returned.
   */
  public List<ObjectNode> list(Map<String, String> params, boolean includeInactive) {
    Map<String, String> p = params == null ? Map.of() : params;
    List<ChallengeEntity> rows;
    String id = p.getOrDefault("id", "").trim();
    if (!id.isEmpty()) {
      rows = challenges.findById(id).map(List::of).orElse(List.of());
    } else {
      rows = challenges.findAll();
    }
    rows = rows.stream().filter(c -> !Boolean.TRUE.equals(c.getIsSample())).toList();

    List<ObjectNode> out = toJson(rows);
    String status = lower(p.get("status"));
    String stage = lower(p.get("stage"));
    String season = p.getOrDefault("season", "").trim();
    String state = p.getOrDefault("state", "").trim();
    String category = lower(p.get("category")).replace('_', '-');
    String search = lower(p.get("search"));
    out.removeIf(c -> {
      String s = c.path("status").asText("");
      if ("deleted".equals(s) && !"deleted".equals(status)) return true;
      if (!includeInactive && !isPublic(c)) return true;
      if (!status.isEmpty() && !status.equals(s)) return true;
      if (!stage.isEmpty() && !stage.equals(lower(c.path("stage").asText("")))) return true;
      if (!season.isEmpty() && !season.equalsIgnoreCase(c.path("season").asText(""))) return true;
      if (!state.isEmpty() && !state.equalsIgnoreCase(c.path("state").asText(""))) return true;
      if (!category.isEmpty()
          && !category.equals(lower(c.path("category").asText("")).replace('_', '-'))) return true;
      if (!search.isEmpty()) {
        String hay = lower(c.path("title").asText("") + " " + c.path("theme").asText("")
            + " " + c.path("description").asText(""));
        if (!hay.contains(search)) return true;
      }
      return false;
    });
    out.sort(comparator(p.getOrDefault("sort", "-created_date")));
    int limit = parseInt(p.get("limit"), 0);
    if (limit > 0 && out.size() > limit) {
      out = new ArrayList<>(out.subList(0, limit));
    }
    return out;
  }

  /** One challenge, whatever its status. */
  public Optional<ObjectNode> get(String id) {
    if (id == null || id.isBlank()) return Optional.empty();
    return challenges.findById(id.trim()).map(c -> toJson(List.of(c)).get(0));
  }

  /** Whether a visitor may see this challenge. */
  public boolean isPublic(JsonNode c) {
    if (c == null || c.isMissingNode() || c.isNull()) return false;
    return PUBLIC_STATUSES.contains(c.path("status").asText(""))
        && (hidden == null || !hidden.isHidden(c.path("id").asText("")));
  }

  /** {id, title} of every open challenge, for pickers. */
  public List<Map<String, String>> active(int limit) {
    List<Map<String, String>> out = new ArrayList<>();
    for (ObjectNode c : list(Map.of("status", "active", "limit", String.valueOf(limit)), true)) {
      String title = c.path("title").asText("");
      out.add(Map.of("id", c.path("id").asText(""),
          "title", title.isBlank() ? c.path("id").asText("") : title));
    }
    return out;
  }

  /** Distinct seasons, for filters. */
  public List<String> seasons() {
    return challenges.findAll().stream()
        .map(ChallengeEntity::getSeason)
        .filter(s -> s != null && !s.isBlank())
        .distinct().sorted().toList();
  }

  /** Whether an admin, not the lifecycle gates, sets this challenge's status. */
  public boolean isAdminManaged(String challengeId) {
    return settings.findById(challengeId)
        .map(s -> "admin".equals(readSettings(s).path("managed_by").asText("")))
        .orElse(false);
  }

  // ───────────────────────────────── writes ────────────────────────────────

  /** Creates an admin-managed challenge. Throws IllegalArgumentException on bad input. */
  @Transactional
  public ObjectNode create(Map<String, Object> d, String actor) {
    ChallengeEntity c = new ChallengeEntity();
    Instant now = Instant.now();
    c.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    c.setSource("native");
    c.setUpstreamId("");
    c.setIsSample(false);
    c.setCreatedDate(now);
    c.setCreatedById(actor);
    c.setStatus("draft");
    c.setLifecycleStatus("draft");
    c.setStage("state");
    c.setContentType("admin_managed");
    c.setDivisions("[]");
    ObjectNode s = mapper.createObjectNode();
    s.put("managed_by", "admin");
    apply(c, s, d, true);
    require(c);
    requireVoting(c, s);
    c.setUpdatedDate(now);
    challenges.save(c);
    lockRulesIfPublished(c, s, actor);
    saveSettings(c.getId(), s, actor);
    log.info("Challenge {} '{}' created by {}", c.getId(), c.getTitle(), actor);
    return get(c.getId()).orElseThrow();
  }

  /**
   * Copies a challenge from the old parent platform, keeping its id so that
   * everything keyed by it (viral challenges, page media, hidden list,
   * entries, votes) still finds it. Lenient: old test challenges may lack
   * dates. Returns false when a challenge with that id already exists.
   */
  @Transactional
  public boolean importChallenge(String id, Map<String, Object> d, String actor) {
    if (id == null || id.isBlank() || id.length() > 24 || challenges.existsById(id)) {
      return false;
    }
    ChallengeEntity c = new ChallengeEntity();
    Instant now = Instant.now();
    c.setId(id);
    c.setSource("native");
    c.setUpstreamId(id);
    c.setIsSample(false);
    Instant created = null;
    try {
      created = instant(d.get("created_date"));
    } catch (IllegalArgumentException ignored) {
      // keep now
    }
    c.setCreatedDate(created == null ? now : created);
    c.setCreatedById(actor);
    c.setStage("state");
    c.setContentType("admin_managed");
    c.setDivisions("[]");
    ObjectNode s = mapper.createObjectNode();
    s.put("managed_by", "admin");
    s.put("imported_from", "base44");
    Map<String, Object> clean = new LinkedHashMap<>(d);
    for (String k : List.of("start_date", "end_date", "voting_end_date",
        "starts_at", "submission_ends_at", "voting_ends_at")) {
      try {
        instant(clean.get(k));
      } catch (IllegalArgumentException e) {
        clean.remove(k);
      }
    }
    String status = lower(str(clean.get("status")));
    if (!STATUSES.contains(status) && !"deleted".equals(status)) {
      clean.put("status", "draft");
    }
    apply(c, s, clean, true);
    if (nz(c.getTitle()).isBlank()) c.setTitle("Untitled challenge");
    if (nz(c.getTheme()).isBlank()) c.setTheme(c.getTitle());
    if (nz(c.getBrief()).isBlank()) c.setBrief(c.getTitle());
    if (nz(c.getCategory()).isBlank()) c.setCategory("open-experimental");
    c.setUpdatedDate(now);
    challenges.save(c);
    saveSettings(c.getId(), s, actor);
    return true;
  }

  /** Updates only the fields given. Returns empty when the challenge does not exist. */
  @Transactional
  public Optional<ObjectNode> update(String id, Map<String, Object> d, String actor) {
    ChallengeEntity c = id == null ? null : challenges.findById(id.trim()).orElse(null);
    if (c == null) return Optional.empty();
    ObjectNode s = settings.findById(c.getId()).map(this::readSettings)
        .orElseGet(mapper::createObjectNode);
    // Judging weights lock once a challenge has left Draft.
    if (!"draft".equals(statusOf(c, s))) {
      for (String k : List.of("judge_weight", "public_weight")) {
        double current = s.path(k).asDouble(((Number) SETTING_DEFAULTS.get(k)).doubleValue());
        if (d.containsKey(k) && Math.abs(toDouble(d.get(k)) - current) > 1e-9) {
          throw new IllegalArgumentException(
              "Judging weights can only be changed while the challenge is a Draft.");
        }
      }
    }
    apply(c, s, d, false);
    require(c);
    requireVoting(c, s);
    c.setUpdatedDate(Instant.now());
    challenges.save(c);
    lockRulesIfPublished(c, s, actor);
    saveSettings(c.getId(), s, actor);
    log.info("Challenge {} updated by {}: {}", c.getId(), actor, d.keySet());
    return get(c.getId());
  }

  private com.fiftythree.challenges.results.RulesVersionRepository rulesVersions;

  @Autowired(required = false)
  public void setRulesVersions(com.fiftythree.challenges.results.RulesVersionRepository rulesVersions) {
    this.rulesVersions = rulesVersions;
  }

  /**
   * Once a challenge leaves Draft its competition rules are fixed: version 1
   * is recorded and further edits are refused (only {@link #amendRules}).
   */
  private void lockRulesIfPublished(ChallengeEntity c, ObjectNode s, String actor) {
    if ("draft".equals(statusOf(c, s)) || s.path("rules_locked").asBoolean(false)) return;
    com.fiftythree.challenges.results.CompetitionRules rules;
    try {
      rules = com.fiftythree.challenges.results.CompetitionRules.from(s.path("results_rules"));
    } catch (IllegalArgumentException bad) {
      rules = com.fiftythree.challenges.results.CompetitionRules.defaults(1);
    }
    ObjectNode json = rules.toJson(mapper);
    s.set("results_rules", json);
    s.put("rules_locked", true);
    s.put("rules_version", 1);
    if (rulesVersions != null) {
      var v = new com.fiftythree.challenges.results.RulesVersionEntity();
      v.setChallengeId(c.getId());
      v.setVersion(1);
      v.setContent(json.toString());
      v.setReason("Locked when the challenge was published");
      v.setCreatedBy(actor);
      v.setCreatedDate(Instant.now());
      rulesVersions.save(v);
    }
    log.info("Competition rules of {} locked at version 1", c.getId());
  }

  /**
   * Stores one operational setting (stage gates, influence values …) without
   * touching the challenge's other fields. Not for the competition rules.
   */
  @Transactional
  public void updateSetting(String challengeId, String key, JsonNode value, String actor) {
    if (COLUMN_FIELDS.contains(key) || "managed_by".equals(key)) {
      throw new IllegalArgumentException("Not a setting: " + key);
    }
    ChallengeEntity c = challenges.findById(challengeId)
        .orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    ObjectNode s = settings.findById(c.getId()).map(this::readSettings).orElseGet(mapper::createObjectNode);
    s.set(key, value);
    saveSettings(c.getId(), s, actor);
  }

  /** Sets the competition rules of a challenge not yet published (e.g. from a host's application). */
  @Transactional
  public void setRules(String challengeId, JsonNode rules, String actor) {
    ChallengeEntity c = challenges.findById(challengeId)
        .orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    ObjectNode s = settings.findById(c.getId()).map(this::readSettings).orElseGet(mapper::createObjectNode);
    if (s.path("rules_locked").asBoolean(false)) {
      throw new IllegalArgumentException("The competition rules are locked.");
    }
    s.set("results_rules", com.fiftythree.challenges.results.CompetitionRules.from(rules).toJson(mapper));
    saveSettings(c.getId(), s, actor);
  }

  /** An authorised amendment to locked rules: the next version, with its reason. */
  @Transactional
  public int amendRules(String challengeId, ObjectNode rules, String reason, String actor) {
    ChallengeEntity c = challenges.findById(challengeId)
        .orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    ObjectNode s = settings.findById(c.getId()).map(this::readSettings).orElseGet(mapper::createObjectNode);
    if (!s.path("rules_locked").asBoolean(false)) {
      throw new IllegalArgumentException("The rules are not locked yet; edit the challenge instead.");
    }
    int version = s.path("rules_version").asInt(1) + 1;
    s.set("results_rules", rules);
    s.put("rules_version", version);
    if (rulesVersions != null) {
      var v = new com.fiftythree.challenges.results.RulesVersionEntity();
      v.setChallengeId(c.getId());
      v.setVersion(version);
      v.setContent(rules.toString());
      v.setReason(reason);
      v.setCreatedBy(actor);
      v.setCreatedDate(Instant.now());
      rulesVersions.save(v);
    }
    saveSettings(c.getId(), s, actor);
    return version;
  }

  /**
   * Deletes a challenge that has no entries. One with entries is refused:
   * archive it instead, so the entries and votes keep their challenge.
   */
  @Transactional
  public void delete(String id) {
    ChallengeEntity c = id == null ? null : challenges.findById(id.trim()).orElse(null);
    if (c == null) throw new IllegalArgumentException("Challenge not found.");
    long entries = settings.entryCounts(List.of(c.getId())).stream()
        .mapToLong(r -> ((Number) r[1]).longValue()).sum();
    if (entries > 0) {
      throw new IllegalArgumentException(
          "This challenge has " + entries + " entries. Archive it instead of deleting it.");
    }
    settings.deleteById(c.getId());
    challenges.delete(c);
    log.info("Challenge {} '{}' deleted", c.getId(), c.getTitle());
  }

  // ─────────────────────────────── mapping ─────────────────────────────────

  private void apply(ChallengeEntity c, ObjectNode s, Map<String, Object> d, boolean creating) {
    if (has(d, "title") || has(d, "theme")) {
      String title = firstNonBlank(str(d.get("title")), str(d.get("theme")), nz(c.getTitle()));
      String theme = firstNonBlank(str(d.get("theme")), str(d.get("title")), nz(c.getTheme()));
      c.setTitle(cap(title, 255));
      c.setTheme(cap(theme, 255));
    }
    if (has(d, "description") || has(d, "brief")) {
      c.setBrief(firstNonBlank(str(d.get("description")), str(d.get("brief"))));
    }
    if (has(d, "category")) c.setCategory(cap(str(d.get("category")).replace('_', '-'), 64));
    if (has(d, "category_id")) c.setCategoryId(cap(str(d.get("category_id")), 255));
    if (has(d, "state")) c.setState(cap(str(d.get("state")), 255));
    if (has(d, "season")) c.setSeason(cap(str(d.get("season")), 255));
    if (has(d, "stage")) c.setStage(cap(firstNonBlank(str(d.get("stage")), "state"), 64));
    if (has(d, "cover_image")) c.setCoverImage(cap(str(d.get("cover_image")), 1024));
    if (has(d, "content_type")) {
      c.setContentType("host_managed".equals(str(d.get("content_type")))
          ? "host_managed" : "admin_managed");
    }
    if (has(d, "start_date") || has(d, "starts_at")) {
      c.setStartsAt(instant(d.containsKey("start_date") ? d.get("start_date") : d.get("starts_at")));
    }
    if (has(d, "end_date") || has(d, "submission_ends_at")) {
      c.setSubmissionEndsAt(instant(d.containsKey("end_date")
          ? d.get("end_date") : d.get("submission_ends_at")));
    }
    if (d.containsKey("voting_end_date") || d.containsKey("voting_ends_at")) {
      c.setVotingEndsAt(instant(d.containsKey("voting_end_date")
          ? d.get("voting_end_date") : d.get("voting_ends_at")));
    }
    if (d.containsKey("voting_start_date") || d.containsKey("voting_starts_at")) {
      // Kept in the settings document; blank means "when the challenge starts".
      Instant vs = instant(d.containsKey("voting_start_date")
          ? d.get("voting_start_date") : d.get("voting_starts_at"));
      if (vs == null) {
        s.remove("voting_starts_at");
      } else {
        s.put("voting_starts_at", vs.toString());
      }
    }
    if (d.containsKey("age_divisions") || d.containsKey("divisions")) {
      Object v = d.containsKey("age_divisions") ? d.get("age_divisions") : d.get("divisions");
      c.setDivisions(writeJson(v instanceof List<?> ? v : List.of()));
    }
    if (d.containsKey("results_rules")) {
      if (s.path("rules_locked").asBoolean(false)) {
        throw new IllegalArgumentException("The competition rules are locked (version "
            + s.path("rules_version").asInt(1) + ") because the challenge has been published. "
            + "An amendment needs a stated reason (Results > Amend rules).");
      }
      JsonNode rules = mapper.valueToTree(d.get("results_rules"));
      s.set("results_rules", com.fiftythree.challenges.results.CompetitionRules.from(rules).toJson(mapper));
    }
    if (has(d, "status")) {
      String status = lower(str(d.get("status")));
      if (!STATUSES.contains(status) && !"deleted".equals(status)) {
        throw new IllegalArgumentException("Unknown status: " + status);
      }
      // An admin choosing a status takes it over from the lifecycle gates.
      s.put("managed_by", "admin");
      c.setStatus(status);
      c.setLifecycleStatus(lifecycleFor(status));
    } else if (creating) {
      c.setStatus("draft");
      c.setLifecycleStatus("draft");
    }
    for (Map.Entry<String, Object> e : d.entrySet()) {
      if (COLUMN_FIELDS.contains(e.getKey()) || "managed_by".equals(e.getKey())) continue;
      s.set(e.getKey(), mapper.valueToTree(e.getValue()));
    }
  }

  private static void require(ChallengeEntity c) {
    if (nz(c.getTitle()).isBlank() || nz(c.getBrief()).isBlank()
        || c.getStartsAt() == null || c.getSubmissionEndsAt() == null) {
      throw new IllegalArgumentException(
          "Title, description, start date and submissions close date are required.");
    }
    if (c.getSubmissionEndsAt().isBefore(c.getStartsAt())) {
      throw new IllegalArgumentException("Submissions must close after the challenge starts.");
    }
    if (c.getVotingEndsAt() != null && c.getVotingEndsAt().isBefore(c.getSubmissionEndsAt())) {
      throw new IllegalArgumentException("Voting must end after submissions close.");
    }
    if (nz(c.getCategory()).isBlank()) c.setCategory("open-experimental");
  }

  /** Voting may not open before the challenge starts, nor after it closes. */
  private static void requireVoting(ChallengeEntity c, JsonNode s) {
    Instant vs = votingStart(c, s);
    if (vs == null) return;
    if (c.getStartsAt() != null && vs.isBefore(c.getStartsAt())) {
      throw new IllegalArgumentException("Voting cannot open before the challenge starts.");
    }
    if (c.getVotingEndsAt() != null && !vs.isBefore(c.getVotingEndsAt())) {
      throw new IllegalArgumentException("Voting must open before it closes.");
    }
  }

  /** When voting opens: the date an admin set, else when the challenge starts. */
  private static Instant votingStart(ChallengeEntity c, JsonNode s) {
    String set = s.path("voting_starts_at").asText("");
    if (!set.isEmpty()) {
      try {
        return Instant.parse(set);
      } catch (Exception ignored) {
        // fall back to the start
      }
    }
    return c.getStartsAt();
  }

  /**
   * Why a vote on this challenge would be refused right now, or null when
   * voting is open: the challenge must be open or in voting, and the time
   * must be between when voting opens and when it closes.
   */
  public String votingClosedReason(String challengeId) {
    ChallengeEntity c = challengeId == null ? null : challenges.findById(challengeId.trim()).orElse(null);
    if (c == null) return "This challenge could not be found.";
    JsonNode s = settings.findById(c.getId()).map(this::readSettings)
        .orElseGet(mapper::createObjectNode);
    String status = statusOf(c, s);
    if (!"active".equals(status) && !"voting".equals(status)) {
      return "Voting on this challenge is not open.";
    }
    Instant now = Instant.now();
    Instant vs = votingStart(c, s);
    if (vs != null && now.isBefore(vs)) {
      return "Voting on this challenge has not opened yet.";
    }
    if (c.getVotingEndsAt() != null && !now.isBefore(c.getVotingEndsAt())) {
      return "Voting on this challenge has closed.";
    }
    return null;
  }

  private List<ObjectNode> toJson(List<ChallengeEntity> rows) {
    if (rows.isEmpty()) return new ArrayList<>();
    List<String> ids = rows.stream().map(ChallengeEntity::getId).toList();
    Map<String, ObjectNode> sets = new HashMap<>();
    settings.findAllById(ids).forEach(s -> sets.put(s.getChallengeId(), readSettings(s)));
    Map<String, long[]> counts = new HashMap<>();
    for (Object[] r : settings.entryCounts(ids)) {
      counts.put((String) r[0], new long[] {num(r[1]), num(r[2])});
    }
    Map<String, Long> totals = new HashMap<>();
    for (Object[] r : votes.totalsByChallenge(ids)) {
      totals.put((String) r[0], num(r[1]));
    }
    List<ObjectNode> out = new ArrayList<>();
    for (ChallengeEntity c : rows) {
      ObjectNode s = sets.getOrDefault(c.getId(), mapper.createObjectNode());
      ObjectNode o = mapper.createObjectNode();
      SETTING_DEFAULTS.forEach((k, v) -> o.set(k, mapper.valueToTree(v)));
      s.fields().forEachRemaining(e -> o.set(e.getKey(), e.getValue()));
      String status = statusOf(c, s);
      o.put("id", c.getId());
      o.put("title", nz(c.getTitle()));
      o.put("theme", firstNonBlank(nz(c.getTheme()), nz(c.getTitle())));
      o.put("description", nz(c.getBrief()));
      o.put("brief", nz(c.getBrief()));
      o.put("category", nz(c.getCategory()));
      o.put("category_id", nz(c.getCategoryId()));
      o.put("state", nz(c.getState()));
      o.put("season", nz(c.getSeason()));
      o.put("stage", firstNonBlank(nz(c.getStage()), "state"));
      o.put("status", status);
      o.put("round_stage", status);
      // An admin-managed challenge reports the stage its status stands for,
      // whatever a gate evaluation may have written to the column.
      o.put("lifecycle_status", "admin".equals(s.path("managed_by").asText(""))
          ? lifecycleFor(status) : nz(c.getLifecycleStatus()));
      o.put("start_date", iso(c.getStartsAt()));
      o.put("end_date", iso(c.getSubmissionEndsAt()));
      o.put("voting_end_date", iso(c.getVotingEndsAt()));
      o.put("starts_at", iso(c.getStartsAt()));
      o.put("submission_ends_at", iso(c.getSubmissionEndsAt()));
      o.put("voting_ends_at", iso(c.getVotingEndsAt()));
      String votingStart = iso(votingStart(c, s));
      o.put("voting_start_date", votingStart);
      o.put("voting_starts_at", votingStart);
      o.put("cover_image", nz(c.getCoverImage()));
      o.put("content_type", firstNonBlank(nz(c.getContentType()), "admin_managed"));
      JsonNode divs = readJson(c.getDivisions());
      o.set("age_divisions", divs.isArray() ? divs : mapper.createArrayNode());
      o.set("divisions", divs.isArray() ? divs : mapper.createArrayNode());
      o.put("host_organisation_id", nz(c.getHostOrganisationId()));
      o.put("source", "native");
      o.put("created_date", iso(c.getCreatedDate()));
      o.put("updated_date", iso(c.getUpdatedDate()));
      o.put("created_by", nz(c.getCreatedById()));
      long[] n = counts.getOrDefault(c.getId(), new long[] {0, 0});
      o.put("submission_count", n[0]);
      o.put("pending_count", n[1]);
      o.put("total_votes", totals.getOrDefault(c.getId(), 0L));
      o.put("judge_count", 0);
      o.put("judges_accepted", 0);
      o.remove("managed_by");
      com.fiftythree.challenges.results.CompetitionRules rules;
      try {
        rules = com.fiftythree.challenges.results.CompetitionRules.from(s.path("results_rules"));
      } catch (IllegalArgumentException bad) {
        rules = com.fiftythree.challenges.results.CompetitionRules.defaults(1);
      }
      o.set("results_rules", rules.toJson(mapper));
      o.set("results_rules_text", mapper.valueToTree(rules.describe()));
      o.put("rules_locked", s.path("rules_locked").asBoolean(false));
      o.put("rules_version", s.path("rules_version").asInt(0));
      out.add(o);
    }
    return out;
  }

  /** The status shown for a challenge (see the class comment). */
  private static String statusOf(ChallengeEntity c, JsonNode s) {
    if ("admin".equals(s.path("managed_by").asText(""))) {
      return firstNonBlank(nz(c.getStatus()), "draft");
    }
    return switch (nz(c.getLifecycleStatus())) {
      case "published", "entry_open" -> "active";
      case "voting_open" -> "voting";
      case "closed", "judging", "results_published", "completed" -> "completed";
      case "archived" -> "archived";
      case "draft", "in_review", "" -> "draft";
      default -> firstNonBlank(nz(c.getStatus()), "draft");
    };
  }

  /** The lifecycle stage an admin-chosen status stands for. */
  static String lifecycleFor(String status) {
    return switch (status) {
      case "active" -> "entry_open";
      case "voting" -> "voting_open";
      case "completed" -> "closed";
      case "archived", "deleted" -> "archived";
      default -> "draft";
    };
  }

  private static Comparator<ObjectNode> comparator(String sort) {
    String s = sort == null || sort.isBlank() ? "-created_date" : sort.trim();
    boolean desc = s.startsWith("-");
    String field = desc ? s.substring(1) : s;
    Comparator<ObjectNode> cmp;
    if (Set.of("submission_count", "total_votes", "entry_fee", "pending_count").contains(field)) {
      cmp = Comparator.comparingDouble(o -> o.path(field).asDouble(0));
    } else {
      Function<ObjectNode, String> key = o -> lower(o.path(field).asText(""));
      cmp = Comparator.comparing(key);
    }
    cmp = desc ? cmp.reversed() : cmp;
    return cmp.thenComparing(o -> o.path("id").asText(""));
  }

  private void saveSettings(String id, ObjectNode s, String actor) {
    ChallengeSettingsEntity e = settings.findById(id).orElseGet(ChallengeSettingsEntity::new);
    e.setChallengeId(id);
    e.setContent(s.toString());
    e.setUpdatedBy(actor);
    e.setUpdatedDate(Instant.now());
    settings.save(e);
  }

  private ObjectNode readSettings(ChallengeSettingsEntity e) {
    JsonNode n = readJson(e.getContent());
    return n instanceof ObjectNode o ? o : mapper.createObjectNode();
  }

  private JsonNode readJson(String raw) {
    if (raw == null || raw.isBlank()) return mapper.createArrayNode();
    try {
      return mapper.readTree(raw);
    } catch (Exception e) {
      return mapper.createArrayNode();
    }
  }

  private String writeJson(Object v) {
    try {
      return mapper.writeValueAsString(v);
    } catch (Exception e) {
      return "[]";
    }
  }

  private static Map<String, Object> defaults() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("entry_fee", 0);
    m.put("accepted_entry_types", List.of());
    m.put("judge_weight", 70);
    m.put("public_weight", 30);
    m.put("judges_required", 3);
    m.put("capacity_limit", 0);
    m.put("intro", Map.of());
    m.put("is_featured", false);
    // Optional video cover; cover_image holds its poster frame.
    m.put("cover_video", "");
    return m;
  }

  /** ISO instant or a plain YYYY-MM-DD day (taken as midnight UTC); blank is null. */
  static Instant instant(Object v) {
    String s = str(v);
    if (s.isEmpty()) return null;
    try {
      if (s.length() == 10) return LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant();
      if (!s.endsWith("Z") && !s.matches(".*[+-]\\d\\d:\\d\\d$")) s = s + "Z";
      return Instant.parse(s);
    } catch (Exception e) {
      throw new IllegalArgumentException("Not a valid date: " + v);
    }
  }

  private static String iso(Instant i) {
    return i == null ? null : i.toString();
  }

  private static boolean has(Map<String, Object> d, String k) {
    return d.containsKey(k) && d.get(k) != null;
  }

  private static long num(Object o) {
    return o instanceof Number n ? n.longValue() : 0;
  }

  private static double toDouble(Object o) {
    try {
      return o instanceof Number n ? n.doubleValue() : Double.parseDouble(str(o));
    } catch (NumberFormatException e) {
      return Double.NaN;
    }
  }

  private static int parseInt(String s, int dflt) {
    try {
      return s == null ? dflt : Integer.parseInt(s.trim());
    } catch (NumberFormatException e) {
      return dflt;
    }
  }

  static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }

  private static String lower(String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }

  private static String cap(String s, int max) {
    return s.length() > max ? s.substring(0, max) : s;
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) return v;
    }
    return "";
  }

  /** Reference lists for the admin challenge form. */
  public Map<String, Object> reference(List<Map<String, Object>> categories) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("categories", categories);
    out.put("statuses", STATUSES);
    out.put("pipeline_stages", STAGES);
    out.put("states", STATES);
    out.put("age_divisions", DIVISIONS);
    out.put("entry_types", ENTRY_TYPES);
    out.put("seasons", seasons());
    return out;
  }
}
