package com.fiftythree.challenges.readiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.host.HostAccessService;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.support.ApiErrors;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST functions/readiness}: the Pre-Competition Readiness API.
 *
 * <p>Permissions. {@code public_preview} needs no sign-in and returns only
 * approved information. Every other action needs a signed-in caller. Admins
 * may do everything; a host may read and work on only the challenges they
 * host (report, config, checks, pre-launch stage, policy acceptance,
 * non-restricted sign-offs). Restricted sign-offs, the platform register,
 * weights, judge invitations, the dashboard of everyone's challenges and the
 * daily/migration runs are admin only. Nothing here can override a statutory
 * or safety requirement: there is no override action.
 */
@RestController
public class ReadinessController {

  private static final Logger log = LoggerFactory.getLogger(ReadinessController.class);

  private static final Set<String> HOST_ACTIONS = Set.of("report", "evaluate", "save_config", "verify", "verify_many",
      "run_checks", "set_stage", "accept_policy", "preview_calc", "tasks", "audit", "dashboard", "weights_get");

  private final ReadinessService readiness;
  private final CallerResolver caller;
  private final ObjectMapper mapper;
  private HostAccessService hostAccess;

  public ReadinessController(ReadinessService readiness, CallerResolver caller, ObjectMapper mapper) {
    this.readiness = readiness;
    this.caller = caller;
    this.mapper = mapper;
  }

  @Autowired(required = false)
  public void setHostAccess(HostAccessService v) {
    this.hostAccess = v;
  }

  @PostMapping("/api/apps/{appId}/functions/readiness")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> p = body == null ? Map.of() : body;
    String action = str(p.get("action"));
    String cid = str(p.get("challenge_id"));
    try {
      if ("public_preview".equals(action)) {
        return readiness.publicPreview(cid).<ResponseEntity<?>>map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.status(404).body(Map.of("error", "No preview available.")));
      }
      String token = str(p.get("session_token"));
      String email = caller.email(token);
      if (email == null) return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
      boolean admin = caller.isAdmin(token);
      if (!admin) {
        if (!HOST_ACTIONS.contains(action)) return forbidden("Admin only.");
        boolean needsChallenge = !Set.of("dashboard", "weights_get").contains(action);
        if (needsChallenge && !ownsChallenge(email, cid)) return forbidden("You can only work on challenges you host.");
      }
      return switch (action) {
        case "report" -> ResponseEntity.ok(reportWithExtras(cid, admin));
        case "evaluate" -> ResponseEntity.ok(readiness.record(cid, email, "manual"));
        case "preview_calc" -> ResponseEntity.ok(previewCalc(cid, p));
        case "save_config" -> ResponseEntity.ok(readiness.saveConfig(cid, mapper.valueToTree(p.get("readiness")), email));
        case "verify" -> ResponseEntity.ok(readiness.verify(cid, str(p.get("code")), str(p.get("decision")),
            str(p.get("note")), str(p.get("evidence_ref")), email, admin));
        case "verify_many" -> ResponseEntity.ok(readiness.verifyMany(cid, items(p.get("items")), email, admin));
        case "run_checks" -> ResponseEntity.ok(readiness.runChecks(cid, email));
        case "set_stage" -> ResponseEntity.ok(readiness.setPrelaunchStage(cid, str(p.get("stage")), email));
        case "accept_policy" -> ResponseEntity.ok(readiness.acceptPolicy(cid, str(p.get("policy_key")), email));
        case "suggest_judges" -> ResponseEntity.ok(readiness.suggestJudges(cid));
        case "invite_judges" -> ResponseEntity.ok(readiness.inviteJudges(cid, strings(p.get("emails")), email));
        case "tasks" -> ResponseEntity.ok(Map.of("tasks", cid.isEmpty() ? readiness.list("task", null)
            : readiness.list("task", cid)));
        case "notifications" -> ResponseEntity.ok(Map.of("notifications", readiness.list("notification", null)));
        case "notification_read" -> {
          readiness.markNotificationRead(str(p.get("id")), email);
          yield ResponseEntity.ok(Map.of("ok", true));
        }
        case "audit" -> ResponseEntity.ok(Map.of("audit", readiness.auditTrail(cid, (int) Calculators.toLong(
            p.getOrDefault("limit", 100)))));
        case "dashboard" -> ResponseEntity.ok(readiness.dashboard(filters(p),
            c -> admin || ownsChallenge(email, c.path("id").asText())));
        case "platform_types" -> ResponseEntity.ok(Map.of("types", ReadinessService.PLATFORM_TYPES));
        case "platform_list" -> ResponseEntity.ok(Map.of("records", readiness.platformNodes()));
        case "platform_save" -> ResponseEntity.ok(Map.of("record", readiness.savePlatform(record(p), email)));
        case "platform_approve" -> ResponseEntity.ok(Map.of("record", readiness.approvePlatform(str(p.get("id")), email)));
        case "platform_retire" -> {
          readiness.retirePlatform(str(p.get("id")), email);
          yield ResponseEntity.ok(Map.of("ok", true));
        }
        case "weights_get" -> ResponseEntity.ok(Map.of("weights", readiness.weights(),
            "defaults", ReadinessEngine.DEFAULT_WEIGHTS, "labels", ReadinessEngine.CATEGORY_LABELS));
        case "weights_save" -> ResponseEntity.ok(Map.of("weights", readiness.saveWeights(record(p.get("weights")), email)));
        case "daily_run" -> ResponseEntity.ok(readiness.dailyRun(email));
        case "migrate" -> ResponseEntity.ok(readiness.migrate(email));
        default -> ResponseEntity.status(400).body(Map.of("error", "Unknown action " + action));
      };
    } catch (ReadinessGateException e) {
      return ResponseEntity.status(409).body(Map.of("error", e.getMessage(), "blockers", e.blockers()));
    } catch (SecurityException e) {
      return forbidden(e.getMessage());
    } catch (IllegalArgumentException | IllegalStateException e) {
      return ResponseEntity.status(400).body(Map.of("error", e.getMessage()));
    } catch (Exception e) {
      log.error("readiness action '{}' failed", action, e);
      return ApiErrors.internal(e);
    }
  }

  private Map<String, Object> reportWithExtras(String cid, boolean admin) {
    Map<String, Object> out = new LinkedHashMap<>(readiness.evaluate(cid));
    out.put("tasks", readiness.list("task", cid));
    out.put("approvals", readiness.list("approval", cid));
    out.put("evidence", readiness.list("evidence", cid));
    out.put("can_approve_restricted", admin);
    return out;
  }

  /**
   * Evaluates the form as it stands, unsaved: the stored challenge (if any)
   * with the given fields laid over it. Nothing is written. The status and
   * stage cannot be overlaid, so the answer is about readiness, not a way to
   * test-drive a transition.
   */
  private Map<String, Object> previewCalc(String cid, Map<String, Object> p) {
    ObjectNode base = cid.isEmpty() ? mapper.createObjectNode() : readiness.challenge(cid).deepCopy();
    Object given = p.get("challenge");
    if (given instanceof Map<?, ?> m) {
      for (var e : m.entrySet()) {
        String k = String.valueOf(e.getKey());
        if (Set.of("id", "status", "readiness_stage", "lifecycle_status", "created_by").contains(k)) continue;
        base.set(k, mapper.valueToTree(e.getValue()));
      }
    }
    if (!base.has("status")) base.put("status", "draft");
    if (!base.has("description") && base.has("brief")) base.set("description", base.get("brief"));
    return readiness.evaluate(base);
  }

  private boolean ownsChallenge(String email, String challengeId) {
    if (challengeId == null || challengeId.isBlank()) return false;
    String me = email.toLowerCase(Locale.ROOT);
    try {
      JsonNode c = readiness.challenge(challengeId);
      if (hostAccess != null && hostAccess.ownedBy(me).owns(challengeId, c.path("title").asText(""))) return true;
      for (JsonNode h : c.path("readiness").path("host_emails")) {
        if (me.equalsIgnoreCase(h.asText(""))) return true;
      }
      return "host_managed".equals(c.path("content_type").asText()) && me.equalsIgnoreCase(c.path("created_by").asText(""));
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static Map<String, Object> filters(Map<String, Object> p) {
    Object f = p.get("filters");
    Map<String, Object> out = new LinkedHashMap<>();
    if (f instanceof Map<?, ?> m) m.forEach((k, v) -> out.put(String.valueOf(k), v));
    return out;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> record(Object o) {
    if (o instanceof Map<?, ?> m) {
      Object inner = m.get("record");
      if (inner instanceof Map<?, ?> r) return new LinkedHashMap<>((Map<String, Object>) r);
      return new LinkedHashMap<>((Map<String, Object>) m);
    }
    return new LinkedHashMap<>();
  }

  /** The ticked checklist: [{code, evidence_ref}], anything else ignored. */
  private static List<Map<String, Object>> items(Object o) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (o instanceof List<?> l) {
      for (Object x : l) {
        if (x instanceof Map<?, ?> m && m.get("code") != null) {
          Map<String, Object> it = new java.util.HashMap<>();
          it.put("code", String.valueOf(m.get("code")));
          it.put("evidence_ref", m.get("evidence_ref") == null ? "" : String.valueOf(m.get("evidence_ref")));
          out.add(it);
        }
      }
    }
    return out;
  }

  private static List<String> strings(Object o) {
    List<String> out = new ArrayList<>();
    if (o instanceof List<?> l) for (Object x : l) if (x != null && !String.valueOf(x).isBlank()) out.add(String.valueOf(x).trim());
    return out;
  }

  private static ResponseEntity<?> forbidden(String msg) {
    return ResponseEntity.status(403).body(Map.of("error", msg));
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }
}
