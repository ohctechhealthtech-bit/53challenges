package com.fiftythree.challenges.readiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.admin.JudgeRepo;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.compliance.PromoterAppointmentQueryRepository;
import com.fiftythree.challenges.compliance.RightsConfigurationQueryRepository;
import com.fiftythree.challenges.compliance.VotingConfigurationQueryRepository;
import com.fiftythree.challenges.entity.CompetitionAssignmentEntity;
import com.fiftythree.challenges.entity.CompetitionAssignmentRepository;
import com.fiftythree.challenges.entity.ComplianceGateEntity;
import com.fiftythree.challenges.entity.ConsentRequirementRepository;
import com.fiftythree.challenges.entity.HostNotificationEntity;
import com.fiftythree.challenges.entity.HostNotificationRepository;
import com.fiftythree.challenges.entity.JudgeProfileEntity;
import com.fiftythree.challenges.entity.VotingConfigurationEntity;
import com.fiftythree.challenges.entry.TermsDocumentQueryRepository;
import com.fiftythree.challenges.host.HostAccessService;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.lifecycle.ComplianceGateQueryRepository;
import com.fiftythree.challenges.results.ChallengeResultRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

/**
 * The readiness system's persistence and orchestration around the pure
 * {@link ReadinessEngine}: it gathers facts from the existing tables, records
 * evaluations idempotently (snapshot, tasks, notifications, audit), and owns
 * the platform register, approvals, readiness checks, judge suggestions and
 * the pre-launch stages.
 *
 * <p>Optional collaborators are setter-injected so a missing table or bean in
 * a cut-down context degrades to "no record" rather than failing startup.
 */
@Service
public class ReadinessService {

  private static final Logger log = LoggerFactory.getLogger(ReadinessService.class);
  static final ZoneId ZONE = ZoneId.of("Australia/Sydney");

  /** Platform record types and what each holds. */
  public static final Map<String, String> PLATFORM_TYPES = platformTypes();
  /** Days before expiry at which insurance renewal reminders fire. */
  public static final int[] INSURANCE_REMINDER_DAYS = {60, 30, 14, 7};
  /** Statuses a challenge is "upcoming or live" in. */
  static final Set<String> OPEN_STATUSES = Set.of("draft", "active", "voting");

  private final ChallengeCatalog catalog;
  private final ReadinessRecordRepository records;
  private final ReadinessAuditRepository audits;
  private final ObjectMapper mapper;

  private JudgeRepo judges;
  private CompetitionAssignmentRepository assignments;
  private JudgingStore judging;
  private PromoterAppointmentQueryRepository promoters;
  private TermsDocumentQueryRepository terms;
  private ComplianceGateQueryRepository complianceGates;
  private VotingConfigurationQueryRepository votingConfigs;
  private ConsentRequirementRepository consentRequirements;
  private RightsConfigurationQueryRepository rightsConfigs;
  private ChallengeResultRepository results;
  private HostAccessService hostAccess;
  private HostNotificationRepository hostNotifications;
  private ReadinessChecks checks;

  public ReadinessService(ChallengeCatalog catalog, ReadinessRecordRepository records,
      ReadinessAuditRepository audits, ObjectMapper mapper) {
    this.catalog = catalog;
    this.records = records;
    this.audits = audits;
    this.mapper = mapper;
  }

  @Autowired(required = false) public void setJudges(JudgeRepo v) { this.judges = v; }
  @Autowired(required = false) public void setAssignments(CompetitionAssignmentRepository v) { this.assignments = v; }
  @Autowired(required = false) public void setJudging(JudgingStore v) { this.judging = v; }
  @Autowired(required = false) public void setPromoters(PromoterAppointmentQueryRepository v) { this.promoters = v; }
  @Autowired(required = false) public void setTerms(TermsDocumentQueryRepository v) { this.terms = v; }
  @Autowired(required = false) public void setComplianceGates(ComplianceGateQueryRepository v) { this.complianceGates = v; }
  @Autowired(required = false) public void setVotingConfigs(VotingConfigurationQueryRepository v) { this.votingConfigs = v; }
  @Autowired(required = false) public void setConsentRequirements(ConsentRequirementRepository v) { this.consentRequirements = v; }
  @Autowired(required = false) public void setRightsConfigs(RightsConfigurationQueryRepository v) { this.rightsConfigs = v; }
  @Autowired(required = false) public void setResults(ChallengeResultRepository v) { this.results = v; }
  @Autowired(required = false) public void setHostAccess(HostAccessService v) { this.hostAccess = v; }
  @Autowired(required = false) public void setHostNotifications(HostNotificationRepository v) { this.hostNotifications = v; }
  @Autowired(required = false) public void setChecks(ReadinessChecks v) { this.checks = v; }

  private static Map<String, String> platformTypes() {
    Map<String, String> m = new LinkedHashMap<>();
    m.put("insurance", "Insurance register: policy_type, insurer, policy_number, cover_amount_cents, starts_on, expires_on, covers_minors");
    m.put("policy", "Policy document: policy_key (privacy, terms_of_use, complaints, child_safety, refund, host_agreement), version, effective_from, review_by, url");
    m.put("staff", "Staff directory: name, email, roles[], capacity_hours, wwcc_status, wwcc_number, wwcc_expiry, active");
    m.put("payment_config", "Payment and refund configuration: provider, fee_bps, fee_fixed_cents, refund_window_days");
    m.put("tax_config", "Tax configuration: registered, rate_bps, prices_include_tax (no rate is ever assumed)");
    m.put("child_safety_config", "Child safety: adult_minor_private_messaging (disabled), minor_public_display (first_name_state)");
    m.put("judge_policy", "Approved-judge rules: training_required, max_concurrent_panels");
    m.put("template", "Templates: key, channel, subject, body (marketing and notification templates)");
    return m;
  }

  // ═══════════════════════════════ facts ══════════════════════════════════

  /** Data shared across several challenges in one pass (dashboard, daily run). */
  final class Shared {
    final List<JsonNode> platform = platformNodes();
    final Map<String, Integer> weights = weights();
    List<ObjectNode> all;
    List<JudgeProfileEntity> roster;
    List<CompetitionAssignmentEntity> invitations;
    Map<String, ObjectNode> judgeExtras;
    Map<String, String> hostOwners;

    List<ObjectNode> challenges() {
      if (all == null) all = catalog.listFull(Map.of(), true);
      return all;
    }

    List<JudgeProfileEntity> roster() {
      if (roster == null) {
        roster = judges == null ? List.of() : judges.findAll().stream()
            .filter(j -> !Boolean.TRUE.equals(j.getIsSample())).toList();
      }
      return roster;
    }

    List<CompetitionAssignmentEntity> invitations() {
      if (invitations == null) invitations = assignments == null ? List.of() : assignments.findAll();
      return invitations;
    }

    Map<String, ObjectNode> judgeExtras() {
      if (judgeExtras == null) judgeExtras = judging == null ? Map.of() : judging.all("judge");
      return judgeExtras;
    }

    Map<String, String> hostOwners() {
      if (hostOwners == null) {
        hostOwners = new HashMap<>();
        if (hostAccess != null) {
          try {
            hostOwners.putAll(hostAccess.hostManagedOwners().byId());
          } catch (Exception e) {
            log.warn("Could not read host owners: {}", e.getMessage());
          }
        }
      }
      return hostOwners;
    }
  }

  public Shared shared() {
    return new Shared();
  }

  public ObjectNode challenge(String id) {
    return catalog.getFull(id).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
  }

  public ReadinessFacts facts(JsonNode c) {
    return facts(c, new Shared());
  }

  ReadinessFacts facts(JsonNode c, Shared sh) {
    String id = c.path("id").asText("");
    ReadinessFacts f = new ReadinessFacts();
    f.challenge = c;
    f.today = LocalDate.now(ZONE);
    f.platform = sh.platform;
    f.weights = sh.weights;
    for (ReadinessRecordEntity r : records.findByKindAndChallenge("approval", id)) {
      JsonNode n = read(r.getContent());
      f.approvals.put(n.path("code").asText(""), n);
    }
    for (ReadinessRecordEntity r : records.findByKindAndChallenge("evidence", id)) {
      JsonNode n = read(r.getContent());
      f.evidence.put(n.path("check").asText(""), n);
    }
    for (ReadinessRecordEntity r : records.findByKindAndChallenge("acceptance", id)) {
      JsonNode n = read(r.getContent());
      f.acceptances.put(n.path("policy_key").asText(""), n.path("version").asText(""));
    }
    f.grandfathered = records.findById(gfId(id)).isPresent();
    f.hostManaged = "host_managed".equals(c.path("content_type").asText(""));
    f.ownerEmails = owners(c, sh);
    f.panel = panel(id, sh);

    f.promoterAppointed = promoters != null && !promoters.findLatestFor(id).isEmpty();
    if (terms != null) {
      if (!terms.findPublished(id).isEmpty()) f.termsStatus = "published";
      else if (!terms.findByChallengeAndStatuses(id, List.of("draft", "reviewed")).isEmpty()) f.termsStatus = "draft";
    }
    if (complianceGates != null) {
      List<ComplianceGateEntity> g = complianceGates.findLatestFor(id);
      if (!g.isEmpty()) {
        ComplianceGateEntity e = g.get(0);
        f.complianceGateBlocked = Boolean.TRUE.equals(e.getLaunchBlocked()) && !Boolean.TRUE.equals(e.getGrandfatheredLive());
      }
    }
    if (votingConfigs != null) {
      List<VotingConfigurationEntity> v = votingConfigs.findLatestFor(id);
      if (!v.isEmpty()) f.votingConfig = votingJson(v.get(0));
    }
    f.consentWorkflowActive = consentRequirements != null
        && consentRequirements.findAll().stream().anyMatch(r -> Boolean.TRUE.equals(r.getIsActive()));
    f.rightsConfigured = rightsConfigs != null && !rightsConfigs.findByChallengeId(id).isEmpty();
    if (results != null) f.resultStatus = results.findById(id).map(r -> nz(r.getStatus())).orElse("");
    f.staffHoursElsewhere = staffElsewhere(c, sh);
    return f;
  }

  private ObjectNode votingJson(VotingConfigurationEntity v) {
    ObjectNode n = mapper.createObjectNode();
    n.put("voting_purpose", nz(v.getVotingPurpose()));
    n.put("identity_verification", nz(v.getIdentityVerification()).isEmpty() ? "none" : v.getIdentityVerification());
    n.put("anti_bot_controls", nz(v.getAntiBotControls()));
    n.put("votes_per_person_per_account", v.getVotesPerPersonPerAccount() == null ? 0 : v.getVotesPerPersonPerAccount());
    n.put("votes_per_person_per_period", v.getVotesPerPersonPerPeriod() == null ? 0 : v.getVotesPerPersonPerPeriod());
    n.put("legal_opinion_reference", nz(v.getLegalOpinionReference()));
    return n;
  }

  /** The challenge's hosts, and its creator when a host created it. */
  Set<String> owners(JsonNode c, Shared sh) {
    Set<String> out = new LinkedHashSet<>();
    String host = sh.hostOwners().get(c.path("id").asText(""));
    if (host != null && !host.isBlank()) out.add(lower(host));
    if ("host_managed".equals(c.path("content_type").asText(""))) {
      String by = lower(c.path("created_by").asText(""));
      if (by.contains("@")) out.add(by);
    }
    for (JsonNode h : c.path("readiness").path("host_emails")) {
      if (!h.asText("").isBlank()) out.add(lower(h.asText()));
    }
    return out;
  }

  /** The judges invited to (pending) or on (accepted) this challenge's panel. */
  List<JudgeMatcher.Candidate> panel(String challengeId, Shared sh) {
    Map<String, String> statusByJudge = new HashMap<>();
    for (CompetitionAssignmentEntity a : sh.invitations()) {
      if (!challengeId.equals(a.getCompetitionId())) continue;
      if (Set.of("pending", "accepted").contains(nz(a.getStatus()))) {
        statusByJudge.put(nz(a.getJudgeProfileId()), a.getStatus());
      }
    }
    List<JudgeMatcher.Candidate> out = new ArrayList<>();
    for (JudgeProfileEntity j : sh.roster()) {
      String st = statusByJudge.get(j.getId());
      if (st != null) out.add(candidate(j, challengeId, sh));
    }
    return out;
  }

  /** A roster judge as the matcher reads them, with their workload and history. */
  JudgeMatcher.Candidate candidate(JudgeProfileEntity j, String challengeId, Shared sh) {
    @SuppressWarnings("unchecked")
    Map<String, Object> jj = judging == null ? Map.of() : judging.judgeJson(j, true);
    ObjectNode extra = sh.judgeExtras().getOrDefault(j.getId(), mapper.createObjectNode());
    int accepted = 0;
    int pending = 0;
    int acceptedEver = 0;
    int declined = 0;
    String here = null;
    Set<String> live = new LinkedHashSet<>();
    for (ObjectNode c : sh.challenges()) {
      if (Set.of("draft", "active", "voting").contains(c.path("status").asText())) live.add(c.path("id").asText());
    }
    for (CompetitionAssignmentEntity a : sh.invitations()) {
      boolean mine = j.getId().equals(a.getJudgeProfileId())
          || (j.getEmail() != null && j.getEmail().equalsIgnoreCase(nz(a.getJudgeEmail())));
      if (!mine) continue;
      String st = nz(a.getStatus());
      if (challengeId.equals(a.getCompetitionId())) {
        here = st;
        continue;
      }
      if ("accepted".equals(st)) {
        acceptedEver++;
        if (live.contains(a.getCompetitionId())) accepted++;
      } else if ("pending".equals(st)) {
        pending++;
      } else if ("declined".equals(st)) {
        declined++;
      }
    }
    return new JudgeMatcher.Candidate(j.getId(), nz(j.getName()), lower(j.getEmail()), nz(j.getStatus()),
        String.valueOf(jj.getOrDefault("level", extra.path("level").asText("state"))), nz(j.getState()),
        strings(jj.get("disciplines")), strings(jj.get("applied_categories")), strings(jj.get("availability")),
        nz(j.getWwccStatus()), j.getWwccExpiry(), Boolean.TRUE.equals(j.getAgreementSigned()),
        nz(j.getConflictOfInterest()),
        extra.has("training_completed") ? extra.path("training_completed").asBoolean(false) : null,
        accepted, pending, acceptedEver, declined, here);
  }

  /** Confirmed hours each staff email holds on other open challenges whose dates overlap this one. */
  Map<String, Double> staffElsewhere(JsonNode c, Shared sh) {
    Map<String, Double> out = new HashMap<>();
    LocalDate s1 = ReadinessEngine.date(c.path("start_date").asText(""));
    LocalDate e1 = ReadinessEngine.date(c.path("end_date").asText(""));
    if (s1 == null || e1 == null) return out;
    for (ObjectNode o : sh.challenges()) {
      if (o.path("id").asText().equals(c.path("id").asText())) continue;
      if (!OPEN_STATUSES.contains(o.path("status").asText())) continue;
      LocalDate s2 = ReadinessEngine.date(o.path("start_date").asText(""));
      LocalDate e2 = ReadinessEngine.date(o.path("end_date").asText(""));
      if (s2 == null || e2 == null || e2.isBefore(s1) || s2.isAfter(e1)) continue;
      for (JsonNode a : o.path("readiness").path("staffing").path("assignments")) {
        if (!a.path("confirmed").asBoolean(false)) continue;
        String e = lower(a.path("email").asText(""));
        if (!e.isEmpty()) out.merge(e, a.path("hours").asDouble(0), Double::sum);
      }
    }
    return out;
  }

  // ═══════════════════════════════ evaluation ═════════════════════════════

  public Map<String, Object> evaluate(String challengeId) {
    return ReadinessEngine.evaluate(facts(challenge(challengeId)));
  }

  public Map<String, Object> evaluate(JsonNode c) {
    return ReadinessEngine.evaluate(facts(c));
  }

  /**
   * Evaluates and records the result idempotently: the snapshot, the
   * auto-generated tasks (opened, reopened or closed), critical
   * notifications, and an audit row only when something changed. Running it
   * twice in a row writes nothing the second time.
   */
  public Map<String, Object> record(String challengeId, String actor, String trigger) {
    Map<String, Object> report = record(challenge(challengeId), actor, trigger, new Shared());
    return "stage_change".equals(trigger) || "auto_stage".equals(trigger) ? report
        : followPermittedStage(challengeId, report, actor);
  }

  /**
   * A Draft challenge's pre-launch stage follows "May move to": once readiness
   * permits Coming Soon, Expressions of Interest or Registration Open, the
   * challenge moves there by itself (forward only; opening submissions stays
   * with the dates). Never fails the change that triggered it.
   */
  Map<String, Object> followPermittedStage(String challengeId, Map<String, Object> report, String actor) {
    try {
      JsonNode c = challenge(challengeId);
      if (!"draft".equals(c.path("status").asText("draft"))) return report;
      if (records.findById("stage_hold:" + challengeId).isPresent()) return report;
      Stage now = Stage.parse(c.path("readiness_stage").asText(""));
      Stage permitted = Stage.parse(String.valueOf(report.get("permitted_stage")));
      if (permitted.ordinal() > Stage.REGISTRATION_OPEN.ordinal()) permitted = Stage.REGISTRATION_OPEN;
      if (permitted.ordinal() <= now.ordinal()) return report;
      catalog.updateReadinessStage(challengeId, permitted.code(), actor);
      audit(challengeId, "prelaunch_stage", Map.of("from", now.code(), "to", permitted.code(), "via", "auto"), actor);
      return record(challenge(challengeId), actor, "auto_stage", new Shared());
    } catch (RuntimeException e) {
      log.warn("Could not move {} to its permitted stage: {}", challengeId, e.getMessage());
      return report;
    }
  }

  Map<String, Object> record(JsonNode c, String actor, String trigger, Shared sh) {
    String id = c.path("id").asText();
    ensureGrandfather(c, actor);
    Map<String, Object> report = ReadinessEngine.evaluate(facts(c, sh));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> reqs = (List<Map<String, Object>>) report.get("requirements");

    Map<String, String> statuses = new LinkedHashMap<>();
    for (Map<String, Object> r : reqs) statuses.put((String) r.get("code"), (String) r.get("status"));
    String fingerprint = ReadinessEngine.hash(mapper.valueToTree(statuses),
        mapper.valueToTree(report.get("overall_percent")), mapper.valueToTree(report.get("permitted_stage")));
    Optional<ReadinessRecordEntity> prev = records.findById("snapshot:" + id);
    JsonNode before = prev.map(p -> read(p.getContent())).orElse(null);
    boolean changed = before == null || !fingerprint.equals(before.path("fingerprint").asText());

    syncTasks(id, c.path("title").asText(""), reqs, actor);
    notifyCritical(c, report, reqs, actor);

    if (changed) {
      List<String> diff = new ArrayList<>();
      JsonNode old = before == null ? mapper.createObjectNode() : before.path("statuses");
      statuses.forEach((k, v) -> {
        String was = old.path(k).asText("");
        if (!v.equals(was)) diff.add(k + ": " + (was.isEmpty() ? "new" : was) + " → " + v);
      });
      ObjectNode snap = mapper.createObjectNode();
      snap.put("fingerprint", fingerprint);
      snap.put("overall_percent", (Integer) report.get("overall_percent"));
      snap.put("permitted_stage", (String) report.get("permitted_stage"));
      snap.put("current_stage", (String) report.get("current_stage"));
      snap.put("blocker_count", (Integer) report.get("blocker_count"));
      snap.put("evaluated_at", Instant.now().toString());
      snap.put("trigger", trigger);
      snap.set("statuses", mapper.valueToTree(statuses));
      save("snapshot", "snapshot:" + id, id, snap, actor);
      audit(id, "evaluation_changed", Map.of("trigger", trigger, "overall_percent", report.get("overall_percent"),
          "permitted_stage", report.get("permitted_stage"), "changes", diff), actor);
    }
    return report;
  }

  /**
   * A challenge that was already live (not Draft) before readiness ever saw
   * it is grandfathered: its gates become advisory, so introducing readiness
   * never freezes a running competition. Returns whether it is grandfathered.
   */
  public boolean ensureGrandfather(JsonNode c, String actor) {
    String id = c.path("id").asText();
    if (records.findById(gfId(id)).isPresent()) return true;
    if (records.findById("snapshot:" + id).isPresent()) return false;
    String status = c.path("status").asText("draft");
    if ("draft".equals(status)) return false;
    ObjectNode n = mapper.createObjectNode();
    n.put("status_when_grandfathered", status);
    n.put("at", Instant.now().toString());
    n.put("reason", "Already " + status + " when the readiness system was introduced; gates are advisory.");
    save("grandfather", gfId(id), id, n, actor);
    audit(id, "grandfathered", Map.of("status", status), actor);
    return true;
  }

  private void syncTasks(String challengeId, String title, List<Map<String, Object>> reqs, String actor) {
    Map<String, ReadinessRecordEntity> existing = new HashMap<>();
    for (ReadinessRecordEntity t : records.findByKindAndChallenge("task", challengeId)) existing.put(t.getId(), t);
    for (Map<String, Object> r : reqs) {
      String code = (String) r.get("code");
      String tid = "task:" + challengeId + ":" + code;
      ReadinessStatus st = ReadinessStatus.valueOf(((String) r.get("status")).toUpperCase(Locale.ROOT));
      ReadinessRecordEntity e = existing.get(tid);
      JsonNode cur = e == null ? null : read(e.getContent());
      boolean open = cur != null && "open".equals(cur.path("status").asText());
      if (!st.satisfied()) {
        String action = (String) r.get("action");
        boolean same = open && action.equals(cur.path("action").asText()) && st.code().equals(cur.path("requirement_status").asText());
        if (same) continue;
        ObjectNode t = mapper.createObjectNode();
        t.put("code", code);
        t.put("challenge_id", challengeId);
        t.put("challenge_title", title);
        t.put("title", (String) r.get("title"));
        t.put("action", action);
        t.put("critical", (Boolean) r.get("critical"));
        t.put("stage", (String) r.get("stage"));
        t.put("owner", (String) r.get("owner"));
        t.put("due", (String) r.get("due"));
        t.put("requirement_status", st.code());
        t.put("status", "open");
        t.put("opened_at", open ? cur.path("opened_at").asText() : Instant.now().toString());
        if (cur != null && !open) t.put("reopened", true);
        save("task", tid, challengeId, t, actor);
      } else if (open) {
        ObjectNode t = ((ObjectNode) cur).deepCopy();
        t.put("status", "closed");
        t.put("requirement_status", st.code());
        t.put("closed_at", Instant.now().toString());
        t.put("closed_reason", "Requirement now " + st.label());
        save("task", tid, challengeId, t, actor);
      }
    }
  }

  /** One notification per critical problem (de-duplicated by code and status). */
  private void notifyCritical(JsonNode c, Map<String, Object> report, List<Map<String, Object>> reqs, String actor) {
    String id = c.path("id").asText();
    Stage current = Stage.parse((String) report.get("current_stage"));
    LocalDate today = LocalDate.now(ZONE);
    for (Map<String, Object> r : reqs) {
      if (!Boolean.TRUE.equals(r.get("critical"))) continue;
      ReadinessStatus st = ReadinessStatus.valueOf(((String) r.get("status")).toUpperCase(Locale.ROOT));
      if (st.satisfied()) continue;
      Stage needed = Stage.parse((String) r.get("stage"));
      LocalDate due = ReadinessEngine.date((String) r.get("due"));
      boolean live = needed.ordinal() <= current.ordinal() && current.ordinal() >= Stage.SUBMISSIONS_OPEN.ordinal();
      boolean bad = st == ReadinessStatus.FAILED || st == ReadinessStatus.EXPIRED;
      boolean soon = due != null && !due.isAfter(today.plusDays(7));
      if (!(live || bad || soon)) continue;
      String nid = "notification:" + id + ":" + r.get("code") + ":" + st.code();
      if (records.existsById(nid)) continue;
      ObjectNode n = mapper.createObjectNode();
      n.put("challenge_id", id);
      n.put("challenge_title", c.path("title").asText(""));
      n.put("code", (String) r.get("code"));
      n.put("severity", live ? "critical_live" : "critical");
      n.put("title", (live ? "Live competition: " : "") + r.get("title") + " — " + st.label());
      n.put("body", r.get("detail") + (live
          ? " The competition is NOT cancelled or paused automatically; resolve this before its next stage."
          : " Due " + r.get("due") + "."));
      n.put("created_at", Instant.now().toString());
      n.put("read", false);
      save("notification", nid, id, n, actor);
      notifyHosts(c, n.path("title").asText(), n.path("body").asText());
    }
  }

  private void notifyHosts(JsonNode c, String title, String body) {
    if (hostNotifications == null) return;
    for (String email : owners(c, new Shared())) {
      try {
        HostNotificationEntity h = new HostNotificationEntity();
        h.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
        h.setRecipientEmail(email);
        h.setTitle(cap(title, 250));
        h.setBody(body);
        h.setProposalId("");
        h.setRead(false);
        h.setCreatedDate(Instant.now());
        h.setUpdatedDate(Instant.now());
        h.setIsSample(false);
        hostNotifications.save(h);
      } catch (Exception e) {
        log.warn("Host notification failed for {}: {}", email, e.getMessage());
      }
    }
  }

  // ═══════════════════════════════ stage gates ════════════════════════════

  /**
   * Refuses entry to {@code target} while a critical requirement mapped to it
   * (or to an earlier stage) is unmet. Evaluated afresh from {@code preview},
   * the challenge as it would be after the change, never from a cached
   * snapshot. A grandfathered challenge passes with an audit row.
   */
  /**
   * The critical requirements that would stop {@code c} entering {@code target},
   * without recording anything: for the status scheduler, which asks every
   * minute and only acts (through {@link #requireStage}) once nothing blocks.
   */
  public List<Map<String, Object>> blockersQuietly(JsonNode c, Stage target) {
    return blockersQuietly(c, target, false);
  }

  /**
   * As above. {@code approvals} (approval-gated lifecycle mode) also waits for
   * every requirement for the stage that a person signs off (kind manual),
   * critical or not. Nothing here ever approves anything.
   */
  public List<Map<String, Object>> blockersQuietly(JsonNode c, Stage target, boolean approvals) {
    String id = c.path("id").asText("");
    Map<String, Object> report = ReadinessEngine.evaluate(facts(c));
    List<Map<String, Object>> out = new ArrayList<>();
    if (id.isEmpty() || records.findById(gfId(id)).isEmpty()) {
      out.addAll(ReadinessEngine.blockersFor(report, target));
    }
    if (approvals) {
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> reqs = (List<Map<String, Object>>) report.get("requirements");
      for (Map<String, Object> r : reqs) {
        if (Boolean.TRUE.equals(r.get("critical")) || out.contains(r)) continue;
        if (!String.valueOf(r.get("kind")).contains("manual")) continue;
        ReadinessStatus st = ReadinessStatus.valueOf(String.valueOf(r.get("status")).toUpperCase(java.util.Locale.ROOT));
        if (st.satisfied()) continue;
        if (Stage.parse(String.valueOf(r.get("stage"))).ordinal() <= target.ordinal()) out.add(r);
      }
    }
    return out;
  }

  /**
   * Admin actions readiness only warns about: an admin may always save a
   * challenge, set its status and publish its results. The automatic paths
   * (status schedule, lifecycle, host release) still wait for readiness.
   */
  static final Set<String> ADVISORY_VIA = Set.of("challenges.create", "challenges.update", "prelaunch",
      "results.publish", "status.schedule");

  public void requireStage(JsonNode preview, Stage target, String actor, String via) {
    String id = preview.path("id").asText("");
    boolean gf = !id.isEmpty() && (records.findById(gfId(id)).isPresent());
    Map<String, Object> report = ReadinessEngine.evaluate(facts(preview));
    List<Map<String, Object>> blockers = ReadinessEngine.blockersFor(report, target);
    if (gf) {
      audit(id, "transition_grandfathered", Map.of("to", target.code(), "via", via,
          "would_block", blockers.stream().map(b -> b.get("code")).toList()), actor);
      return;
    }
    if (!blockers.isEmpty() && ADVISORY_VIA.contains(via)) {
      audit(id, "transition_warned", Map.of("to", target.code(), "via", via,
          "blockers", blockers.stream().map(b -> b.get("code")).toList()), actor);
      return;
    }
    if (!blockers.isEmpty()) {
      audit(id, "transition_refused", Map.of("to", target.code(), "via", via,
          "blockers", blockers.stream().map(b -> b.get("code")).toList()), actor);
      throw new ReadinessGateException(target, blockers);
    }
    audit(id, "transition_allowed", Map.of("to", target.code(), "via", via,
        "overall_percent", report.get("overall_percent")), actor);
    if (!id.isEmpty() && records.findById("snapshot:" + id).isEmpty()) {
      // Marks the challenge as known to readiness, so it is never later
      // mistaken for one that went live before readiness existed.
      ObjectNode snap = mapper.createObjectNode();
      snap.put("fingerprint", "");
      snap.put("evaluated_at", Instant.now().toString());
      snap.put("trigger", "gate:" + via);
      save("snapshot", "snapshot:" + id, id, snap, actor);
    }
  }

  /** Moves a Draft challenge between the pre-launch stages (Coming Soon, EOI, Registration Open). */
  public Map<String, Object> setPrelaunchStage(String challengeId, String stageCode, String actor) {
    ObjectNode c = challenge(challengeId);
    if (!"draft".equals(c.path("status").asText())) {
      throw new IllegalArgumentException("Pre-launch stages apply only while the challenge is a Draft.");
    }
    Stage target = Stage.parse(stageCode);
    if (target.ordinal() > Stage.REGISTRATION_OPEN.ordinal()) {
      throw new IllegalArgumentException("Open submissions by setting the challenge's status to Active.");
    }
    Stage current = Stage.parse(c.path("readiness_stage").asText(""));
    if (target.ordinal() > current.ordinal()) {
      ObjectNode preview = c.deepCopy();
      preview.put("readiness_stage", target.code());
      requireStage(preview, target, actor, "prelaunch");
    }
    catalog.updateReadinessStage(challengeId, target.code(), actor);
    // Set back by hand: stays put until an admin moves it forward again.
    if (target.ordinal() < current.ordinal()) {
      ObjectNode hold = mapper.createObjectNode();
      hold.put("stage", target.code());
      hold.put("at", Instant.now().toString());
      save("hold", "stage_hold:" + challengeId, challengeId, hold, actor);
    } else if (target.ordinal() > current.ordinal() && records.findById("stage_hold:" + challengeId).isPresent()) {
      records.deleteById("stage_hold:" + challengeId);
    }
    audit(challengeId, "prelaunch_stage", Map.of("from", current.code(), "to", target.code()), actor);
    return record(challengeId, actor, "stage_change");
  }

  // ═══════════════════════════════ approvals ══════════════════════════════

  /**
   * Records a person's verification ({@code verified}) or rejection of one
   * requirement. Restricted items (finance, legal, insurance, child safety)
   * need an admin; a host may never approve their own challenge's restricted
   * items; statutory items need an evidence reference; auto items cannot be
   * verified by hand at all; and sign-off is refused while the underlying data
   * does not allow it.
   */
  public Map<String, Object> verify(String challengeId, String code, String decision, String note,
      String evidenceRef, String actor, boolean isAdmin) {
    approve(challengeId, code, decision, note, evidenceRef, actor, isAdmin);
    return record(challengeId, actor, "approval");
  }

  /**
   * The ticked sign-off checklist: every item confirmed in one go, each under
   * exactly the same rules as {@link #verify}. One that is refused (no
   * evidence reference, data not ready, not allowed) is reported and the rest
   * still go through; the report is worked out once at the end.
   */
  public Map<String, Object> verifyMany(String challengeId, List<Map<String, Object>> items, String actor,
      boolean isAdmin) {
    List<Map<String, Object>> failed = new ArrayList<>();
    int done = 0;
    for (Map<String, Object> it : items == null ? List.<Map<String, Object>>of() : items) {
      String code = it.get("code") == null ? "" : String.valueOf(it.get("code"));
      String ref = it.get("evidence_ref") == null ? "" : String.valueOf(it.get("evidence_ref")).trim();
      try {
        approve(challengeId, code, "verified", "Confirmed from the launch checklist.", ref, actor, isAdmin);
        done++;
      } catch (RuntimeException e) {
        failed.add(Map.of("code", code, "error", e.getMessage() == null ? "Refused." : e.getMessage()));
      }
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("confirmed", done);
    out.put("failed", failed);
    out.put("report", record(challengeId, actor, "approval"));
    return out;
  }

  private void approve(String challengeId, String code, String decision, String note,
      String evidenceRef, String actor, boolean isAdmin) {
    ObjectNode c = challenge(challengeId);
    ReadinessFacts f = facts(c);
    Map<String, Object> report = ReadinessEngine.evaluate(f);
    Map<String, Object> req = requirement(report, code);
    String kind = (String) req.get("kind");
    if ("auto".equals(kind)) {
      throw new IllegalArgumentException("\"" + req.get("title") + "\" is verified automatically from data and checks; "
          + "it cannot be signed off by hand.");
    }
    boolean restricted = Boolean.TRUE.equals(req.get("restricted"));
    boolean statutory = Boolean.TRUE.equals(req.get("statutory"));
    String me = lower(actor);
    if (restricted && !isAdmin) {
      throw new SecurityException("Only an administrator may sign off \"" + req.get("title") + "\".");
    }
    if (restricted && f.ownerEmails.contains(me)) {
      throw new SecurityException("A host may not approve their own challenge's restricted items.");
    }
    if (!"verified".equals(decision) && !"rejected".equals(decision)) {
      throw new IllegalArgumentException("Decision must be verified or rejected.");
    }
    // A tick is a consent: no reference number is asked for.
    if ("rejected".equals(decision) && blank(note)) {
      throw new IllegalArgumentException("Say why it is rejected.");
    }
    String hash = (String) req.get("config_hash");
    if ("verified".equals(decision)) {
      // Would the data allow sign-off? Try it.
      ObjectNode trial = mapper.createObjectNode();
      trial.put("status", "verified");
      trial.put("config_hash", hash);
      f.approvals.put(code, trial);
      Map<String, Object> after = requirement(ReadinessEngine.evaluate(f), code);
      if (!"manually_verified".equals(after.get("status"))) {
        throw new IllegalArgumentException("It cannot be signed off yet: " + after.get("detail"));
      }
    }
    ObjectNode a = mapper.createObjectNode();
    a.put("code", code);
    a.put("status", decision);
    a.put("by", me);
    a.put("by_admin", isAdmin);
    a.put("at", Instant.now().toString());
    a.put("note", nz(note));
    a.put("evidence_ref", nz(evidenceRef));
    a.put("config_hash", hash);
    save("approval", "approval:" + challengeId + ":" + code, challengeId, a, actor);
    audit(challengeId, "approval_" + decision, Map.of("code", code, "evidence_ref", nz(evidenceRef),
        "config_hash", hash), actor);
  }

  static Map<String, Object> requirement(Map<String, Object> report, String code) {
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> reqs = (List<Map<String, Object>>) report.get("requirements");
    return reqs.stream().filter(r -> code.equals(r.get("code"))).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown requirement " + code));
  }

  // ═══════════════════════════════ checks ═════════════════════════════════

  /** Runs the safe technical readiness checks and stores their evidence. */
  public Map<String, Object> runChecks(String challengeId, String actor) {
    ObjectNode c = challenge(challengeId);
    if (checks == null) throw new IllegalStateException("Readiness checks are not available.");
    Map<String, Object> report = ReadinessEngine.evaluate(facts(c));
    @SuppressWarnings("unchecked")
    Map<String, Object> attrs = (Map<String, Object>) report.get("attributes");
    List<ReadinessChecks.Result> run = checks.run(c, Boolean.TRUE.equals(attrs.get("paid")),
        Boolean.TRUE.equals(attrs.get("video")), Boolean.TRUE.equals(attrs.get("public_voting")));
    String hash = ReadinessEngine.techHash(c);
    List<Map<String, Object>> out = new ArrayList<>();
    for (ReadinessChecks.Result r : run) {
      ObjectNode e = mapper.createObjectNode();
      e.put("check", r.key());
      e.put("passed", r.passed());
      e.put("detail", r.detail());
      e.put("checked_at", Instant.now().toString());
      e.put("config_hash", hash);
      e.put("by", actor);
      save("evidence", "evidence:" + challengeId + ":" + r.key(), challengeId, e, actor);
      out.add(Map.of("check", r.key(), "passed", r.passed(), "detail", r.detail()));
    }
    audit(challengeId, "checks_run", Map.of("results", out), actor);
    Map<String, Object> rep = record(challengeId, actor, "checks");
    Map<String, Object> res = new LinkedHashMap<>();
    res.put("checks", out);
    res.put("report", rep);
    return res;
  }

  // ═══════════════════════════════ judges ═════════════════════════════════

  /** Eligible approved judges for the challenge, ranked, with the workload behind the panel size. */
  public Map<String, Object> suggestJudges(String challengeId) {
    ObjectNode c = challenge(challengeId);
    Shared sh = new Shared();
    ReadinessFacts f = facts(c, sh);
    JudgeMatcher.Profile p = ReadinessEngine.profile(f);
    List<JudgeMatcher.Candidate> pool = sh.roster().stream()
        .filter(j -> Set.of("active", "inactive").contains(nz(j.getStatus())))
        .map(j -> candidate(j, challengeId, sh)).toList();
    Map<String, Object> ranked = JudgeMatcher.rank(pool, p);
    Map<String, Object> workload = ReadinessEngine.workload(f);
    long accepted = f.panel.stream().filter(j -> "accepted".equals(j.panelStatusHere())).count();
    long pending = f.panel.stream().filter(j -> "pending".equals(j.panelStatusHere())).count();
    int required = (int) Math.max(Math.max(1, c.path("judges_required").asInt(3)), (Long) workload.get("min_judges"));
    Map<String, Object> out = new LinkedHashMap<>(ranked);
    out.put("workload", workload);
    out.put("required", required);
    out.put("accepted", accepted);
    out.put("pending", pending);
    out.put("to_invite", Math.max(0, required - accepted - pending));
    return out;
  }

  /**
   * Invites judges. With {@code emails} empty, invites the best eligible
   * matches until the panel has as many live invitations as required. Every
   * email must be on the eligible list: an ineligible judge is refused with
   * the reason.
   */
  @SuppressWarnings("unchecked")
  public Map<String, Object> inviteJudges(String challengeId, List<String> emails, String actor) {
    if (judging == null) throw new IllegalStateException("Judging is not available.");
    Map<String, Object> s = suggestJudges(challengeId);
    List<Map<String, Object>> eligible = (List<Map<String, Object>>) s.get("eligible");
    List<Map<String, Object>> excluded = (List<Map<String, Object>>) s.get("excluded");
    List<String> pick = new ArrayList<>();
    if (emails == null || emails.isEmpty()) {
      int n = ((Number) s.get("to_invite")).intValue();
      for (Map<String, Object> e : eligible) {
        if (pick.size() >= n) break;
        pick.add((String) e.get("email"));
      }
    } else {
      for (String raw : emails) {
        String e = lower(raw);
        boolean ok = eligible.stream().anyMatch(m -> e.equals(m.get("email")));
        if (!ok) {
          String why = excluded.stream().filter(m -> e.equals(m.get("email"))).findFirst()
              .map(m -> String.join("; ", (List<String>) m.get("blocked_by"))).orElse("not on the approved judge register");
          throw new IllegalArgumentException(e + " cannot be invited: " + why + ".");
        }
        pick.add(e);
      }
    }
    List<String> invited = new ArrayList<>();
    List<String> failed = new ArrayList<>();
    for (String e : pick) {
      try {
        judging.invite(challengeId, e, actor);
        invited.add(e);
      } catch (IllegalArgumentException ex) {
        failed.add(e + ": " + ex.getMessage());
      }
    }
    audit(challengeId, "judges_invited", Map.of("invited", invited, "failed", failed,
        "mode", emails == null || emails.isEmpty() ? "auto" : "selected"), actor);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("invited", invited);
    out.put("failed", failed);
    out.put("report", record(challengeId, actor, "judges"));
    return out;
  }

  // ═══════════════════════════════ platform ═══════════════════════════════

  public List<JsonNode> platformNodes() {
    List<JsonNode> out = new ArrayList<>();
    for (ReadinessRecordEntity r : records.findByKind("platform")) {
      JsonNode n = read(r.getContent());
      if (n instanceof ObjectNode o) {
        o.put("id", r.getId());
        out.add(o);
      }
    }
    return out;
  }

  /** Creates or updates a platform record; approval fields can only be set through {@link #approvePlatform}. */
  public JsonNode savePlatform(Map<String, Object> body, String actor) {
    String type = str(body.get("type"));
    if (!PLATFORM_TYPES.containsKey(type)) throw new IllegalArgumentException("Unknown platform record type: " + type);
    String id = str(body.get("id"));
    ObjectNode n;
    boolean creating = id.isEmpty();
    if (creating) {
      id = "platform:" + type + ":" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
      n = mapper.createObjectNode();
      n.put("created_at", Instant.now().toString());
      n.put("created_by", actor);
    } else {
      ReadinessRecordEntity e = records.findById(id).filter(r -> "platform".equals(r.getKind()))
          .orElseThrow(() -> new IllegalArgumentException("Platform record not found."));
      n = (ObjectNode) read(e.getContent());
      if (!type.equals(n.path("type").asText())) throw new IllegalArgumentException("A record cannot change type.");
    }
    ObjectNode before = n.deepCopy();
    for (var en : body.entrySet()) {
      String k = en.getKey();
      if (Set.of("id", "approved_by", "approved_at", "created_at", "created_by", "session_token", "action").contains(k)) continue;
      n.set(k, mapper.valueToTree(en.getValue()));
    }
    n.put("type", type);
    if (!creating && !before.equals(n)) {
      // A changed record needs approving again.
      boolean material = false;
      for (var it = n.fields(); it.hasNext(); ) {
        var e = it.next();
        if (Set.of("approved_by", "approved_at", "updated_at").contains(e.getKey())) continue;
        if (!e.getValue().equals(before.get(e.getKey()))) material = true;
      }
      if (material) {
        n.remove("approved_by");
        n.remove("approved_at");
      }
    }
    n.put("updated_at", Instant.now().toString());
    save("platform", id, null, n, actor);
    audit(null, creating ? "platform_created" : "platform_updated", Map.of("id", id, "type", type), actor);
    n.put("id", id);
    reassessUpcoming(actor, "platform:" + type);
    return n;
  }

  public JsonNode approvePlatform(String id, String actor) {
    ReadinessRecordEntity e = records.findById(id).filter(r -> "platform".equals(r.getKind()))
        .orElseThrow(() -> new IllegalArgumentException("Platform record not found."));
    ObjectNode n = (ObjectNode) read(e.getContent());
    n.put("approved_by", lower(actor));
    n.put("approved_at", Instant.now().toString());
    save("platform", id, null, n, actor);
    audit(null, "platform_approved", Map.of("id", id, "type", n.path("type").asText()), actor);
    reassessUpcoming(actor, "platform_approved");
    n.put("id", id);
    return n;
  }

  public void retirePlatform(String id, String actor) {
    ReadinessRecordEntity e = records.findById(id).filter(r -> "platform".equals(r.getKind()))
        .orElseThrow(() -> new IllegalArgumentException("Platform record not found."));
    ObjectNode n = (ObjectNode) read(e.getContent());
    n.put("status", "retired");
    n.put("retired_at", Instant.now().toString());
    save("platform", id, null, n, actor);
    audit(null, "platform_retired", Map.of("id", id), actor);
    reassessUpcoming(actor, "platform_retired");
  }

  /** Re-evaluates every upcoming or live challenge (a platform record changed). Returns how many. */
  public int reassessUpcoming(String actor, String trigger) {
    Shared sh = new Shared();
    int n = 0;
    LocalDate today = LocalDate.now(ZONE);
    for (ObjectNode c : sh.challenges()) {
      if (!upcoming(c, today)) continue;
      try {
        record(c, actor, trigger, sh);
        n++;
      } catch (Exception e) {
        log.warn("Readiness reassessment of {} failed: {}", c.path("id").asText(), e.getMessage());
      }
    }
    return n;
  }

  static boolean upcoming(JsonNode c, LocalDate today) {
    if (!OPEN_STATUSES.contains(c.path("status").asText())) return false;
    LocalDate end = ReadinessEngine.date(c.path("voting_end_date").asText(""));
    if (end == null) end = ReadinessEngine.date(c.path("end_date").asText(""));
    return end == null || !end.isBefore(today);
  }

  // ═══════════════════════════════ weights ════════════════════════════════

  public Map<String, Integer> weights() {
    Map<String, Integer> w = new LinkedHashMap<>(ReadinessEngine.DEFAULT_WEIGHTS);
    records.findById("config:weights").ifPresent(r -> read(r.getContent()).fields()
        .forEachRemaining(e -> {
          if (w.containsKey(e.getKey())) w.put(e.getKey(), e.getValue().asInt(w.get(e.getKey())));
        }));
    return w;
  }

  public Map<String, Integer> saveWeights(Map<String, Object> given, String actor) {
    ObjectNode n = mapper.createObjectNode();
    int total = 0;
    for (String k : ReadinessEngine.DEFAULT_WEIGHTS.keySet()) {
      int v = (int) Calculators.toLong(given.getOrDefault(k, ReadinessEngine.DEFAULT_WEIGHTS.get(k)));
      if (v < 0 || v > 100) throw new IllegalArgumentException("Weights must be between 0 and 100.");
      n.put(k, v);
      total += v;
    }
    if (total != 100) throw new IllegalArgumentException("Category weights must add up to 100 (they add up to " + total + ").");
    save("config", "config:weights", null, n, actor);
    audit(null, "weights_changed", mapper.convertValue(n, Map.class), actor);
    reassessUpcoming(actor, "weights");
    return weights();
  }

  // ═══════════════════════════════ acceptance ═════════════════════════════

  /** Records that the actor accepted a policy version for a challenge (e.g. the host agreement). */
  public Map<String, Object> acceptPolicy(String challengeId, String key, String actor) {
    JsonNode policy = platformNodes().stream()
        .filter(p -> "policy".equals(p.path("type").asText()) && key.equals(p.path("policy_key").asText())
            && !"retired".equals(p.path("status").asText()))
        .findFirst().orElseThrow(() -> new IllegalArgumentException("No current " + key + " policy."));
    ObjectNode a = mapper.createObjectNode();
    a.put("policy_key", key);
    a.put("version", policy.path("version").asText(""));
    a.put("accepted_by", lower(actor));
    a.put("accepted_at", Instant.now().toString());
    save("acceptance", "acceptance:" + challengeId + ":" + key, challengeId, a, actor);
    audit(challengeId, "policy_accepted", Map.of("policy_key", key, "version", a.path("version").asText()), actor);
    return record(challengeId, actor, "acceptance");
  }

  // ═══════════════════════════════ reads ══════════════════════════════════

  public List<JsonNode> list(String kind, String challengeId) {
    List<ReadinessRecordEntity> rows = challengeId == null ? records.findByKind(kind)
        : records.findByKindAndChallenge(kind, challengeId);
    List<JsonNode> out = new ArrayList<>();
    for (ReadinessRecordEntity r : rows) {
      JsonNode n = read(r.getContent());
      if (n instanceof ObjectNode o) {
        o.put("id", r.getId());
        out.add(o);
      }
    }
    return out;
  }

  public List<Map<String, Object>> auditTrail(String challengeId, int limit) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (ReadinessAuditEntity a : audits.findRecent(challengeId, Limit.of(Math.max(1, Math.min(500, limit))))) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", a.getId());
      m.put("event", a.getEvent());
      m.put("detail", read(a.getDetail()));
      m.put("actor", a.getActor());
      m.put("at", a.getCreatedDate() == null ? null : a.getCreatedDate().toString());
      out.add(m);
    }
    return out;
  }

  public void markNotificationRead(String id, String actor) {
    ReadinessRecordEntity e = records.findById(id).filter(r -> "notification".equals(r.getKind()))
        .orElseThrow(() -> new IllegalArgumentException("Notification not found."));
    ObjectNode n = (ObjectNode) read(e.getContent());
    n.put("read", true);
    save("notification", id, e.getChallengeId(), n, actor);
  }

  /**
   * One row per upcoming or live challenge, plus problems shared by several
   * of them. {@code visible} limits the rows (a host sees only their own).
   */
  @SuppressWarnings("unchecked")
  public Map<String, Object> dashboard(Map<String, Object> filters, java.util.function.Predicate<JsonNode> visible) {
    Shared sh = new Shared();
    LocalDate today = LocalDate.now(ZONE);
    String fStatus = str(filters.get("status"));
    String fAttr = str(filters.get("attribute"));
    String fSearch = lower(str(filters.get("search")));
    boolean onlyBlocked = Boolean.TRUE.equals(filters.get("blocked_only")) || "true".equals(str(filters.get("blocked_only")));
    int within = (int) Calculators.toLong(filters.get("opens_within_days"));
    List<Map<String, Object>> rows = new ArrayList<>();
    Map<String, Map<String, Object>> shared = new LinkedHashMap<>();
    for (ObjectNode c : sh.challenges()) {
      if (!upcoming(c, today) || !visible.test(c)) continue;
      if (!fStatus.isEmpty() && !fStatus.equals(c.path("status").asText())) continue;
      if (!fSearch.isEmpty() && !lower(c.path("title").asText()).contains(fSearch)) continue;
      LocalDate start = ReadinessEngine.date(c.path("start_date").asText(""));
      if (within > 0 && (start == null || ChronoUnit.DAYS.between(today, start) > within)) continue;
      Map<String, Object> report;
      try {
        report = ReadinessEngine.evaluate(facts(c, sh));
      } catch (Exception e) {
        log.warn("Dashboard evaluation of {} failed", c.path("id").asText(), e);
        continue;
      }
      Map<String, Object> attrs = (Map<String, Object>) report.get("attributes");
      if (!fAttr.isEmpty() && !Boolean.TRUE.equals(attrs.get(fAttr))) continue;
      List<Map<String, Object>> blockers = (List<Map<String, Object>>) report.get("blockers");
      if (onlyBlocked && blockers.isEmpty()) continue;
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", c.path("id").asText());
      row.put("title", c.path("title").asText());
      row.put("status", c.path("status").asText());
      row.put("start_date", c.path("start_date").asText(null));
      row.put("days_to_open", start == null ? null : ChronoUnit.DAYS.between(today, start));
      for (String k : List.of("overall_percent", "current_stage", "current_stage_label", "permitted_stage",
          "permitted_stage_label", "can_advance", "next_stage", "blocker_count", "warning_count", "grandfathered",
          "categories", "next_actions", "attributes")) {
        row.put(k, report.get(k));
      }
      row.put("blockers", blockers.stream().map(b -> Map.of("code", b.get("code"), "title", b.get("title"),
          "status", b.get("status"), "stage", b.get("stage"))).toList());
      rows.add(row);
      for (Map<String, Object> b : blockers) {
        Map<String, Object> g = shared.computeIfAbsent((String) b.get("code"), k -> {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("code", k);
          m.put("title", b.get("title"));
          m.put("category", b.get("category"));
          m.put("count", 0);
          m.put("challenges", new ArrayList<Map<String, Object>>());
          return m;
        });
        g.put("count", (Integer) g.get("count") + 1);
        ((List<Map<String, Object>>) g.get("challenges")).add(Map.of("id", c.path("id").asText(),
            "title", c.path("title").asText()));
      }
    }
    rows.sort(Comparator.comparing((Map<String, Object> r) -> r.get("days_to_open") == null
        ? Long.MAX_VALUE : ((Number) r.get("days_to_open")).longValue()));
    List<Map<String, Object>> sharedList = shared.values().stream()
        .filter(g -> (Integer) g.get("count") > 1)
        .sorted(Comparator.comparing((Map<String, Object> g) -> -(Integer) g.get("count"))).toList();
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("challenges", rows);
    out.put("shared_problems", sharedList);
    out.put("weights", sh.weights);
    out.put("rules_version", ReadinessEngine.RULES_VERSION);
    return out;
  }

  /**
   * The public Coming Soon preview: only what a person approved. Empty when
   * the challenge is not in a pre-launch stage or its preview is not approved
   * for the current content. A prize appears only when its funding is
   * verified; judges only once they have accepted.
   */
  @SuppressWarnings("unchecked")
  public Optional<Map<String, Object>> publicPreview(String challengeId) {
    Optional<ObjectNode> found = catalog.getFull(challengeId);
    if (found.isEmpty()) return Optional.empty();
    ObjectNode c = found.get();
    Stage stage = Stage.forStatus(c.path("status").asText(), c.path("readiness_stage").asText(""));
    if (stage.ordinal() < Stage.COMING_SOON.ordinal() || stage.ordinal() > Stage.REGISTRATION_OPEN.ordinal()) {
      return Optional.empty();
    }
    ReadinessFacts f = facts(c);
    Map<String, Object> report = ReadinessEngine.evaluate(f);
    Map<String, Object> preview = requirement(report, "marketing.preview");
    if (!Set.of("auto_verified", "manually_verified").contains(String.valueOf(preview.get("status")))) {
      return Optional.empty();
    }
    JsonNode p = c.path("readiness").path("marketing").path("preview");
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", c.path("id").asText());
    out.put("stage", stage.code());
    out.put("stage_label", stage.label());
    out.put("title", c.path("title").asText());
    // The form no longer asks for a headline or blurb: they come from the
    // challenge itself. One typed in before is still used.
    String headline = p.path("headline").asText("").trim();
    if (headline.isEmpty()) headline = c.path("title").asText("").trim();
    if (headline.isEmpty()) headline = c.path("theme").asText("");
    String blurb = p.path("blurb").asText("").trim();
    if (blurb.isEmpty()) blurb = c.path("description").asText("").trim();
    if (blurb.length() > 400) blurb = blurb.substring(0, 397).trim() + "…";
    out.put("headline", headline);
    out.put("blurb", blurb);
    out.put("category", c.path("category").asText());
    out.put("cover_image", c.path("cover_image").asText(""));
    out.put("cover_video", c.path("cover_video").asText(""));
    out.put("opens", c.path("start_date").asText(null));
    out.put("closes", c.path("end_date").asText(null));
    out.put("divisions", c.path("age_divisions"));
    Map<String, Object> prize = requirement(report, "finance.prize_funding");
    // Shown by default; only prizes whose funding was ticked as confirmed.
    if (p.path("show_prize").asBoolean(true) && "manually_verified".equals(prize.get("status"))) {
      List<Map<String, Object>> prizes = new ArrayList<>();
      for (JsonNode pr : c.path("readiness").path("finance").path("prizes")) {
        if ("confirmed".equals(pr.path("funding_status").asText())) {
          prizes.add(Map.of("label", pr.path("label").asText("Prize"), "amount_cents", pr.path("amount_cents").asLong(0)));
        }
      }
      out.put("prizes", prizes);
    }
    if (p.path("show_judges").asBoolean(true)) {
      out.put("judges", f.panel.stream().filter(j -> "accepted".equals(j.panelStatusHere()))
          .map(JudgeMatcher.Candidate::name).toList());
    }
    return Optional.of(out);
  }

  /** The readiness settings block of a challenge, saved without touching its other fields. */
  public Map<String, Object> saveConfig(String challengeId, JsonNode readiness, String actor) {
    if (readiness == null || !readiness.isObject()) throw new IllegalArgumentException("readiness must be an object.");
    challenge(challengeId);
    catalog.updateSetting(challengeId, "readiness", readiness, actor);
    return record(challengeId, actor, "config");
  }

  // ═══════════════════════════════ schedule ═══════════════════════════════

  /** The daily pass: insurance reminders, then every upcoming challenge re-evaluated. */
  public Map<String, Object> dailyRun(String actor) {
    int reminders = insuranceReminders(actor);
    int evaluated = reassessUpcoming(actor, "daily");
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("insurance_reminders", reminders);
    out.put("challenges_evaluated", evaluated);
    return out;
  }

  /** Renewal tasks and notices 60, 30, 14 and 7 days before an insurance policy expires, once each. */
  public int insuranceReminders(String actor) {
    LocalDate today = LocalDate.now(ZONE);
    int n = 0;
    for (JsonNode p : platformNodes()) {
      if (!"insurance".equals(p.path("type").asText()) || "retired".equals(p.path("status").asText())) continue;
      LocalDate exp = ReadinessEngine.date(p.path("expires_on").asText(""));
      if (exp == null) continue;
      long days = ChronoUnit.DAYS.between(today, exp);
      Integer threshold = null;
      if (days < 0) threshold = 0;
      else for (int t : INSURANCE_REMINDER_DAYS) if (days <= t) threshold = t;
      if (threshold == null) continue;
      String id = "task:platform:" + p.path("id").asText() + ":" + threshold;
      if (records.existsById(id)) continue;
      ObjectNode t = mapper.createObjectNode();
      t.put("code", "insurance.renewal");
      t.put("title", (threshold == 0 ? "Insurance EXPIRED: " : "Renew insurance (" + threshold + " days): ")
          + p.path("policy_type").asText("").replace('_', ' ') + " " + p.path("policy_number").asText(""));
      t.put("action", "Renew the policy and record the new expiry in the insurance register.");
      t.put("critical", threshold <= 14);
      t.put("due", exp.toString());
      t.put("owner", "legal");
      t.put("status", "open");
      t.put("opened_at", Instant.now().toString());
      t.put("platform_record", p.path("id").asText());
      save("task", id, null, t, actor);
      ObjectNode note = mapper.createObjectNode();
      note.put("severity", threshold <= 14 ? "critical" : "warning");
      note.put("title", t.path("title").asText());
      note.put("body", "Expires " + exp + ". Challenges relying on it will be blocked from Registration Open until renewed.");
      note.put("created_at", Instant.now().toString());
      note.put("read", false);
      save("notification", "notification:platform:" + p.path("id").asText() + ":" + threshold, null, note, actor);
      audit(null, "insurance_reminder", Map.of("policy", p.path("id").asText(), "days", days, "threshold", threshold), actor);
      n++;
    }
    return n;
  }

  /**
   * The migration pass for existing competitions: grandfathers every one
   * already live, evaluates every draft, and reports what it did. Changes no
   * challenge's status, dates or settings.
   */
  public Map<String, Object> migrate(String actor) {
    Shared sh = new Shared();
    List<Map<String, Object>> grandfathered = new ArrayList<>();
    List<Map<String, Object>> drafts = new ArrayList<>();
    int skipped = 0;
    for (ObjectNode c : sh.challenges()) {
      String status = c.path("status").asText();
      if (!OPEN_STATUSES.contains(status)) {
        skipped++;
        continue;
      }
      boolean gf = ensureGrandfather(c, actor);
      Map<String, Object> report = record(c, actor, "migration", sh);
      Map<String, Object> row = Map.of("id", c.path("id").asText(), "title", c.path("title").asText(),
          "status", status, "overall_percent", report.get("overall_percent"),
          "blockers", report.get("blocker_count"));
      if (gf) grandfathered.add(row); else drafts.add(row);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("grandfathered", grandfathered);
    out.put("drafts_evaluated", drafts);
    out.put("closed_or_archived_skipped", skipped);
    out.put("note", "No challenge's status, dates or settings were changed. Grandfathered challenges keep running; "
        + "their gates are advisory and every transition is audit-logged.");
    audit(null, "migration_run", Map.of("grandfathered", grandfathered.size(), "drafts", drafts.size()), actor);
    return out;
  }

  // ═══════════════════════════════ helpers ════════════════════════════════

  void save(String kind, String id, String challengeId, JsonNode content, String actor) {
    ReadinessRecordEntity e = records.findById(id).orElseGet(ReadinessRecordEntity::new);
    e.setId(id);
    e.setKind(kind);
    e.setChallengeId(challengeId);
    e.setContent(content.toString());
    e.setUpdatedBy(actor);
    e.setUpdatedDate(Instant.now());
    records.save(e);
  }

  void audit(String challengeId, String event, Object detail, String actor) {
    try {
      ReadinessAuditEntity a = new ReadinessAuditEntity();
      a.setChallengeId(challengeId);
      a.setEvent(event);
      a.setDetail(mapper.writeValueAsString(detail));
      a.setActor(actor);
      a.setCreatedDate(Instant.now());
      audits.save(a);
    } catch (Exception e) {
      log.warn("Readiness audit '{}' failed: {}", event, e.getMessage());
    }
  }

  JsonNode read(String raw) {
    if (raw == null || raw.isBlank()) return mapper.createObjectNode();
    try {
      return mapper.readTree(raw);
    } catch (Exception e) {
      return mapper.createObjectNode();
    }
  }

  static String gfId(String challengeId) {
    return "grandfather:" + challengeId;
  }

  @SuppressWarnings("unchecked")
  static List<String> strings(Object o) {
    if (o instanceof List<?> l) return l.stream().map(String::valueOf).toList();
    if (o instanceof ArrayNode a) {
      List<String> out = new ArrayList<>();
      a.forEach(n -> out.add(n.asText()));
      return out;
    }
    return List.of();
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

  static boolean blank(String s) {
    return s == null || s.isBlank();
  }

  static String cap(String s, int n) {
    return s.length() > n ? s.substring(0, n) : s;
  }
}
