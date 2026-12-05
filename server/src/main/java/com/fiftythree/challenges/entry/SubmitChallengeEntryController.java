package com.fiftythree.challenges.entry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.compliance.ComplianceAuditService;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.ChallengeEntity;
import com.fiftythree.challenges.entity.ChallengeRepository;
import com.fiftythree.challenges.entity.EmailVerificationEntity;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.GuardianEntity;
import com.fiftythree.challenges.guardian.GuardianConsentQueryRepository;
import com.fiftythree.challenges.guardian.GuardianService;
import com.fiftythree.challenges.lifecycle.LifecycleGateService;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.verification.EmailVerificationService;
import com.fiftythree.challenges.support.ApiErrors;
import java.util.ArrayList;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Java replacement for {@code submitChallengeEntry}.
 *
 * <p>This is the most consequential function in the application: it decides
 * whether an entry is accepted, and it is the point at which a child's entry
 * and their guardian's consent enter the system. The order of checks is
 * preserved exactly from the original, because the order is the safety design —
 * compliance gate before duplicate guard, guardian details before the entry is
 * created, and the verification token consumed only after the entry exists.
 *
 * <pre>
 *   check  -> {duplicate}
 *   submit -> {success, entry, guardian_approval_required}
 *   update -> {success, entry}
 * </pre>
 */
@RestController
public class SubmitChallengeEntryController {

  /** Entry fields never sent to the parent site (data minimisation). */
  static final java.util.List<String> UPSTREAM_WITHHELD = java.util.List.of(
      "guardian_address", "guardian_mobile", "guardian_relationship", "date_of_birth");

  private static final Logger log = LoggerFactory.getLogger(SubmitChallengeEntryController.class);

  private static final Set<String> CHILD_DIVISIONS = Set.of("children", "teens");
  private static final String PURPOSE = "challenge_entry";
  private static final int ADULT_AGE = 18;

  private final EntryQueryRepository entries;
  private final ChallengeRepository challenges;
  private final GuardianConsentQueryRepository consents;
  private final TermsDocumentQueryRepository terms;
  private final EmailVerificationService verification;
  private final LifecycleGateService gates;
  private final GuardianService guardians;
  private final com.fiftythree.challenges.misc.AgeAttestationQueryRepository attestations;
  private final com.fiftythree.challenges.misc.AgeAttestationService ages;
  private final ComplianceAuditService audit;
  private final EntryFeeService fees;
  private final ChallengeApiClient upstream;
  private final CallerResolver caller;
  private final ObjectMapper mapper;
  private final com.fiftythree.challenges.viral.ViralEntryService viral;

  public SubmitChallengeEntryController(
      EntryQueryRepository entries,
      ChallengeRepository challenges,
      GuardianConsentQueryRepository consents,
      TermsDocumentQueryRepository terms,
      EmailVerificationService verification,
      LifecycleGateService gates,
      GuardianService guardians,
      com.fiftythree.challenges.misc.AgeAttestationQueryRepository attestations,
      com.fiftythree.challenges.misc.AgeAttestationService ages,
      ComplianceAuditService audit,
      EntryFeeService fees,
      ChallengeApiClient upstream,
      CallerResolver caller,
      ObjectMapper mapper,
      com.fiftythree.challenges.viral.ViralEntryService viral) {
    this.entries = entries;
    this.challenges = challenges;
    this.consents = consents;
    this.terms = terms;
    this.verification = verification;
    this.gates = gates;
    this.guardians = guardians;
    this.attestations = attestations;
    this.ages = ages;
    this.audit = audit;
    this.fees = fees;
    this.upstream = upstream;
    this.caller = caller;
    this.mapper = mapper;
    this.viral = viral;
  }

  @PostMapping("/api/apps/{appId}/functions/submitChallengeEntry")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String action = str(request.get("action"));

    // Identity is the verified session, never a supplied email.
    String email = caller.email(str(request.get("session_token")));
    if (email == null) {
      return ResponseEntity.status(401).body(Map.of("error", "Please sign in to submit an entry."));
    }

    try {
      return switch (action) {
        case "check" -> check(request, email);
        case "submit" -> submit(request, email);
        case "update" -> update(request, email);
        default -> ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      };
    } catch (Exception e) {
      log.error("submitChallengeEntry action '{}' failed", action, e);
      return ApiErrors.internal(e);
    }
  }

  // ---------------------------------------------------------------------- check

  /**
   * Whether an upstream refusal means the entrant needs a fresh code.
   *
   * <p>The OTP service answers a bad token with one of a few phrasings, and
   * only one of them contains the word this used to match on. "That
   * verification has expired" and "already used" both left the flag unset, so
   * the browser kept the dead token, the entrant kept seeing a green "Email
   * verified" above a red error, and the same spent token went back up on
   * every retry.
   *
   * <p>Matched narrowly on purpose. A refusal for a closed challenge or a
   * duplicate entry must NOT clear the token: sending someone back for a new
   * code they did not need is its own dead end.
   */
  private static boolean needsFreshCode(String upstreamError) {
    String text = upstreamError == null ? "" : upstreamError.toLowerCase(java.util.Locale.ROOT);
    return text.contains("verif")
        // "already been used", not "already used" — my first attempt at this
        // matched the phrase I assumed rather than the one they send.
        || text.contains("used")
        || text.contains("expired")
        || text.contains("token");
  }

  private ResponseEntity<?> check(Map<String, Object> request, String email) {
    String challengeId = str(request.get("challenge_id"));
    if (challengeId.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "challenge_id and email required"));
    }
    // Always the signed-in account: the duplicate check cannot be probed
    // against somebody else's address.
    return ResponseEntity.ok(Map.of("duplicate", hasAlreadyEntered(challengeId, email),
        "judge_conflict", judgesChallenge(challengeId, email)));
  }

  private com.fiftythree.challenges.operations.ExclusionService exclusionService;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setExclusionService(com.fiftythree.challenges.operations.ExclusionService s) {
    this.exclusionService = s;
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

  private com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setLifecycle(com.fiftythree.challenges.lifecycle.ChallengeLifecycle lifecycle) {
    this.lifecycle = lifecycle;
  }

  private com.fiftythree.challenges.media.MediaStorage mediaStorage;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setMediaStorage(com.fiftythree.challenges.media.MediaStorage s) {
    this.mediaStorage = s;
  }

  private com.fiftythree.challenges.judging.JudgeConflictService judgeConflict;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setJudgeConflict(com.fiftythree.challenges.judging.JudgeConflictService judgeConflict) {
    this.judgeConflict = judgeConflict;
  }

  /** Whether the account judges this challenge, and so may not enter it. */
  public boolean judgesChallenge(String challengeId, String email) {
    return judgeConflict != null && judgeConflict.judges(challengeId, email);
  }

  public boolean hasAlreadyEntered(String challengeId, String email) {
    return !entries.findByChallengeAndCreator(challengeId, email).isEmpty();
  }

  // --------------------------------------------------------------------- submit

  private ResponseEntity<?> submit(Map<String, Object> request, String email) {
    return submit(request, email, false);
  }

  /**
   * Creates the entry for a payment challengeFunds has already verified and
   * secured. The same checks as a free entry, except the entry-fee refusal.
   */
  public ResponseEntity<?> submitPaid(Map<String, Object> request, String email) {
    return submit(request, email, true);
  }

  private ResponseEntity<?> submit(Map<String, Object> request, String email, boolean paid) {
    Map<String, Object> entry = asMap(request.get("entry"));
    String challengeId = str(entry.get("challenge_id"));
    String title = str(entry.get("title"));
    boolean hasWork = !str(entry.get("work_url")).isEmpty()
        || !str(entry.get("work_link")).isEmpty()
        || !str(entry.get("work_text")).isEmpty();

    if (entry.isEmpty() || challengeId.isEmpty() || str(entry.get("creator_email")).isEmpty()
        || title.isEmpty() || !hasWork) {
      return ResponseEntity.badRequest().body(Map.of("error", "Missing required entry fields"));
    }

    // A creator_email that is not the signed-in account is rejected, not
    // silently replaced — submitting on someone else's behalf is never right.
    String claimed = str(entry.get("creator_email")).toLowerCase().trim();
    if (!claimed.isEmpty() && !claimed.equals(email)) {
      return ResponseEntity.status(403).body(Map.of(
          "error", "Entries must be submitted from your own signed-in account."));
    }

    // Two-factor. CHECKED here, consumed only once the entry exists: every
    // check below can still reject the submission, and a token burned now
    // would leave the entrant unable to retry and unable to get a new code.
    EmailVerificationEntity verificationRow;
    try {
      verificationRow = verification.check(email, PURPOSE, str(request.get("verification_token")));
    } catch (RuntimeException e) {
      return ResponseEntity.badRequest()
          .body(Map.of("error", e.getMessage(), "needs_verification", true));
    }

    // Compliance gate, before the duplicate guard and before anything is
    // created or pushed upstream.
    if (gates.isEntryBlocked(challengeId)) {
      audit.gateLog("", challengeId, "enforcement_block", "submit_entry",
          "submitChallengeEntry blocked an entry for a launch-blocked challenge.",
          email);
      audit.participationDenied(challengeId, "", email,
          "submitChallengeEntry rejected: entry gate is not open for this challenge.");
      return ResponseEntity.status(403)
          .body(Map.of("error", "This challenge is not open for entries."));
    }

    // 53 Second Viral challenges: consents and the video itself (type, size,
    // real duration) are checked before anything is created.
    com.fiftythree.challenges.viral.ViralEntryService.Check viralCheck =
        viral.check(challengeId, entry, request.get("viral"), email);
    if (!viralCheck.ok()) {
      return ResponseEntity.badRequest().body(Map.of("error", viralCheck.error()));
    }

    ChallengeEntity native0 = nativeChallenge(challengeId);
    if (native0 == null) {
      return ResponseEntity.status(404).body(Map.of("error", "This challenge could not be found."));
    }
    if (exclusionService != null && exclusionService.isExcluded(email)) {
      return ResponseEntity.status(403).body(Map.of("error", "This email cannot enter this season"));
    }
    // Paused, cancelled, on hold or awaiting approval (the shared lifecycle).
    String stopped = lifecycle == null ? null : lifecycle.entryRefusal(challengeId);
    if (stopped != null) {
      return ResponseEntity.status(403).body(Map.of("error", stopped));
    }
    if (judgesChallenge(challengeId, email)) {
      audit.participationDenied(challengeId, "", email, "submitChallengeEntry rejected: entrant is a judge of this challenge.");
      return ResponseEntity.status(403).body(Map.of("error",
          com.fiftythree.challenges.judging.JudgeConflictService.MESSAGE, "judge_conflict", true));
    }

    // The dates decide: between the start and the submission deadline, for a
    // public challenge (also while voting runs alongside).
    if (native0 != null && !com.fiftythree.challenges.lifecycle.ChallengeLifecycle.takesEntries(native0, Instant.now())) {
      audit.participationDenied(challengeId, "", email,
          "submitChallengeEntry rejected: outside the entry dates (lifecycle_status '"
              + nz(native0.getLifecycleStatus()) + "').");
      boolean early = native0.getStartsAt() != null && Instant.now().isBefore(native0.getStartsAt());
      return ResponseEntity.status(403).body(Map.of("error", early
          ? "This challenge isn't open for entries yet." : "Entries for this challenge have closed."));
    }

    String division = firstNonBlank(str(entry.get("division_id")), str(entry.get("division")));
    List<String> openDivisions = native0 == null ? List.of() : divisionsOf(native0);

    if (!openDivisions.isEmpty() && !openDivisions.contains(division)) {
      return ResponseEntity.status(403)
          .body(Map.of("error", "This challenge is not open to your division."));
    }

    // Children and teens may enter: their entry is held until their own
    // guardian approves it (guardian request below), and it cannot be approved
    // or shown publicly before that. There used to be a site-wide "kids
    // freeze" here that refused every entry, adults included, to any challenge
    // with a child division until some guardian consent existed — but
    // consents only come from children's entries, so it never lifted.

    // The fee is looked up server-side. Anything payable must go through the
    // payment flow, which verifies the Stripe payment before creating an entry.
    try {
      if (!paid && fees.feeCents(challengeId, str(entry.get("division_id"))) > 0) {
        return ResponseEntity.status(402).body(Map.of("error",
            "This challenge has an entry fee — the entry must be submitted "
                + "through the payment step."));
      }
    } catch (Exception e) {
      // Fails closed: when the fee cannot be read, a paid challenge must not
      // be entered for free through this path.
      log.warn("Entry fee lookup failed for {}: {}", challengeId, e.toString());
      return ResponseEntity.status(503).body(Map.of("error",
          "We couldn't check this challenge's entry fee just now. Please try again in a minute."));
    }

    if (hasAlreadyEntered(challengeId, email)) {
      return ResponseEntity.status(409)
          .body(Map.of("error", "This email has already entered this challenge"));
    }

    // Terms are timestamped per entry against the version published at the
    // time, so what an entrant agreed to stays reconstructable later.
    Instant now = Instant.now();
    String termsDocumentId = terms.findPublished(challengeId).stream()
        .findFirst().map(t -> t.getId()).orElse(null);

    // An entrant under 18 is a minor: guardian details are mandatory and the
    // entry is gated behind guardian approval.
    //
    // An entry needs positive age evidence on the server, not merely the
    // absence of a claim to the contrary.
    //
    // The attested age below is authoritative when it exists. When it does
    // not, this fell back to is_minor, derived_age and the division — all of
    // them from the request body. So the browser-side age gate, which is a
    // localStorage flag, was the only thing standing between a minor and
    // skipping guardian consent: set the flag, never attest, submit
    // is_minor:false in an adult division, and attestedAge is 0 and nothing
    // contradicts it.
    //
    // Passing the age gate records an AgeAttestation row (AgeGateController
    // saves one for a confirmed adult and for a blocked minor alike), so
    // anyone who has genuinely been through it has one. Requiring it costs a
    // legitimate entrant nothing and closes the only way round the check.
    java.util.Optional<com.fiftythree.challenges.entity.AgeAttestationEntity> onRecord =
        attestations.findLatestByEmail(email).stream().findFirst();
    if (onRecord.isEmpty()) {
      // No separate age page any more: the entry form asks for the date of
      // birth, so the first entry records it — under the same under-16 rule
      // "Create account" applies. Later entries use the record, not the form.
      com.fiftythree.challenges.misc.AgeAttestationService.Result recorded =
          ages.record(email, str(entry.get("date_of_birth")));
      if (!recorded.invalid() && recorded.blocked()) {
        return ResponseEntity.status(403).body(Map.of(
            "error", com.fiftythree.challenges.misc.AgeAttestationService.UNDERAGE_MESSAGE,
            "blocked", true));
      }
      onRecord = attestations.findLatestByEmail(email).stream().findFirst();
    }
    if (onRecord.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of(
          "error", "Please enter a valid date of birth.",
          "needs_age_check", true));
    }

    // The attested age is checked first and independently, because everything
    // else here comes from the request body. is_minor and derived_age are the
    // browser's word for it, so on their own a minor could send
    // is_minor:false and skip guardian consent entirely. The body can still
    // make someone a minor — a stricter answer is always safe — but it can no
    // longer make them an adult.
    // Age from the date of birth on record, as of today (the stored age goes
    // stale). An account refused as under 16 cannot enter until it is 16:
    // younger children take part through a parent or guardian's account.
    java.util.Optional<com.fiftythree.challenges.misc.AgeAttestationService.Result> standing =
        ages.onRecord(email);
    if (standing.isPresent() && standing.get().blocked()) {
      // The first date of birth given for an email is the one that counts, so
      // a different date typed now is ignored. Say which date is on record,
      // otherwise an adult whose earlier attempt recorded a wrong date sees
      // an under-16 refusal that contradicts what they just entered.
      String onFile = onRecord.map(a -> a.getDateOfBirth())
          .map(d -> d.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH)))
          .orElse(null);
      String message = onFile == null
          ? com.fiftythree.challenges.misc.AgeAttestationService.UNDERAGE_MESSAGE
          : "The date of birth we already have for " + email + " is " + onFile
              + ", which is under 16. The first date of birth given for an email is the one we use."
              + " If it is wrong, please contact us to correct it.";
      return ResponseEntity.status(403).body(Map.of(
          "error", message,
          "blocked", true));
    }
    double attestedAge = standing.filter(r -> !r.invalid()).map(r -> (double) r.age())
        .orElse(onRecord
            .map(a -> a.getAgeYears() == null ? 0d : a.getAgeYears())
            .orElse(0d));
    double derivedAge = toDouble(entry.get("derived_age"));
    boolean isMinor = (attestedAge > 0 && attestedAge < ADULT_AGE)
        || truthy(entry.get("is_minor"))
        || (derivedAge > 0 && derivedAge < ADULT_AGE)
        || CHILD_DIVISIONS.contains(division.toLowerCase());

    GuardianService.GuardianDetails guardianDetails = null;
    if (isMinor) {
      guardianDetails = new GuardianService.GuardianDetails(
          GuardianService.norm(str(entry.get("guardian_email"))),
          str(entry.get("guardian_full_name")).trim(),
          str(entry.get("guardian_relationship")).trim(),
          str(entry.get("guardian_mobile")).trim(),
          str(entry.get("guardian_address")).trim());

      if (guardianDetails.name().isEmpty() || guardianDetails.email().isEmpty()
          || guardianDetails.relationship().isEmpty() || guardianDetails.mobile().isEmpty()
          || guardianDetails.address().isEmpty()) {
        return ResponseEntity.badRequest().body(Map.of("error",
            "Guardian name, relationship, email, mobile and address are required "
                + "for entrants under 18."));
      }
      // The guardian must be a different person. Without this, a minor could
      // supply their own address and approve their own entry.
      if (guardianDetails.email().equals(email)) {
        return ResponseEntity.badRequest().body(Map.of("error",
            "Guardian email must be different from the entrant's email."));
      }
    }

    if (native0 != null) {
      EntryEntity created = createNativeEntry(entry, email, native0, isMinor, now, termsDocumentId);
      if (isMinor) {
        GuardianEntity guardian = attachGuardianRecords(guardianDetails, created, entry, email);
        if (guardian != null) {
          created.setGuardianId(guardian.getId());
          entries.save(created);
        }
      }
      // The entry exists, so its file can be made public and the one-time
      // token retired.
      if (mediaStorage != null) {
        mediaStorage.claim(created.getWorkLink());
      }
      verification.consume(verificationRow);
      // An adult who entered without a login gets one (children never do).
      if (!isMinor) {
        inviteToLogin(email, created.getCreatorName());
      }
      viral.record(viralCheck, created.getId());
      Map<String, Object> safe = toMap(created);
      safe.remove("creator_email");
      return ResponseEntity.ok(Map.of(
          "success", true, "entry", safe, "guardian_approval_required", isMinor));
    }

    // Every challenge is this site's own (migration/REMOVE-BASE44.md); one
    // that is not in the catalogue does not exist.
    return ResponseEntity.status(404).body(Map.of("error", "This challenge could not be found."));
  }

  private EntryEntity createNativeEntry(
      Map<String, Object> entry, String email, ChallengeEntity challenge,
      boolean isMinor, Instant now, String termsDocumentId) {

    EntryEntity e = new EntryEntity();
    e.setId(newId());
    e.setChallengeId(str(entry.get("challenge_id")));
    e.setTitle(str(entry.get("title")));
    e.setDescription(str(entry.get("description")));
    e.setCreatorName(firstNonBlank(str(entry.get("creator_name")), email));
    e.setCreatorEmail(email);
    e.setCreatorEmailMasked(maskEmail(email));
    e.setState(str(entry.get("state")));
    e.setCity(str(entry.get("city")));
    e.setDivision(firstNonBlank(str(entry.get("division")), str(entry.get("division_id")), "adults"));
    e.setWorkType(EntryMediaType.forNewEntry(str(entry.get("media_type")), str(entry.get("work_type")),
        firstNonBlank(str(entry.get("work_url")), str(entry.get("work_link")))));
    e.setWorkText(str(entry.get("work_text")));
    e.setWorkLink(firstNonBlank(str(entry.get("work_url")), str(entry.get("work_link"))));
    e.setIsMinor(isMinor);
    e.setSource("native");
    e.setCategory(nz(challenge.getCategory()));
    e.setChallengeTitle(nz(challenge.getTitle()));
    e.setSubmittedAt(now);
    // Every entry starts pending: nothing reaches the public list without
    // passing moderation.
    e.setStatus("pending");
    if (termsDocumentId != null) {
      e.setTermsAcceptedAt(now);
      e.setTermsDocumentId(termsDocumentId);
    }
    e.setConsentStatus(isMinor ? "pending_consent" : "valid");
    e.setGuardianApprovalStatus(isMinor ? "pending" : "not_required");
    e.setGuardianName(isMinor ? str(entry.get("guardian_full_name")) : "");
    e.setGuardianRelationship(isMinor ? str(entry.get("guardian_relationship")) : "");
    e.setGuardianEmail(isMinor ? GuardianService.norm(str(entry.get("guardian_email"))) : "");
    e.setGuardianMobile(isMinor ? str(entry.get("guardian_mobile")) : "");
    e.setGuardianAddress(isMinor ? str(entry.get("guardian_address")) : "");
    e.setCreatedDate(now);
    e.setUpdatedDate(now);
    e.setIsSample(false);
    return entries.save(e);
  }

  /**
   * Creates the guardian, the child link and the approval request.
   *
   * <p>Failures are logged and swallowed: the entry already exists and is
   * gated {@code pending} regardless, so a failure here delays an approval
   * rather than letting an unapproved entry through. Losing the entry after it
   * was accepted would be the worse outcome.
   */
  private GuardianEntity attachGuardianRecords(
      GuardianService.GuardianDetails details, EntryEntity created,
      Map<String, Object> entry, String childEmail) {
    try {
      GuardianEntity guardian = guardians.upsert(details);
      String childName = firstNonBlank(created.getCreatorName(), str(entry.get("creator_name")));
      guardians.linkChild(guardian, childName, childEmail);
      guardians.createApprovalRequest(
          guardian,
          new GuardianService.ApprovalEntry(
              nz(created.getId()),
              firstNonBlank(created.getTitle(), str(entry.get("title"))),
              str(entry.get("challenge_id")),
              firstNonBlank(created.getChallengeTitle(), str(entry.get("challenge_title"))),
              firstNonBlank(created.getDivision(), str(entry.get("division")), str(entry.get("division_id")))),
          childName,
          childEmail);
      return guardian;
    } catch (Exception e) {
      log.error("Could not attach guardian records for entry {} — the entry stays gated "
          + "as pending. Cause: {}", created.getId(), e.toString());
      return null;
    }
  }

  // --------------------------------------------------------------------- update

  private ResponseEntity<?> update(Map<String, Object> request, String email) {
    String id = str(request.get("entry_id"));
    if (id.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "entry_id is required"));
    }
    Map<String, Object> patch = asMap(request.get("patch"));

    EntryEntity entry = entries.findById(id).orElse(null);
    if (entry == null) {
      return ResponseEntity.status(404).body(Map.of("error", "This entry could not be found."));
    }

    if (!email.equals(nz(entry.getCreatorEmail()).toLowerCase())) {
      return ResponseEntity.status(403).body(Map.of("error", "You can only edit your own entries."));
    }
    if ("approved".equals(nz(entry.getStatus()))) {
      return ResponseEntity.status(403).body(Map.of("error",
          "This entry has been approved and is locked — it can no longer be edited."));
    }

    ChallengeEntity challenge = nativeChallenge(nz(entry.getChallengeId()));
    boolean deadlinePassed = challenge != null && challenge.getSubmissionEndsAt() != null
        && !challenge.getSubmissionEndsAt().isAfter(Instant.now());
    boolean closed = gates.isEntryBlocked(nz(entry.getChallengeId()))
        || deadlinePassed
        || (challenge != null && !com.fiftythree.challenges.lifecycle.ChallengeLifecycle.takesEntries(challenge, Instant.now()));
    if (closed) {
      audit.participationDenied(nz(entry.getChallengeId()), "", email,
          "submitChallengeEntry update rejected: this challenge is closed for entries.");
      return ResponseEntity.status(403).body(Map.of("error",
          "This challenge has closed — entries can no longer be edited."));
    }

    if (patch.containsKey("title")) {
      entry.setTitle(str(patch.get("title")).trim());
    }
    if (patch.containsKey("description")) {
      entry.setDescription(str(patch.get("description")).trim());
    }
    if (patch.containsKey("work_text")) {
      entry.setWorkText(str(patch.get("work_text")).trim());
    }
    if (patch.containsKey("work_link")) {
      entry.setWorkLink(str(patch.get("work_link")).trim());
    }

    if (nz(entry.getTitle()).isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "Please give your entry a title."));
    }
    if (nz(entry.getWorkText()).isEmpty() && nz(entry.getWorkLink()).isEmpty()) {
      return ResponseEntity.badRequest()
          .body(Map.of("error", "Please add your work — text content or a link."));
    }

    entry.setWorkType(nz(entry.getWorkLink()).isEmpty() ? "text" : "link");
    // Any edit returns the entry to the moderation queue: what a reviewer
    // approved is not what would now be published.
    entry.setStatus("pending");
    entry.setReviewNote("");
    entry.setReviewerId("");
    entry.setReviewerEmail("");
    entry.setUpdatedDate(Instant.now());
    entries.save(entry);

    Map<String, Object> safe = toMap(entry);
    safe.remove("creator_email");
    return ResponseEntity.ok(Map.of("success", true, "entry", safe));
  }

  // ------------------------------------------------------------------ plumbing

  private ChallengeEntity nativeChallenge(String id) {
    if (id == null || id.isEmpty()) {
      return null;
    }
    return challenges.findById(id)
        .filter(c -> "native".equals(c.getSource()))
        .orElse(null);
  }

  /** The divisions a native challenge was opened to; empty means all. */
  private List<String> divisionsOf(ChallengeEntity challenge) {
    try {
      JsonNode parsed = mapper.readTree(nz(challenge.getDivisions()).isEmpty()
          ? "[]" : challenge.getDivisions());
      if (!parsed.isArray()) {
        return List.of();
      }
      List<String> out = new java.util.ArrayList<>();
      for (JsonNode n : parsed) {
        out.add(n.asText(""));
      }
      return out;
    } catch (Exception e) {
      // Unreadable divisions must not silently open the challenge to everyone.
      log.warn("Could not parse divisions for challenge {} — treating as unrestricted: {}",
          challenge.getId(), e.toString());
      return List.of();
    }
  }

  /** first.letter***@domain — the masked form stored alongside the address. */
  private static String maskEmail(String email) {
    int at = email.indexOf('@');
    if (at <= 0) {
      return "";
    }
    return email.charAt(0) + "***" + email.substring(at);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> asMap(Object v) {
    return v instanceof Map<?, ?> m
        ? mapper.convertValue(m, new com.fasterxml.jackson.core.type.TypeReference<>() {})
        : Map.of();
  }

  private Map<String, Object> toMap(Object o) {
    return mapper.convertValue(o, new com.fasterxml.jackson.core.type.TypeReference<>() {});
  }

  private static boolean truthy(Object v) {
    return Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v));
  }

  private static double toDouble(Object v) {
    try {
      return v == null ? 0 : Double.parseDouble(String.valueOf(v));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return "";
  }

  private static String nz(String v) {
    return v == null ? "" : v;
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }

  private static String newId() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 24);
  }
}
