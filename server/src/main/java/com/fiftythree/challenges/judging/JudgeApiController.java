package com.fiftythree.challenges.judging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.support.ApiErrors;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Java replacement for {@code judgeApi}: the Judging Control Room proxy.
 *
 * <p>Answered from this site's own judging tables
 * ({@link com.fiftythree.challenges.judging.local.JudgePortal}).
 *
 * <p>The judge is identified by the <em>authenticated</em> address. An admin
 * may pass {@code judge_email} to view on a judge's behalf — a non-admin
 * passing it is ignored, not refused, so the check is that only an admin's
 * value is honoured.
 */
@RestController
public class JudgeApiController {

  private static final Logger log = LoggerFactory.getLogger(JudgeApiController.class);

  private static final Set<String> GET_ACTIONS = Set.of(
      "judge-profile", "judge-overview", "judge-assignments", "judge-entries",
      "judge-queue", "judge-rubric", "judge-panel-progress",
      "judge-variance-alerts", "judge-results", "judge-policies");

  private static final List<String> GET_PARAMS =
      List.of("round_id", "category", "scored", "page", "limit", "entry_id");

  private static final Set<String> POST_ACTIONS =
      Set.of("judge-score", "judge-assignment-respond");

  /** The four scored criteria, each 0–25 in half-point steps. */
  private static final List<String> CRITERIA_KEYS = List.of(
      "originality_creativity", "technical_skill", "emotional_impact", "theme_interpretation");

  private static final double MAX_CRITERION = 25;

  private final ChallengeApiClient upstream;
  private final CallerResolver caller;
  private final JudgeAttestationRepository attestations;

  public JudgeApiController(
      ChallengeApiClient upstream,
      CallerResolver caller,
      JudgeAttestationRepository attestations) {
    this.upstream = upstream;
    this.caller = caller;
    this.attestations = attestations;
  }

  @PostMapping("/api/apps/{appId}/functions/judgeApi")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String sessionToken = str(request.get("session_token"));
    String email = caller.email(sessionToken);
    if (email == null) {
      return ResponseEntity.status(401)
          .body(Map.of("error", "Please sign in to open the judging workspace."));
    }

    // Only an admin may look at another judge's workspace.
    String judgeEmail = email;
    if (caller.isAdmin(sessionToken) && !str(request.get("judge_email")).isEmpty()) {
      judgeEmail = str(request.get("judge_email")).toLowerCase();
    }

    String action = str(request.get("action"));

    // Handled here, not proxied: the parent has no attestation action, which
    // is why these lived in localStorage until now.
    if ("attestations".equals(action)) {
      return ResponseEntity.ok(Map.of("categories",
          attestations.findByJudge(judgeEmail).stream()
              .map(JudgeAttestationEntity::getCategory).toList()));
    }
    if ("attest".equals(action)) {
      return attest(judgeEmail, str(request.get("category")));
    }

    try {
      if (GET_ACTIONS.contains(action)) {
        return read(action, judgeEmail, request);
      }
      if (POST_ACTIONS.contains(action)) {
        return write(action, judgeEmail, request);
      }
      return ResponseEntity.badRequest().body(Map.of("error", "Unknown action: " + action));
    } catch (Exception e) {
      log.error("judgeApi action '{}' failed", action, e);
      return ApiErrors.internal(e);
    }
  }


  /**
   * Records a judge's declaration for a category.
   *
   * <p>Idempotent by the table's unique key rather than by reading first:
   * two tabs, or a double click, would race a read-then-write and the
   * constraint settles it without a transaction.
   *
   * <p>The category is normalised on the way in, because it arrives spelled
   * several ways and one declaration should cover the category however it was
   * written.
   */
  private ResponseEntity<?> attest(String judgeEmail, String category) {
    String scope = normaliseCategory(category);
    Instant now = Instant.now();

    JudgeAttestationEntity row = new JudgeAttestationEntity();
    row.setId(java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    row.setJudgeEmail(judgeEmail);
    row.setCategory(scope);
    row.setAttestedAt(now);
    row.setCreatedDate(now);
    row.setUpdatedDate(now);
    row.setIsSample(false);

    try {
      attestations.save(row);
    } catch (DataIntegrityViolationException alreadyDeclared) {
      // Already recorded. The judge asked for the same thing twice and got
      // it, which is the right answer to give them.
      log.debug("Attestation already held for {} / {}", judgeEmail, scope);
    }
    return ResponseEntity.ok(Map.of("ok", true, "category", scope));
  }

  /** "visual-arts", "visual_arts" and "Visual Arts" are one category. */
  private static String normaliseCategory(String category) {
    String value = category == null ? "" : category.trim().toLowerCase(java.util.Locale.ROOT);
    return value.isEmpty() ? "all" : value.replaceAll("[\s_-]+", "_");
  }
  private ResponseEntity<?> read(String action, String judgeEmail, Map<String, Object> request) {
    // This site's own judging (Phase 4); the parent is no longer asked.
    return ResponseEntity.ok(portal.read(action, judgeEmail, request));
  }

  private ResponseEntity<?> write(String action, String judgeEmail, Map<String, Object> request) {
    return ResponseEntity.ok(portal.write(action, judgeEmail, request));
  }

  private com.fiftythree.challenges.judging.local.JudgePortal portal;

  @org.springframework.beans.factory.annotation.Autowired
  public void setPortal(com.fiftythree.challenges.judging.local.JudgePortal portal) {
    this.portal = portal;
  }

  /**
   * A score between 0 and 25 in half-point steps, or null when it is not one.
   *
   * <p>The step check is done by doubling rather than with a modulus on a
   * fraction: 0.1 has no exact binary representation, so {@code v % 0.5} does
   * not reliably equal zero for values a judge legitimately entered.
   */
  private static Double validScore(Object raw) {
    if (raw == null) {
      return null;
    }
    double v;
    try {
      v = Double.parseDouble(String.valueOf(raw));
    } catch (NumberFormatException e) {
      return null;
    }
    if (!Double.isFinite(v) || v < 0 || v > MAX_CRITERION) {
      return null;
    }
    if (Math.rint(v * 2) != v * 2) {
      return null;
    }
    return v;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> asMap(Object v) {
    return v instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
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
