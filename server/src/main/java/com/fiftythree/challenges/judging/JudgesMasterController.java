package com.fiftythree.challenges.judging;

import com.fiftythree.challenges.entity.JudgeProfileEntity;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.support.ApiErrors;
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
 * {@code judgesMaster}: the judges register, on this site's own
 * {@code judge_profile} table (Phase 4; it used to be the parent's register).
 *
 * <ul>
 *   <li>{@code options}, {@code judges}: public, so the host wizard can show
 *       judges before sign-in. Only <b>active</b> judges, and <b>no email
 *       addresses</b> for anyone who is not an admin.
 *   <li>{@code judge} (one record, or a lookup by email): admin only.
 *   <li>{@code upsert}, {@code set_active}: admin only.
 *   <li>{@code save_host_judges}: a signed-in host proposing judges. A new
 *       person joins the register <b>inactive at state level</b> until an
 *       admin approves them; the reply carries only ids and the position of
 *       each judge in the request.
 * </ul>
 */
@RestController
public class JudgesMasterController {

  private static final Logger log = LoggerFactory.getLogger(JudgesMasterController.class);

  private final JudgingStore store;
  private final CallerResolver caller;

  public JudgesMasterController(JudgingStore store, CallerResolver caller) {
    this.store = store;
    this.caller = caller;
  }

  @PostMapping("/api/apps/{appId}/functions/judgesMaster")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String action = str(request.get("action")).isEmpty() ? "judges" : str(request.get("action"));
    String sessionToken = str(request.get("session_token"));
    String email = caller.email(sessionToken);
    boolean isAdmin = caller.isAdmin(sessionToken);

    try {
      switch (action) {
        case "options":
          return ResponseEntity.ok(Map.of("levels", JudgingStore.LEVELS, "categories", JudgingStore.DISCIPLINES));
        case "judges":
          if (!str(request.get("email")).isEmpty() && !isAdmin) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden"));
          }
          return ResponseEntity.ok(Map.of("judges", list(request, isAdmin)));
        case "judge": {
          if (!isAdmin) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden"));
          }
          JudgeProfileEntity j = !str(request.get("id")).isEmpty()
              ? store.judge(str(request.get("id"))).orElse(null)
              : store.judgeByEmail(str(request.get("email"))).orElse(null);
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("judge", j == null ? null : store.judgeJson(j, true));
          return ResponseEntity.ok(out);
        }
        default:
          break;
      }

      if (email == null) {
        return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
      }
      switch (action) {
        case "upsert": {
          if (!isAdmin) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden"));
          }
          JudgeProfileEntity j = store.upsertJudge(str(request.get("name")), str(request.get("email")),
              str(request.get("level")), strings(request.get("disciplines")),
              request.containsKey("active") ? truthy(request.get("active")) : null, email);
          return ResponseEntity.ok(Map.of("judge", store.judgeJson(j, true), "created", false));
        }
        case "set_active": {
          if (!isAdmin) {
            return ResponseEntity.status(403).body(Map.of("error", "Forbidden"));
          }
          JudgeProfileEntity j = store.judgeByEmail(str(request.get("email")))
              .orElseThrow(() -> new IllegalArgumentException("Judge not found."));
          store.updateJudge(j.getId(), Map.of("active", truthy(request.get("active"))), email);
          return ResponseEntity.ok(Map.of("success", true));
        }
        case "save_host_judges":
          return ResponseEntity.ok(Map.of("success", true,
              "judges", saveHostJudges(request.get("judges"), isAdmin, email)));
        default:
          return ResponseEntity.badRequest().body(Map.of("error", "Unknown action: " + action));
      }
    } catch (IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    } catch (Exception e) {
      log.error("judgesMaster action '{}' failed", action, e);
      return ApiErrors.internal(e);
    }
  }

  private List<Map<String, Object>> list(Map<String, Object> request, boolean isAdmin) {
    String active = str(request.get("active"));
    String level = str(request.get("level")).toLowerCase();
    String discipline = str(request.get("discipline")).toLowerCase();
    List<Map<String, Object>> out = new ArrayList<>();
    for (JudgeProfileEntity j : store.register()) {
      boolean isActive = "active".equals(j.getStatus());
      // The public only ever sees active judges.
      if (!isAdmin && !isActive) continue;
      if ("true".equals(active) && !isActive) continue;
      if ("false".equals(active) && isActive) continue;
      Map<String, Object> m = store.judgeJson(j, isAdmin);
      if (!level.isEmpty() && !level.equals(m.get("level"))) continue;
      if (!discipline.isEmpty() && !((List<?>) m.get("disciplines")).contains(discipline)) continue;
      out.add(m);
    }
    return out;
  }

  private List<Map<String, Object>> saveHostJudges(Object raw, boolean isAdmin, String actor) {
    List<Map<String, Object>> saved = new ArrayList<>();
    if (!(raw instanceof List<?> list)) {
      return saved;
    }
    int index = -1;
    for (Object o : list) {
      index++;
      if (!(o instanceof Map<?, ?> j)) continue;
      String name = str(j.get("name"));
      String email = str(j.get("email")).toLowerCase();
      if (name.isEmpty() || !email.contains("@")) continue;
      JudgeProfileEntity existing = store.judgeByEmail(email).orElse(null);
      if (existing != null) {
        // Only the id: a host cannot read the register's details this way.
        saved.add(Map.of("id", existing.getId(), "created", false, "index", index));
        continue;
      }
      JudgeProfileEntity created = store.upsertJudge(name, email,
          isAdmin ? str(j.get("level")) : "state", strings(j.get("disciplines")), isAdmin, actor);
      saved.add(Map.of("id", created.getId(), "created", true, "index", index));
    }
    return saved;
  }

  private static List<String> strings(Object o) {
    if (o instanceof List<?> l) return l.stream().map(String::valueOf).toList();
    String s = str(o);
    return s.isEmpty() ? List.of() : List.of(s);
  }

  private static boolean truthy(Object o) {
    return Boolean.TRUE.equals(o) || Set.of("true", "1", "yes").contains(str(o).toLowerCase());
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
