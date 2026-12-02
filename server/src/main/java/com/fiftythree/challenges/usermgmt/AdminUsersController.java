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
 *   date_of_birth       -> {ok, on_record, date_of_birth, age, under_16}   what the age check uses
 *   reset_date_of_birth -> {ok, removed}   clear it; the next entry records the date typed then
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
        case "date_of_birth" -> dateOfBirth(str(request.get("email")));
        case "reset_date_of_birth" -> resetDateOfBirth(str(request.get("email")), me);
        case "invite_contacts" -> inviteContacts(truthy(request.get("confirm")), me);
        default -> ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      };
    } catch (Exception e) {
      log.error("adminUsers failed", e);
      return ResponseEntity.status(500).body(Map.of("error", "Something went wrong. Please try again."));
    }
  }

  private final java.util.concurrent.atomic.AtomicBoolean inviting =
      new java.util.concurrent.atomic.AtomicBoolean(false);

  /**
   * Makes logins for everyone listed without one (adults only: anyone with a
   * child's or teen's entry, and suspended people, are left out) and emails
   * each a link to set their password. Without {@code confirm} it only
   * counts them. With it, the emails go out in the background, a few per
   * second so the mail server is not flooded; progress is in the log.
   */
  private ResponseEntity<?> inviteContacts(boolean confirm, String me) {
    List<Map<String, String>> people = directory.contactsWithoutLogin();
    if (!confirm) {
      return ResponseEntity.ok(Map.of("ok", true, "count", people.size(),
          "sample", people.stream().limit(5).map(p -> p.get("email")).toList()));
    }
    if (people.isEmpty()) {
      return ResponseEntity.ok(Map.of("ok", true, "count", 0, "message", "Everyone listed already has a login."));
    }
    if (!inviting.compareAndSet(false, true)) {
      return ResponseEntity.status(409).body(Map.of("error", "Invitations are already being sent. Please wait."));
    }
    trail("invite_contacts", me, "Started making logins for " + people.size() + " people without one");
    Thread worker = new Thread(() -> {
      int made = 0;
      try {
        for (Map<String, String> p : people) {
          try {
            if (localAccounts.inviteContact(p.get("email"), p.get("name"))) made++;
            Thread.sleep(250);
          } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            break;
          } catch (Exception e) {
            log.warn("Login invitation for {} failed: {}", p.get("email"), e.toString());
          }
        }
      } finally {
        directory.invalidate();
        inviting.set(false);
        log.info("Admin {}: logins made and invitations sent for {} of {} people", me, made, people.size());
      }
    }, "invite-contacts");
    worker.setDaemon(true);
    worker.start();
    return ResponseEntity.ok(Map.of("ok", true, "count", people.size(), "started", true,
        "message", "Sending " + people.size() + " invitations in the background (about "
            + Math.max(1, people.size() / 240) + " min). Refresh the list later to see them."));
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
    // Every account is this site's own (Phase 3); a member from before the
    // move gets a link that lets them set their password here.
    // Someone listed without a login gets a link that lets them make one.
    LocalAccountService.Outcome o = localAccounts.requestReset(email, true);
    if (!o.succeeded()) {
      return ResponseEntity.status(o.status()).body(Map.of("error", o.error()));
    }
    log.info("Admin {} sent a password reset link to {}", me, email);
    return ResponseEntity.ok(Map.of("ok", true, "via", "this_site",
        "message", "Link sent to " + email + ". If they have no login yet, it lets them set a password and creates one. (At most 3 per hour per address.)"));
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

  /**
   * The date of birth the entry age check uses for this person: the first one
   * they gave. A wrong first date (a test with a child's date, a typo) blocks
   * every later entry, so admins can look it up and clear it.
   */
  private ResponseEntity<?> dateOfBirth(String rawEmail) {
    String email = UserDirectory.norm(rawEmail);
    if (!email.contains("@")) {
      return ResponseEntity.badRequest().body(Map.of("error", "No email for this user."));
    }
    if (ages == null) {
      return ResponseEntity.status(503).body(Map.of("error", "Age records are not available."));
    }
    var row = ages.findLatestByEmail(email).stream().filter(a -> a.getDateOfBirth() != null).findFirst();
    if (row.isEmpty()) {
      return ResponseEntity.ok(Map.of("ok", true, "on_record", false));
    }
    java.time.LocalDate dob = row.get().getDateOfBirth();
    int age = java.time.Period.between(dob, java.time.LocalDate.now(java.time.ZoneOffset.UTC)).getYears();
    return ResponseEntity.ok(Map.of("ok", true, "on_record", true,
        "date_of_birth", dob.toString(), "age", age,
        "under_16", age < com.fiftythree.challenges.misc.AgeAttestationService.MIN_SELF_REGISTER_AGE));
  }

  /** Removes every age record for the address; their next entry records a new date. */
  private ResponseEntity<?> resetDateOfBirth(String rawEmail, String me) {
    String email = UserDirectory.norm(rawEmail);
    if (!email.contains("@")) {
      return ResponseEntity.badRequest().body(Map.of("error", "No email for this user."));
    }
    if (ages == null) {
      return ResponseEntity.status(503).body(Map.of("error", "Age records are not available."));
    }
    var rows = ages.findByEmailOrderByCreatedDateDescIdAsc(email, org.springframework.data.domain.Limit.of(500));
    String was = rows.stream().map(a -> String.valueOf(a.getDateOfBirth())).distinct()
        .collect(java.util.stream.Collectors.joining(", "));
    ages.deleteAll(rows);
    log.info("Admin {} cleared {} date-of-birth record(s) for {}", me, rows.size(), email);
    trail("date_of_birth_reset", me, "Cleared the date of birth on record for " + email
        + (rows.isEmpty() ? " (none on record)" : " (was " + was + ")"));
    return ResponseEntity.ok(Map.of("ok", true, "removed", rows.size(),
        "message", rows.isEmpty()
            ? "No date of birth was on record for " + email + "."
            : "Cleared. " + email + "'s next entry will record the date of birth they enter then."));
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
  private com.fiftythree.challenges.misc.AgeAttestationQueryRepository ages;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setAges(com.fiftythree.challenges.misc.AgeAttestationQueryRepository ages) {
    this.ages = ages;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setAudit(com.fiftythree.challenges.compliance.ComplianceAuditService audit) {
    this.audit = audit;
  }

}
