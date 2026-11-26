package com.fiftythree.challenges.usermgmt;

import com.fiftythree.challenges.auth.LocalAccountService;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.user.UserEntity;
import com.fiftythree.challenges.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin user management.
 *
 * <pre>
 *   search      -> {users, total, all_total, page, pages, page_size, facets}
 *   send_reset  -> {ok, via}       password reset link to the person
 *   set_status  -> {ok}            suspend or reactivate
 *   set_admin   -> {ok}            grant or remove the admin role
 *   test_email  -> {ok, message}   send a test email and report the mail server's answer
 * </pre>
 *
 * Admin only. Every change is logged with who made it.
 */
@RestController
public class AdminUsersController {

  private static final Logger log = LoggerFactory.getLogger(AdminUsersController.class);

  private final UserDirectory directory;
  private final UserRepository users;
  private final LocalAccountService localAccounts;
  private final ChallengeApiClient upstream;
  private final CallerResolver caller;
  private final com.fiftythree.challenges.mail.MailService mail;

  public AdminUsersController(UserDirectory directory, UserRepository users, LocalAccountService localAccounts,
      ChallengeApiClient upstream, CallerResolver caller, com.fiftythree.challenges.mail.MailService mail) {
    this.mail = mail;
    this.directory = directory;
    this.users = users;
    this.localAccounts = localAccounts;
    this.upstream = upstream;
    this.caller = caller;
  }

  @PostMapping("/api/apps/{appId}/functions/adminUsers")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String token = str(request.get("session_token"));
    String me = caller.email(token);
    if (me == null) {
      return ResponseEntity.status(401).body(Map.of("error", "Please sign in."));
    }
    if (!caller.isAdmin(token)) {
      return ResponseEntity.status(403).body(Map.of("error", "Admins only."));
    }
    try {
      return switch (str(request.get("action"))) {
        case "search" -> ResponseEntity.ok(directory.search(new UserDirectory.Query(
            str(request.get("q")), truthy(request.get("exact")), str(request.get("role")),
            str(request.get("status")), str(request.get("verified")), str(request.get("location")),
            str(request.get("challenge")), str(request.get("sort")), str(request.get("dir")),
            num(request.get("page")), num(request.get("page_size")))));
        case "send_reset" -> sendReset(str(request.get("email")), me);
        case "set_status" -> setStatus(str(request.get("email")), truthy(request.get("suspended")),
            str(request.get("reason")), me);
        case "set_admin" -> setAdmin(str(request.get("email")), truthy(request.get("admin")), me);
        case "test_email" -> testEmail(str(request.get("email")), me);
        default -> ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      };
    } catch (Exception e) {
      log.error("adminUsers failed", e);
      return ResponseEntity.status(500).body(Map.of("error", "Something went wrong. Please try again."));
    }
  }

  /**
   * Accounts made on this site get our own reset link (SES). Anyone else is
   * asked to reset through the main 53 site, which holds their password.
   */
  private ResponseEntity<?> sendReset(String rawEmail, String me) {
    String email = UserDirectory.norm(rawEmail);
    if (!email.contains("@")) {
      return ResponseEntity.badRequest().body(Map.of("error", "No email for this user."));
    }
    if (localAccounts.ownsAccount(email)) {
      LocalAccountService.Outcome o = localAccounts.requestReset(email);
      if (!o.succeeded()) {
        return ResponseEntity.status(o.status()).body(Map.of("error", o.error()));
      }
      log.info("Admin {} sent a password reset link to {} (this site)", me, email);
      return ResponseEntity.ok(Map.of("ok", true, "via", "this_site",
          "message", "Reset link sent to " + email + ". (At most 3 per hour per address.)"));
    }
    var res = upstream.postTo(upstream.sibling("forgotPassword"), Map.of("action", "request", "email", email));
    if (res.status() / 100 != 2 || !res.body().path("error").asText("").isBlank()) {
      return ResponseEntity.status(502).body(Map.of("error",
          "The main 53 site did not accept the reset request: "
              + res.body().path("error").asText("no account there for this email")));
    }
    log.info("Admin {} requested a main-site password reset for {}", me, email);
    return ResponseEntity.ok(Map.of("ok", true, "via", "main_site",
        "message", "The main 53 site will email a reset link to " + email + " if it has an account for it."));
  }

  /**
   * Sends a short test email and reports exactly what the mail server said,
   * so an admin can see why a particular address is not receiving mail.
   */
  private ResponseEntity<?> testEmail(String rawEmail, String me) {
    String email = rawEmail == null ? "" : rawEmail.trim();
    if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")) {
      return ResponseEntity.badRequest().body(Map.of("error", "Enter a full email address."));
    }
    String why = mail.trySend(email, "53 Challenges test email",
        "This is a test email from 53 Challenges, sent by an admin (" + me + ") to check delivery.\n\n"
            + "If you received it, email to this address is working. No action is needed.");
    log.info("Admin {} sent a test email to {}: {}", me, email, why == null ? "accepted" : why);
    if (why == null) {
      return ResponseEntity.ok(Map.of("ok", true, "message",
          "Accepted by the mail server for " + email + ". If it does not arrive within a few minutes, "
              + "check the spam folder, then the SES suppression list for this address."));
    }
    String hint = why.toLowerCase().contains("not verified")
        ? " Amazon SES is in sandbox mode, so it only delivers to addresses verified one by one "
            + "(and name+tag@ counts as a different address). Request production access in the SES console."
        : "";
    return ResponseEntity.ok(Map.of("ok", false, "message", "Not sent: " + why + hint));
  }

  private ResponseEntity<?> setStatus(String rawEmail, boolean suspend, String reason, String me) {
    String email = UserDirectory.norm(rawEmail);
    if (!email.contains("@")) {
      return ResponseEntity.badRequest().body(Map.of("error", "No email for this user."));
    }
    if (suspend && email.equals(UserDirectory.norm(me))) {
      return ResponseEntity.badRequest().body(Map.of("error", "You can't suspend your own account."));
    }
    Instant now = Instant.now();
    List<UserEntity> rows = rowsFor(email, now);
    for (UserEntity u : rows) {
      u.setDisabled(suspend);
      u.setDisabledReason(suspend ? clip(reason, 255) : null);
      u.setUpdatedDate(now);
      users.save(u);
    }
    caller.forgetSuspension(email);
    directory.invalidate();
    log.info("Admin {} {} {}{}", me, suspend ? "suspended" : "reactivated", email,
        suspend && !reason.isBlank() ? " (" + reason + ")" : "");
    trail(suspend ? "admin_user_suspended" : "admin_user_reactivated", me,
        (suspend ? "Suspended " : "Reactivated ") + email + (reason.isBlank() ? "" : ": " + reason));
    return ResponseEntity.ok(Map.of("ok", true));
  }

  private ResponseEntity<?> setAdmin(String rawEmail, boolean admin, String me) {
    String email = UserDirectory.norm(rawEmail);
    if (!email.contains("@")) {
      return ResponseEntity.badRequest().body(Map.of("error", "No email for this user."));
    }
    if (!admin && email.equals(UserDirectory.norm(me))) {
      return ResponseEntity.badRequest().body(Map.of("error", "You can't remove your own admin access."));
    }
    if (!admin) {
      long otherAdmins = users.findAll().stream()
          .filter(u -> ("admin".equals(u.getRole()) || "creator".equals(u.getRole())) && !u.isDisabled())
          .filter(u -> !email.equals(UserDirectory.norm(u.getEmail())))
          .count();
      if (otherAdmins == 0) {
        return ResponseEntity.badRequest().body(Map.of("error", "This is the last admin; add another admin first."));
      }
    }
    Instant now = Instant.now();
    for (UserEntity u : rowsFor(email, now)) {
      u.setRole(admin ? "admin" : "user");
      u.setUpdatedDate(now);
      users.save(u);
    }
    directory.invalidate();
    log.info("Admin {} {} admin access for {}", me, admin ? "granted" : "removed", email);
    trail(admin ? "admin_role_granted" : "admin_role_removed", me,
        (admin ? "Granted" : "Removed") + " admin access for " + email);
    return ResponseEntity.ok(Map.of("ok", true));
  }

  /** The person's role rows, creating one when they have none yet. */
  private List<UserEntity> rowsFor(String email, Instant now) {
    List<UserEntity> rows = users.findAllByEmail(email);
    if (!rows.isEmpty()) {
      return rows;
    }
    UserEntity u = new UserEntity();
    u.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    u.setEmail(email);
    u.setRole("user");
    UserDirectory.Person p = directory.find(email);
    u.setFullName(p == null || p.name.isBlank() ? null : p.name);
    u.setDisabled(false);
    u.setCreatedDate(now);
    u.setUpdatedDate(now);
    u.setIsSample(false);
    return List.of(u);
  }

  private static String clip(String v, int max) {
    String s = v == null ? "" : v.trim();
    return s.length() <= max ? s : s.substring(0, max);
  }

  private static boolean truthy(Object v) {
    return Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v));
  }

  private static int num(Object v) {
    try {
      return v == null ? 0 : (int) Double.parseDouble(String.valueOf(v));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v);
  }

  /**
   * Admin actions on people go on the compliance audit trail (who, what, when),
   * not only the application log, which is rotated away.
   */
  private void trail(String type, String admin, String detail) {
    if (audit == null) {
      return;
    }
    try {
      audit.event(type, "", "", admin, detail);
    } catch (Exception e) {
      log.warn("Could not record admin action on the audit trail: {}", e.toString());
    }
  }

  private com.fiftythree.challenges.compliance.ComplianceAuditService audit;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setAudit(com.fiftythree.challenges.compliance.ComplianceAuditService audit) {
    this.audit = audit;
  }

}
