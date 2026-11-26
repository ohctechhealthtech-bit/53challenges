package com.fiftythree.challenges.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.auth.LocalAccountRepository;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.EntryRepository;
import com.fiftythree.challenges.host.HostInvoiceQueryRepository;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.marketing.AudienceQueryRepository;
import com.fiftythree.challenges.misc.AgeAttestationQueryRepository;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.security.SessionRevocations;
import com.fiftythree.challenges.support.ApiErrors;
import com.fiftythree.challenges.user.UserRepository;
import com.fiftythree.challenges.vote.VoteRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * A person's own data: download it, or delete the account.
 *
 * <p>Before this there was no way to do either except emailing us. Deleting
 * removes the sign-in, profile, votes, age record and mailing-list entry,
 * withdraws and anonymises the person's entries held here, and signs them out
 * everywhere. Tax invoices are kept (the law requires it), and the team is
 * emailed to remove anything held on the partner site.
 */
@RestController
public class AccountDataController {

  private static final Logger log = LoggerFactory.getLogger(AccountDataController.class);
  static final String CONFIRMATION = "DELETE MY ACCOUNT";
  private static final Set<String> ADMIN_ROLES = Set.of("admin", "creator");

  private final CallerResolver caller;
  private final LocalAccountRepository accounts;
  private final UserRepository users;
  private final VoteRepository votes;
  private final EntryQueryRepository entryQueries;
  private final EntryRepository entries;
  private final AgeAttestationQueryRepository ages;
  private final AudienceQueryRepository audience;
  private final HostInvoiceQueryRepository invoices;
  private final ObjectMapper mapper;
  private SessionRevocations revocations;
  private MailService mail;

  public AccountDataController(CallerResolver caller, LocalAccountRepository accounts, UserRepository users,
      VoteRepository votes, EntryQueryRepository entryQueries, EntryRepository entries,
      AgeAttestationQueryRepository ages, AudienceQueryRepository audience,
      HostInvoiceQueryRepository invoices, ObjectMapper mapper) {
    this.caller = caller;
    this.accounts = accounts;
    this.users = users;
    this.votes = votes;
    this.entryQueries = entryQueries;
    this.entries = entries;
    this.ages = ages;
    this.audience = audience;
    this.invoices = invoices;
    this.mapper = mapper;
  }

  @Autowired(required = false)
  public void setRevocations(SessionRevocations revocations) {
    this.revocations = revocations;
  }

  @Autowired(required = false)
  public void setMail(MailService mail) {
    this.mail = mail;
  }

  @PostMapping("/api/apps/{appId}/functions/accountData")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> request = body == null ? Map.of() : body;
    String email = caller.email(str(request.get("session_token")));
    if (email == null) {
      return ResponseEntity.status(401).body(Map.of("error", "Please sign in."));
    }
    try {
      return switch (str(request.get("action"))) {
        case "export" -> ResponseEntity.ok(export(email));
        case "delete" -> delete(email, str(request.get("confirm")));
        default -> ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
      };
    } catch (Exception e) {
      log.error("accountData failed for {}", email, e);
      return ApiErrors.internal(e);
    }
  }

  Map<String, Object> export(String email) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("exported_at", Instant.now().toString());
    out.put("email", email);
    accounts.findByEmail(email).ifPresent(a -> {
      Map<String, Object> account = new LinkedHashMap<>();
      account.put("full_name", a.getFullName());
      account.put("email_verified", a.isEmailVerified());
      account.put("created", String.valueOf(a.getCreatedDate()));
      out.put("account", account);
    });
    List<Map<String, Object>> profiles = new ArrayList<>();
    users.findAllByEmail(email).forEach(u -> {
      Map<String, Object> p = new LinkedHashMap<>();
      p.put("full_name", u.getFullName());
      p.put("role", u.getRole());
      profiles.add(p);
    });
    out.put("profile", profiles);
    List<Map<String, Object>> dob = new ArrayList<>();
    ages.findByEmailOrderByCreatedDateDescIdAsc(email, Limit.of(50)).forEach(a -> {
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("date_of_birth", String.valueOf(a.getDateOfBirth()));
      r.put("status", a.getStatus());
      r.put("recorded", String.valueOf(a.getCreatedDate()));
      dob.add(r);
    });
    out.put("age_records", dob);
    List<Map<String, Object>> mine = new ArrayList<>();
    for (EntryEntity e : entryQueries.findByCreatorEmail(email)) {
      Map<String, Object> row = mapper.convertValue(e, new com.fasterxml.jackson.core.type.TypeReference<>() {});
      row.remove("reviewer_email");
      row.remove("reviewer_id");
      row.remove("moderation_batch_id");
      mine.add(row);
    }
    out.put("entries", mine);
    List<Map<String, Object>> cast = new ArrayList<>();
    votes.findByUserEmail(email).forEach(v -> {
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("entry_id", v.getEntryId());
      r.put("challenge_id", v.getChallengeId());
      r.put("voted_at", String.valueOf(v.getCreatedDate()));
      cast.add(r);
    });
    out.put("votes", cast);
    out.put("mailing_list", audience.findByEmail(email).stream()
        .map(a -> Map.of("subscribed_since", String.valueOf(a.getCreatedDate()))).toList());
    out.put("invoices", invoices.findByOwner(email, Limit.of(200)).stream().map(i -> {
      Map<String, Object> r = new LinkedHashMap<>();
      r.put("label", i.getLabel());
      r.put("amount_cents", i.getAmount());
      r.put("status", i.getStatus());
      r.put("paid_at", String.valueOf(i.getPaidAt()));
      return r;
    }).toList());
    out.put("note", "Entries to challenges run on our partner site are held there too; "
        + "email hello@53challenges.com for a copy of those.");
    return out;
  }

  @Transactional
  ResponseEntity<?> delete(String email, String confirm) {
    if (!CONFIRMATION.equals(confirm)) {
      return ResponseEntity.badRequest().body(Map.of(
          "error", "Type " + CONFIRMATION + " to confirm.", "needs_confirmation", true));
    }
    boolean admin = users.findAllByEmail(email).stream()
        .anyMatch(u -> ADMIN_ROLES.contains(String.valueOf(u.getRole())));
    if (admin) {
      return ResponseEntity.status(409).body(Map.of(
          "error", "Admin accounts are removed by another admin, not self-service."));
    }

    int withdrawn = 0;
    Instant now = Instant.now();
    for (EntryEntity e : entryQueries.findByCreatorEmail(email)) {
      e.setStatus("withdrawn");
      e.setCreatorName("Deleted account");
      e.setCreatorEmail("");
      e.setCreatorEmailMasked("");
      e.setCity("");
      e.setGuardianName("");
      e.setGuardianEmail("");
      e.setGuardianMobile("");
      e.setGuardianAddress("");
      e.setGuardianRelationship("");
      e.setUpdatedDate(now);
      entries.save(e);
      withdrawn++;
    }
    votes.deleteAll(votes.findByUserEmail(email));
    ages.deleteAll(ages.findByEmailOrderByCreatedDateDescIdAsc(email, Limit.of(500)));
    audience.deleteAll(audience.findByEmail(email));
    users.deleteAll(users.findAllByEmail(email));
    accounts.findByEmail(email).ifPresent(accounts::delete);
    if (revocations != null) {
      revocations.revokeAll(email);
    }
    caller.forgetSuspension(email);

    if (mail != null) {
      String body = "A person deleted their 53 Challenges account: " + email + "\n\n"
          + "Removed here: sign-in, profile, votes, age record, mailing list; " + withdrawn
          + " entr" + (withdrawn == 1 ? "y" : "ies") + " withdrawn and anonymised. Tax invoices kept.\n\n"
          + "To do: remove their data from the partner (main) site and any files they uploaded, "
          + "and confirm to them by email.";
      for (String to : users.findAdminEmails(Limit.of(5))) {
        mail.send(to, "Account deleted: follow-up needed", body);
      }
    }
    log.info("Account deleted by its owner: {} ({} entries withdrawn)", email, withdrawn);
    return ResponseEntity.ok(Map.of("success", true, "entries_withdrawn", withdrawn));
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
