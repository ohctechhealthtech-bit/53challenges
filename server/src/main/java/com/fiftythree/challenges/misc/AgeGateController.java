package com.fiftythree.challenges.misc;

import com.fiftythree.challenges.entity.AgeAttestationEntity;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.support.ApiErrors;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Java replacement for {@code recordAgeGate}: records a self-declared date
 * of birth and refuses accounts for children under 16. The rule itself lives
 * in {@link AgeAttestationService}, shared with the entry form.
 */
@RestController
public class AgeGateController {

  private static final Logger log = LoggerFactory.getLogger(AgeGateController.class);

  private final AgeAttestationQueryRepository attestations;
  private final AgeAttestationService ages;
  private final CallerResolver caller;

  public AgeGateController(
      AgeAttestationQueryRepository attestations, AgeAttestationService ages, CallerResolver caller) {
    this.attestations = attestations;
    this.ages = ages;
    this.caller = caller;
  }

  @PostMapping("/api/apps/{appId}/functions/recordAgeGate")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String email = caller.email(str(request.get("session_token")));
    if (email == null) {
      return ResponseEntity.status(401).body(Map.of("error", "You must be signed in."));
    }

    try {
      if ("status".equals(str(request.get("action")))) {
        List<AgeAttestationEntity> rows = attestations.findLatestByEmail(email);
        AgeAttestationEntity row = rows.isEmpty() ? null : rows.get(0);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", row != null && "confirmed".equals(nz(row.getStatus())));
        out.put("status", row == null ? "missing" : nz(row.getStatus()));
        out.put("age_years", row == null ? null : row.getAgeYears());
        return ResponseEntity.ok(out);
      }

      AgeAttestationService.Result result = ages.record(email, str(request.get("date_of_birth")));
      if (result.invalid()) {
        return ResponseEntity.badRequest().body(Map.of("error", "Enter a valid date of birth."));
      }
      if (result.blocked()) {
        return ResponseEntity.status(403).body(Map.of(
            "error", AgeAttestationService.UNDERAGE_MESSAGE,
            "blocked", true,
            "age", result.age()));
      }
      return ResponseEntity.ok(Map.of("ok", true, "age", result.age()));
    } catch (Exception e) {
      log.error("recordAgeGate failed", e);
      return ApiErrors.internal(e);
    }
  }

  private static String nz(String v) {
    return v == null ? "" : v;
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }
}
