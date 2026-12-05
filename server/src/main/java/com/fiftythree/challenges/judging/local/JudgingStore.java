package com.fiftythree.challenges.judging.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.admin.JudgeRepo;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.entity.CompetitionAssignmentRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.JudgeProfileEntity;
import com.fiftythree.challenges.entity.JudgingPanelEntity;
import com.fiftythree.challenges.entity.JudgingPanelRepository;
import com.fiftythree.challenges.entity.ScoreEntity;
import com.fiftythree.challenges.entity.ScoreRepository;
import com.fiftythree.challenges.vote.VoteRepository;
import java.time.Instant;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Judging on this site's own tables (migration/REMOVE-BASE44.md, Phase 4).
 *
 * <ul>
 *   <li><b>Register</b>: {@code judge_profile}. Status {@code active} /
 *       {@code inactive} for judges; {@code applicant}, {@code in_review},
 *       {@code contacted}, {@code rejected} for applications. Disciplines are
 *       {@code approved_categories}; level, bio and the rest live in
 *       {@code judging_extra} (kind {@code judge}).
 *   <li><b>Invitations</b>: {@code competition_assignment}, one per judge per
 *       challenge; status pending → accepted / declined, or cancelled.
 *   <li><b>Scores</b>: {@code score} rows on one {@code judging_panel} per
 *       challenge (the "round"), four criteria 0–25 each, total out of 100.
 *   <li><b>Results</b> are calculated by
 *       {@link com.fiftythree.challenges.results.ResultsEngine} from this data.
 * </ul>
 */
@Service
public class JudgingStore {

  private static final Logger log = LoggerFactory.getLogger(JudgingStore.class);

  public static final List<String> CRITERIA = List.of(
      "originality_creativity", "technical_skill", "emotional_impact", "theme_interpretation");
  public static final List<Map<String, String>> RUBRIC = List.of(
      Map.of("key", "originality_creativity", "label", "Originality & creativity",
          "description", "How fresh and imaginative the idea and its execution are."),
      Map.of("key", "technical_skill", "label", "Technical skill",
          "description", "Craft and control of the medium."),
      Map.of("key", "emotional_impact", "label", "Emotional impact",
          "description", "How strongly the work connects with its audience."),
      Map.of("key", "theme_interpretation", "label", "Theme interpretation",
          "description", "How well the work answers this challenge's theme."));
  public static final double CRITERION_MAX = 25;
  public static final List<String> LEVELS = List.of("state", "national", "overall");
  public static final List<String> DISCIPLINES = List.of("visual_arts", "photography",
      "writing_storytelling", "digital_creativity", "performance_voice", "dance", "open_experimental");
  /** Application statuses as the admin screens name them, and how they are stored. */
  static final Map<String, String> APP_STATUS_TO_UI = Map.of(
      "applicant", "pending", "in_review", "in_review", "contacted", "contacted",
      "rejected", "rejected", "active", "approved", "inactive", "approved");
  static final Set<String> APPLICATION_STATUSES = Set.of("applicant", "in_review", "contacted", "rejected");
  /** Two judges further apart than this on one entry is flagged for a look. */
  static final double VARIANCE_ALERT = 20;

  private final JudgeRepo judges;
  private final CompetitionAssignmentRepository assignments;
  private final JudgingPanelRepository panels;
  private final ScoreRepository scores;
  private final JudgingExtraRepository extras;
  private final EntryQueryRepository entries;
  private final VoteRepository votes;
  private final ChallengeCatalog catalog;
  private final ObjectMapper mapper;

  public JudgingStore(JudgeRepo judges, CompetitionAssignmentRepository assignments,
      JudgingPanelRepository panels, ScoreRepository scores, JudgingExtraRepository extras,
      EntryQueryRepository entries, VoteRepository votes, ChallengeCatalog catalog, ObjectMapper mapper) {
    this.judges = judges;
    this.assignments = assignments;
    this.panels = panels;
    this.scores = scores;
    this.extras = extras;
    this.entries = entries;
    this.votes = votes;
    this.catalog = catalog;
    this.mapper = mapper;
  }

  private JudgeInviteMailer inviteMailer;

  /** Optional so tests that build the store by hand need no mail setup. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setInviteMailer(JudgeInviteMailer inviteMailer) {
    this.inviteMailer = inviteMailer;
  }

  // ─────────────────────────────── extras ──────────────────────────────────

  public ObjectNode extra(String kind, String id) {
    if (id == null || id.isBlank()) return mapper.createObjectNode();
    return extras.findById(new JudgingExtraEntity.Key(kind, id))
        .map(e -> {
          try {
            JsonNode n = mapper.readTree(e.getContent());
            return n instanceof ObjectNode o ? o : mapper.createObjectNode();
          } catch (Exception ex) {
            return mapper.createObjectNode();
          }
        }).orElseGet(mapper::createObjectNode);
  }

  /** An empty JSON document, for callers building a new one. */
  public ObjectNode newNode() {
    return mapper.createObjectNode();
  }

  /** Every document of one kind, by id. */
  public Map<String, ObjectNode> all(String kind) {
    Map<String, ObjectNode> out = new LinkedHashMap<>();
    for (JudgingExtraEntity e : extras.findByKind(kind)) {
      try {
        JsonNode n = mapper.readTree(e.getContent());
        if (n instanceof ObjectNode o) out.put(e.getItemId(), o);
      } catch (Exception ignored) {
        // unreadable row: skipped
      }
    }
    return out;
  }

  public void putExtra(String kind, String id, ObjectNode content, String actor) {
    JudgingExtraEntity e = new JudgingExtraEntity();
    e.setKind(kind);
    e.setItemId(id);
    e.setContent(content.toString());
    e.setUpdatedBy(actor);
    e.setUpdatedDate(Instant.now());
    extras.save(e);
  }

  public void removeExtra(String kind, String id) {
    try {
      extras.deleteById(new JudgingExtraEntity.Key(kind, id));
    } catch (Exception ignored) {
      // nothing to remove
    }
  }

  // ─────────────────────────────── register ────────────────────────────────

  /** Judges on the register (active or inactive), newest first. */
  public List<JudgeProfileEntity> register() {
    return judges.findAll().stream()
        .filter(j -> Set.of("active", "inactive").contains(nz(j.getStatus())))
        .sorted(Comparator.comparing((JudgeProfileEntity j) ->
            j.getCreatedDate() == null ? Instant.EPOCH : j.getCreatedDate()).reversed())
        .toList();
  }

  public Optional<JudgeProfileEntity> judge(String id) {
    return id == null || id.isBlank() ? Optional.empty() : judges.findById(id);
  }

  /** The register entry for an address (active first), or empty. */
  public Optional<JudgeProfileEntity> judgeByEmail(String email) {
    String e = lower(email);
    if (e.isEmpty()) return Optional.empty();
    return judges.findByEmail(e, org.springframework.data.domain.Limit.of(10)).stream()
        .filter(j -> Set.of("active", "inactive").contains(nz(j.getStatus())))
        .min(Comparator.comparing(j -> "active".equals(j.getStatus()) ? 0 : 1));
  }

  /** The active judge for an address, or empty. */
  public Optional<JudgeProfileEntity> activeJudge(String email) {
    return judgeByEmail(email).filter(j -> "active".equals(j.getStatus()));
  }

  /** A judge as the screens read it. Contact details only when {@code withContact}. */
  public Map<String, Object> judgeJson(JudgeProfileEntity j, boolean withContact) {
    ObjectNode x = extra("judge", j.getId());
    List<String> disciplines = strings(j.getApprovedCategories());
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", j.getId());
    m.put("name", nz(j.getName()));
    if (withContact) m.put("email", nz(j.getEmail()));
    m.put("level", x.path("level").asText("state"));
    m.put("disciplines", disciplines);
    m.put("categories", disciplines);
    m.put("active", "active".equals(j.getStatus()));
    m.put("state", nz(j.getState()));
    m.put("city", x.path("city").asText(""));
    // From the judge's application; the auto-match on the challenge panel
    // weighs these against the challenge's judging window and category.
    // Admin views only, like the email.
    if (withContact) {
      m.put("availability", splitList(j.getAvailability()));
      m.put("applied_categories", strings(j.getAppliedCategories()));
    }
    m.put("bio", x.path("bio").asText(nz(j.getExperience())));
    m.put("experience", nz(j.getExperience()));
    m.put("avatar_url", x.path("avatar_url").asText(""));
    m.put("created_date", j.getCreatedDate());
    m.put("judge_since", j.getCreatedDate());
    return m;
  }

  /** The sample works a judge or applicant sent with their application. */
  public List<Map<String, Object>> works(JudgeProfileEntity j) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (JsonNode w : extra("judge", j.getId()).path("works")) {
      Map<String, Object> m = new LinkedHashMap<>();
      String url = firstNonBlank(w.path("url").asText(""), w.path("file_url").asText(""),
          w.path("work_url").asText(""));
      m.put("id", firstNonBlank(w.path("id").asText(""), Integer.toString(out.size() + 1)));
      m.put("title", firstNonBlank(w.path("title").asText(""), w.path("name").asText("")));
      m.put("name", firstNonBlank(w.path("name").asText(""), w.path("title").asText("")));
      m.put("description", w.path("description").asText(""));
      m.put("url", url);
      m.put("link", url);
      m.put("work_link", url);
      m.put("file_url", url);
      m.put("external_link", url);
      m.put("work_type", firstNonBlank(w.path("work_type").asText(""), "link"));
      out.add(m);
    }
    return out;
  }

  /** Creates or updates a register entry by email. */
  public JudgeProfileEntity upsertJudge(String name, String email, String level, List<String> disciplines,
      Boolean active, String actor) {
    String e = lower(email);
    if (!e.contains("@")) throw new IllegalArgumentException("A valid email is required.");
    String lvl = level == null || level.isBlank() ? null : lower(level);
    if (lvl != null && !LEVELS.contains(lvl)) throw new IllegalArgumentException("Unknown level: " + level);
    JudgeProfileEntity j = judgeByEmail(e).orElseGet(() -> {
      JudgeProfileEntity fresh = new JudgeProfileEntity();
      fresh.setId(newId());
      fresh.setEmail(e);
      fresh.setCreatedDate(Instant.now());
      fresh.setStatus("active");
      fresh.setIsSample(false);
      fresh.setAppliedCategories("[]");
      fresh.setApprovedCategories("[]");
      return fresh;
    });
    if (name != null && !name.isBlank()) j.setName(name.trim());
    if (disciplines != null) j.setApprovedCategories(write(cleanDisciplines(disciplines)));
    if (active != null) j.setStatus(active ? "active" : "inactive");
    j.setUpdatedDate(Instant.now());
    judges.save(j);
    if (lvl != null) {
      ObjectNode x = extra("judge", j.getId());
      x.put("level", lvl);
      putExtra("judge", j.getId(), x, actor);
    }
    return j;
  }

  /** Updates a register entry by id (admin edit). */
  public JudgeProfileEntity updateJudge(String id, Map<String, Object> d, String actor) {
    JudgeProfileEntity j = judge(id).orElseThrow(() -> new IllegalArgumentException("Judge not found."));
    if (d.containsKey("email")) {
      String e = lower(str(d.get("email")));
      if (!e.contains("@")) throw new IllegalArgumentException("A valid email is required.");
      j.setEmail(e);
    }
    if (d.containsKey("name") && !str(d.get("name")).isBlank()) j.setName(str(d.get("name")));
    if (d.get("disciplines") instanceof List<?> l) j.setApprovedCategories(write(cleanDisciplines(l)));
    if (d.containsKey("active")) j.setStatus(Boolean.TRUE.equals(d.get("active"))
        || "true".equals(str(d.get("active"))) ? "active" : "inactive");
    j.setUpdatedDate(Instant.now());
    judges.save(j);
    ObjectNode x = extra("judge", j.getId());
    boolean changed = false;
    if (d.containsKey("level")) {
      String lvl = lower(str(d.get("level")));
      if (!LEVELS.contains(lvl)) throw new IllegalArgumentException("Unknown level: " + lvl);
      x.put("level", lvl);
      changed = true;
    }
    if (d.containsKey("bio")) {
      x.put("bio", str(d.get("bio")));
      changed = true;
    }
    if (changed) putExtra("judge", j.getId(), x, actor);
    return j;
  }

  // ────────────────────────────── nominations ──────────────────────────────

  /**
   * A judge a host named in their request. Someone new joins the register
   * inactive, with the nomination on record; they become a judge once they
   * fill in the join form (details and consents). Someone already on the
   * register just gets the nomination added. Returns the register entry.
   */
  public JudgeProfileEntity nominate(String name, String email, String requestId, String title, String host,
      String actor) {
    String e = lower(email);
    if (!e.contains("@")) throw new IllegalArgumentException("A valid email is required.");
    JudgeProfileEntity j = judgeByEmail(e).orElseGet(() -> upsertJudge(name, e, null, List.of(), false, actor));
    ObjectNode x = extra("judge", j.getId());
    com.fasterxml.jackson.databind.node.ArrayNode list = x.has("nominations") && x.get("nominations").isArray()
        ? (com.fasterxml.jackson.databind.node.ArrayNode) x.get("nominations") : x.putArray("nominations");
    boolean known = false;
    for (JsonNode n : list) known |= nz(requestId).equals(n.path("request_id").asText(""));
    if (!known) {
      list.addObject().put("request_id", nz(requestId)).put("title", nz(title)).put("host", nz(host))
          .put("nominated_at", Instant.now().toString());
      putExtra("judge", j.getId(), x, actor);
    }
    return j;
  }

  /** True when a host has nominated this register entry. */
  public boolean isNominated(JudgeProfileEntity j) {
    return j != null && extra("judge", j.getId()).path("nominations").size() > 0;
  }

  // ───────────────────────────── applications ──────────────────────────────

  public List<JudgeProfileEntity> applications() {
    return judges.findAll().stream()
        .filter(j -> APPLICATION_STATUSES.contains(nz(j.getStatus())) || extra("judge", j.getId()).has("application"))
        .sorted(Comparator.comparing((JudgeProfileEntity j) ->
            j.getCreatedDate() == null ? Instant.EPOCH : j.getCreatedDate()).reversed())
        .toList();
  }

  public Map<String, Object> applicationJson(JudgeProfileEntity j) {
    ObjectNode x = extra("judge", j.getId());
    JsonNode app = x.path("application");
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", j.getId());
    m.put("full_name", nz(j.getName()));
    m.put("email", nz(j.getEmail()));
    m.put("phone", app.path("phone").asText(""));
    m.put("state", nz(j.getState()));
    m.put("categories", strings(j.getAppliedCategories()));
    m.put("level", x.path("level").asText(app.path("level").asText("state")));
    m.put("availability", splitList(j.getAvailability()));
    m.put("experience", nz(j.getExperience()));
    m.put("status", APP_STATUS_TO_UI.getOrDefault(nz(j.getStatus()), nz(j.getStatus())));
    m.put("is_read", x.path("is_read").asBoolean(false));
    Instant submitted = j.getCreatedDate();
    m.put("submitted_at", submitted);
    m.put("age_days", submitted == null ? 0
        : (int) java.time.Duration.between(submitted, Instant.now()).toDays());
    m.put("decision_reason", x.path("decision_reason").asText(""));
    m.put("decided_at", x.hasNonNull("decided_at") ? x.path("decided_at").asText() : null);
    for (String k : List.of("current_role", "organisation", "years_experience",
        "previous_judging_experience", "portfolio_url", "supporting_links")) {
      m.put(k, app.path(k).asText(""));
    }
    return m;
  }

  /**
   * A public application (Become a judge). One open application per address.
   *
   * <p>Someone a host nominated (an inactive register entry with a
   * nomination) fills in the same form from the link in their email. Their
   * address is proven by the emailed code, so the form's details and consents
   * make them an active judge straight away, on their existing entry; an
   * admin then chooses them for the host's challenge.
   */
  public Map<String, Object> submitApplication(Map<String, Object> p, String email) {
    String e = lower(email);
    boolean open = judges.findByEmail(e, org.springframework.data.domain.Limit.of(10)).stream()
        .anyMatch(j -> Set.of("applicant", "in_review", "contacted", "active").contains(nz(j.getStatus())));
    if (open) {
      return Map.of("success", false, "duplicate", true,
          "error", "An application from this email is already under review, or you are already a judge.");
    }
    String name = str(p.get("full_name"));
    if (name.isBlank()) return Map.of("success", false, "error", "Please give your full name.");
    List<String> cats = p.get("categories") instanceof List<?> l ? cleanDisciplines(l) : List.of();
    if (cats.isEmpty()) return Map.of("success", false, "error", "Choose at least one category.");
    // The policy consent on the form is the judge's agreement: child safety,
    // conduct, privacy and the judging rules. Nothing is checked per challenge.
    if (!Boolean.TRUE.equals(p.get("consent_policies"))) {
      return Map.of("success", false, "error", "Please agree to the child-safety, conduct and privacy policies.");
    }
    Instant now = Instant.now();
    JudgeProfileEntity held = judges.findByEmail(e, org.springframework.data.domain.Limit.of(10)).stream()
        .filter(x -> "inactive".equals(nz(x.getStatus()))).findFirst().orElse(null);
    boolean nominated = isNominated(held);
    JudgeProfileEntity j = held != null ? held : new JudgeProfileEntity();
    if (held == null) j.setId(newId());
    j.setName(name);
    j.setEmail(e);
    j.setState(str(p.get("state")));
    j.setAppliedCategories(write(cats));
    j.setApprovedCategories("[]");
    j.setExperience(str(p.get("experience")));
    j.setAvailability(p.get("availability") instanceof List<?> av
        ? String.join(", ", av.stream().map(String::valueOf).toList()) : str(p.get("availability")));
    String coi = str(p.get("conflict_of_interest"));
    j.setConflictOfInterest(write(coi.isBlank() ? List.of() : List.of(coi)));
    j.setWwccStatus("none");
    j.setAgreementSigned(true);
    j.setAgreementSignedAt(now);
    j.setStatus(nominated ? "active" : "applicant");
    if (nominated) j.setApprovedCategories(write(cats));
    if (!nominated || j.getCreatedDate() == null) j.setCreatedDate(now);
    j.setUpdatedDate(now);
    j.setIsSample(false);
    judges.save(j);
    // An earlier entry keeps its nominations (and level, if any).
    ObjectNode x = held != null ? extra("judge", j.getId()) : mapper.createObjectNode();
    if (nominated) {
      if (!x.has("level")) x.put("level", "state");
      x.put("joined_via", "host_nomination");
      x.put("decided_at", now.toString());
      x.put("decided_by", e);
    }
    ObjectNode app = x.putObject("application");
    for (String k : List.of("phone", "current_role", "organisation", "years_experience",
        "previous_judging_experience", "portfolio_url", "supporting_links")) {
      app.put(k, str(p.get(k)));
    }
    x.set("works", mapper.valueToTree(p.get("works") instanceof List<?> w ? w : List.of()));
    x.put("is_read", nominated);
    ObjectNode consents = x.putObject("consents");
    consents.put("fair_judging", Boolean.TRUE.equals(p.get("consent_fair_judging")));
    consents.put("policies", true);
    consents.put("contact", Boolean.TRUE.equals(p.get("consent_contact")));
    consents.put("agreed_at", now.toString());
    putExtra("judge", j.getId(), x, e);
    log.info("Judge application received ({} categories){}", cats.size(), nominated ? ", host-nominated: joined" : "");
    return Map.of("success", true, "id", j.getId(), "joined", nominated);
  }

  public void markRead(JudgeProfileEntity j, String actor) {
    ObjectNode x = extra("judge", j.getId());
    if (!x.path("is_read").asBoolean(false)) {
      x.put("is_read", true);
      putExtra("judge", j.getId(), x, actor);
    }
  }

  /** Approve (joins the register, active) or reject an application. */
  public void decideApplication(String id, String decision, String level, String reason, String actor) {
    JudgeProfileEntity j = judge(id).orElseThrow(() -> new IllegalArgumentException("Application not found."));
    if (!APPLICATION_STATUSES.contains(nz(j.getStatus())) || "rejected".equals(j.getStatus())) {
      throw new IllegalArgumentException("This application has already been decided.");
    }
    ObjectNode x = extra("judge", j.getId());
    switch (lower(decision)) {
      case "approved", "approve" -> {
        String lvl = level == null || level.isBlank() ? "state" : lower(level);
        if (!LEVELS.contains(lvl)) throw new IllegalArgumentException("Unknown level: " + lvl);
        j.setStatus("active");
        j.setApprovedCategories(j.getAppliedCategories() == null ? "[]" : j.getAppliedCategories());
        x.put("level", lvl);
      }
      case "rejected", "reject" -> j.setStatus("rejected");
      case "in_review", "contacted" -> j.setStatus(lower(decision));
      default -> throw new IllegalArgumentException("Unknown decision: " + decision);
    }
    x.put("decision_reason", reason == null ? "" : reason);
    x.put("decided_at", Instant.now().toString());
    x.put("decided_by", actor);
    x.put("is_read", true);
    j.setUpdatedDate(Instant.now());
    judges.save(j);
    putExtra("judge", j.getId(), x, actor);
  }

  // ───────────────────────────── invitations ───────────────────────────────

  public List<CompetitionAssignmentEntity> invitations(String challengeId) {
    return assignments.findAll().stream()
        .filter(a -> challengeId.equals(a.getCompetitionId()))
        .sorted(Comparator.comparing(a -> a.getAssignedAt() == null ? Instant.EPOCH : a.getAssignedAt()))
        .toList();
  }

  public List<CompetitionAssignmentEntity> invitationsForJudge(JudgeProfileEntity j) {
    return assignments.findAll().stream()
        .filter(a -> j.getId().equals(a.getJudgeProfileId())
            || lower(j.getEmail()).equals(lower(a.getJudgeEmail())))
        .toList();
  }

  public List<CompetitionAssignmentEntity> accepted(String challengeId) {
    return invitations(challengeId).stream().filter(a -> "accepted".equals(a.getStatus())).toList();
  }

  /** Invites an active judge to judge a challenge. An earlier withdrawn or declined invitation is reopened. */
  public CompetitionAssignmentEntity invite(String challengeId, String judgeEmail, String actor) {
    JsonNode c = catalog.get(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    JudgeProfileEntity j = activeJudge(judgeEmail)
        .orElseThrow(() -> new IllegalArgumentException("Only an active judge on the register can be invited."));
    // Conflict of interest, the other way round from JudgeConflictService: an
    // entrant cannot judge the challenge they entered.
    if (!entries.findByChallengeAndCreator(challengeId, lower(j.getEmail())).isEmpty()) {
      throw new IllegalArgumentException("This judge has entered this challenge, so they can't judge it.");
    }
    CompetitionAssignmentEntity a = invitations(challengeId).stream()
        .filter(x -> j.getId().equals(x.getJudgeProfileId())).findFirst().orElse(null);
    if (a != null && Set.of("pending", "accepted").contains(nz(a.getStatus()))) {
      throw new IllegalArgumentException("This judge is already on the panel.");
    }
    Instant now = Instant.now();
    if (a == null) {
      a = new CompetitionAssignmentEntity();
      a.setId(newId());
      a.setCreatedDate(now);
      a.setIsSample(false);
    }
    a.setCompetitionId(challengeId);
    a.setCompetitionTitle(c.path("title").asText(""));
    a.setJudgeProfileId(j.getId());
    a.setJudgeName(nz(j.getName()));
    a.setJudgeEmail(lower(j.getEmail()));
    a.setRole("judge");
    a.setStatus("pending");
    a.setAssignedAt(now);
    a.setUpdatedDate(now);
    assignments.save(a);
    ObjectNode x = mapper.createObjectNode();
    x.put("assigned_by", actor);
    emailInvite(a, c, x);
    putExtra("assignment", a.getId(), x, actor);
    return a;
  }

  /**
   * Emails a pending invitation again — for one whose first email failed, or
   * that was made before invitations were emailed.
   */
  public boolean resendInvite(String assignmentId, String actor) {
    CompetitionAssignmentEntity a = assignments.findById(assignmentId)
        .orElseThrow(() -> new IllegalArgumentException("Invitation not found."));
    if (!"pending".equals(a.getStatus())) {
      throw new IllegalArgumentException("Only an invitation still awaiting the judge's answer can be re-sent.");
    }
    JsonNode c = catalog.get(a.getCompetitionId()).orElse(null);
    ObjectNode x = extra("assignment", a.getId());
    emailInvite(a, c, x);
    putExtra("assignment", a.getId(), x, actor);
    return x.path("invite_email_error").asText("").isEmpty();
  }

  /** Sends the invitation email and notes the outcome on the invitation. Never throws. */
  private void emailInvite(CompetitionAssignmentEntity a, JsonNode challenge, ObjectNode x) {
    String error;
    if (inviteMailer == null) {
      error = "Invitation emails are not set up on this server.";
    } else {
      try {
        error = inviteMailer.send(a, challenge);
      } catch (RuntimeException e) {
        error = e.getMessage() == null ? e.toString() : e.getMessage();
      }
    }
    if (error == null) {
      x.put("invite_emailed_at", Instant.now().toString());
      x.remove("invite_email_error");
      log.info("Judging invitation emailed for challenge {}", a.getCompetitionId());
    } else {
      x.put("invite_email_error", error);
      log.warn("Judging invitation for challenge {} not emailed: {}", a.getCompetitionId(), error);
    }
  }

  public void withdraw(String assignmentId, String reason, String actor) {
    CompetitionAssignmentEntity a = assignments.findById(assignmentId)
        .orElseThrow(() -> new IllegalArgumentException("Invitation not found."));
    boolean live = Set.of("pending", "accepted").contains(nz(a.getStatus()));
    a.setStatus("cancelled");
    a.setUpdatedDate(Instant.now());
    assignments.save(a);
    ObjectNode x = extra("assignment", a.getId());
    x.put("cancel_reason", reason == null ? "" : reason);
    x.put("cancelled_by", actor);
    // The judge is told, once, when a live invitation is withdrawn.
    if (live && inviteMailer != null) {
      String error;
      try {
        error = inviteMailer.sendWithdrawn(a, catalog.get(a.getCompetitionId()).orElse(null));
      } catch (RuntimeException e) {
        error = e.getMessage() == null ? e.toString() : e.getMessage();
      }
      if (error == null) x.put("withdrawn_emailed_at", Instant.now().toString());
      else {
        x.put("withdrawn_email_error", error);
        log.warn("Withdrawal email for challenge {} not sent: {}", a.getCompetitionId(), error);
      }
    }
    putExtra("assignment", a.getId(), x, actor);
    syncPanel(a.getCompetitionId());
  }

  /** A judge accepts or declines their own invitation. */
  public void respond(String assignmentId, JudgeProfileEntity j, String response) {
    CompetitionAssignmentEntity a = assignments.findById(assignmentId)
        .filter(x -> j.getId().equals(x.getJudgeProfileId()))
        .orElseThrow(() -> new IllegalArgumentException("Invitation not found."));
    if (!"pending".equals(a.getStatus()) && !"accepted".equals(a.getStatus())) {
      throw new IllegalArgumentException("This invitation is no longer open.");
    }
    if (!Set.of("accepted", "declined").contains(response)) {
      throw new IllegalArgumentException("Answer accepted or declined.");
    }
    a.setStatus(response);
    a.setUpdatedDate(Instant.now());
    assignments.save(a);
    syncPanel(a.getCompetitionId());
  }

  public Map<String, Object> invitationJson(CompetitionAssignmentEntity a, JudgingRound round) {
    ObjectNode x = extra("assignment", a.getId());
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", a.getId());
    m.put("assignment_id", a.getId());
    m.put("challenge_id", a.getCompetitionId());
    m.put("challenge_title", nz(a.getCompetitionTitle()));
    m.put("judge_name", nz(a.getJudgeName()));
    m.put("display_name", nz(a.getJudgeName()));
    m.put("judge_email", nz(a.getJudgeEmail()));
    m.put("status", nz(a.getStatus()));
    m.put("status_label", Map.of("pending", "Invited", "accepted", "Accepted", "declined", "Declined",
        "cancelled", "Withdrawn").getOrDefault(nz(a.getStatus()), nz(a.getStatus())));
    m.put("can_score", "accepted".equals(a.getStatus()));
    m.put("cancel_reason", x.path("cancel_reason").asText(""));
    m.put("assigned_at", a.getAssignedAt());
    m.put("assigned_by_email", x.path("assigned_by").asText(""));
    m.put("invite_emailed_at", x.path("invite_emailed_at").asText(""));
    m.put("invite_email_error", x.path("invite_email_error").asText(""));
    m.put("recused_categories", List.of());
    int scored = round == null ? 0 : round.scoredBy(a.getJudgeProfileId());
    int scorable = round == null ? 0 : round.entries().size();
    m.put("scored_entries", scored);
    m.put("scorable_entries", scorable);
    m.put("scoring_complete", scorable > 0 && scored >= scorable);
    return m;
  }

  // ─────────────────────────────── scoring ─────────────────────────────────

  /** The scoring panel for a challenge, created on first use. */
  public JudgingPanelEntity roundPanel(String challengeId) {
    String panelId = extra("round", challengeId).path("panel_id").asText("");
    if (!panelId.isEmpty()) {
      Optional<JudgingPanelEntity> p = panels.findById(panelId);
      if (p.isPresent()) return p.get();
    }
    JsonNode c = catalog.get(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    Instant now = Instant.now();
    JudgingPanelEntity p = new JudgingPanelEntity();
    p.setId(newId());
    p.setCompetitionId(challengeId);
    p.setCompetitionTitle(c.path("title").asText(""));
    p.setCompetitionCategory(c.path("category").asText(""));
    p.setCriteria(write(RUBRIC));
    p.setScaleMax(CRITERION_MAX);
    p.setJudgeWeight(c.path("judge_weight").asDouble(70));
    p.setPublicWeight(c.path("public_weight").asDouble(30));
    p.setWeightingVisible(true);
    p.setResultsLocked(false);
    p.setStatus("scoring");
    p.setJudgeProfileIds("[]");
    p.setCreatedDate(now);
    p.setUpdatedDate(now);
    p.setIsSample(false);
    panels.save(p);
    ObjectNode x = mapper.createObjectNode();
    x.put("panel_id", p.getId());
    putExtra("round", challengeId, x, "system");
    syncPanel(challengeId);
    return p;
  }

  /** Keeps the panel's member list equal to the accepted judges. */
  void syncPanel(String challengeId) {
    String panelId = extra("round", challengeId).path("panel_id").asText("");
    if (panelId.isEmpty()) return;
    panels.findById(panelId).ifPresent(p -> {
      p.setJudgeProfileIds(write(accepted(challengeId).stream()
          .map(CompetitionAssignmentEntity::getJudgeProfileId).toList()));
      p.setUpdatedDate(Instant.now());
      panels.save(p);
    });
  }

  /** Everything about one challenge's judging, read once. */
  public JudgingRound round(String challengeId) {
    JudgingPanelEntity panel = roundPanel(challengeId);
    List<EntryEntity> list = entries.findApprovedByChallengeId(challengeId);
    Map<String, Map<String, ScoreEntity>> byEntry = new HashMap<>();
    for (ScoreEntity s : scores.findAll()) {
      if (panel.getId().equals(s.getPanelId()) && "submitted".equals(nz(s.getStatus()))) {
        byEntry.computeIfAbsent(s.getEntryId(), k -> new LinkedHashMap<>()).put(s.getJudgeProfileId(), s);
      }
    }
    Map<String, Long> voteCounts = new HashMap<>();
    for (Object[] r : votes.countsByEntry(challengeId)) {
      voteCounts.put((String) r[0], ((Number) r[1]).longValue());
    }
    return new JudgingRound(challengeId, panel, list, byEntry, voteCounts, accepted(challengeId), this);
  }

  /**
   * Saves (or replaces) one judge's score for one entry. The judge must have
   * accepted an invitation to this challenge, the entry must be an approved
   * entry of it, and results must not be locked.
   */
  public ScoreEntity saveScore(String challengeId, String entryId, JudgeProfileEntity judge,
      Map<String, Object> criteria, String actor, boolean byAdmin) {
    return saveScoreOn(roundPanel(challengeId), challengeId, entryId, judge, criteria, actor, byAdmin, null);
  }

  /**
   * Saves a score on a given panel: the challenge's own, or a tie-break
   * panel ({@code allowedEntries} then limits which entries may be scored).
   */
  public ScoreEntity saveScoreOn(JudgingPanelEntity panel, String challengeId, String entryId,
      JudgeProfileEntity judge, Map<String, Object> criteria, String actor, boolean byAdmin,
      java.util.Collection<String> allowedEntries) {
    if (allowedEntries != null && !allowedEntries.contains(entryId)) {
      throw new IllegalArgumentException("This entry is not part of the tie-break.");
    }
    if (Boolean.TRUE.equals(panel.getResultsLocked())) {
      throw new IllegalArgumentException("Results are locked; scores can no longer change.");
    }
    boolean onPanel = accepted(challengeId).stream().anyMatch(a -> judge.getId().equals(a.getJudgeProfileId()));
    if (!onPanel) throw new IllegalArgumentException("This judge has not accepted a place on this challenge's panel.");
    EntryEntity entry = entries.findById(entryId)
        .filter(e -> challengeId.equals(e.getChallengeId()) && "approved".equals(e.getStatus()))
        .orElseThrow(() -> new IllegalArgumentException("This entry is not open for judging."));
    Map<String, Double> clean = new LinkedHashMap<>();
    for (String k : CRITERIA) {
      Double v = validCriterion(criteria.get(k));
      if (v == null) throw new IllegalArgumentException("Each score must be between 0 and 25, in steps of 0.5.");
      clean.put(k, v);
    }
    Instant now = Instant.now();
    ScoreEntity s = scores.findAll().stream()
        .filter(x -> panel.getId().equals(x.getPanelId()) && entryId.equals(x.getEntryId())
            && judge.getId().equals(x.getJudgeProfileId()))
        .findFirst().orElseGet(() -> {
          ScoreEntity fresh = new ScoreEntity();
          fresh.setId(newId());
          fresh.setCreatedDate(now);
          fresh.setIsSample(false);
          return fresh;
        });
    s.setPanelId(panel.getId());
    s.setEntryId(entry.getId());
    s.setAnonymousId(anonymousId(entry.getId()));
    s.setJudgeProfileId(judge.getId());
    s.setJudgeName(nz(judge.getName()));
    s.setScores(write(clean));
    s.setStatus("submitted");
    s.setSubmittedAt(now);
    s.setUpdatedDate(now);
    if (byAdmin) {
      s.setAmendedBy(actor);
      s.setAmendmentReason("Entered by an admin");
    }
    scores.save(s);
    return s;
  }

  // ─────────────────────────────── helpers ─────────────────────────────────

  static Double validCriterion(Object raw) {
    if (raw == null) return null;
    double v;
    try {
      v = Double.parseDouble(String.valueOf(raw));
    } catch (NumberFormatException e) {
      return null;
    }
    if (!Double.isFinite(v) || v < 0 || v > CRITERION_MAX || Math.rint(v * 2) != v * 2) return null;
    return v;
  }

  /** A stable label for an entry that says nothing about who made it. */
  public static String anonymousId(String entryId) {
    return "E-" + Integer.toHexString(entryId.hashCode() & 0xfffff).toUpperCase(Locale.ROOT);
  }

  List<String> strings(String raw) {
    if (raw == null || raw.isBlank()) return List.of();
    try {
      JsonNode n = mapper.readTree(raw);
      List<String> out = new ArrayList<>();
      if (n.isArray()) n.forEach(v -> out.add(v.asText()));
      return out;
    } catch (Exception e) {
      return splitList(raw);
    }
  }

  static List<String> splitList(String raw) {
    if (raw == null || raw.isBlank()) return List.of();
    return java.util.Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
  }

  static List<String> cleanDisciplines(List<?> raw) {
    return raw.stream().map(v -> lower(String.valueOf(v)).replace('-', '_').replace(' ', '_'))
        .filter(v -> !v.isEmpty()).distinct().toList();
  }

  String write(Object v) {
    try {
      return mapper.writeValueAsString(v);
    } catch (Exception e) {
      return "[]";
    }
  }

  static String newId() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 24);
  }

  static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }

  static String nz(String s) {
    return s == null ? "" : s;
  }

  static String lower(String s) {
    return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
  }

  static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) return v;
    }
    return "";
  }
}
