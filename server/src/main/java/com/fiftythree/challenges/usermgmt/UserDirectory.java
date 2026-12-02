package com.fiftythree.challenges.usermgmt;

import com.fiftythree.challenges.auth.LocalAccountEntity;
import com.fiftythree.challenges.auth.LocalAccountRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.EntryRepository;
import com.fiftythree.challenges.entity.JudgeProfileEntity;
import com.fiftythree.challenges.entity.JudgeProfileRepository;
import com.fiftythree.challenges.entity.PartnerInquiryEntity;
import com.fiftythree.challenges.entity.PartnerInquiryRepository;
import com.fiftythree.challenges.entity.SponsorProfileEntity;
import com.fiftythree.challenges.entity.SponsorProfileRepository;
import com.fiftythree.challenges.host.HostAccessService;
import com.fiftythree.challenges.signoff.HostSignoffEntity;
import com.fiftythree.challenges.signoff.HostSignoffRepository;
import com.fiftythree.challenges.user.UserEntity;
import com.fiftythree.challenges.user.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Everyone this site knows about, one row per email, for admin user management.
 *
 * <p>People are spread over several tables: accounts made through "Create
 * account", the role table, entries, judge and sponsor profiles, host
 * applications and partner enquiries. They are merged here by email. The
 * merged list is rebuilt at most once a minute, then searched, filtered,
 * sorted and paged in memory, so a search always covers the whole list, not
 * just the page on screen. Hundreds or a few thousand people fit easily.
 *
 * <p>Only data this site holds. Accounts that exist only on the main 53 site
 * or on 53 Classes, and fields such as last login, bookings or classes, are
 * not here.
 */
@Service
public class UserDirectory {

  private static final Logger log = LoggerFactory.getLogger(UserDirectory.class);
  private static final long TTL_MS = 60_000;

  public static final List<String> ROLES = List.of("participant", "judge", "host", "sponsor", "admin");
  public static final List<String> STATUSES = List.of("active", "pending", "suspended");

  private final LocalAccountRepository accounts;
  private final UserRepository users;
  private final EntryRepository entries;
  private final JudgeProfileRepository judges;
  private final SponsorProfileRepository sponsors;
  private final PartnerInquiryRepository inquiries;
  private final HostSignoffRepository signoffs;
  private final HostAccessService hosts;

  private volatile List<Person> cache;
  private volatile long cachedAt;

  public UserDirectory(LocalAccountRepository accounts, UserRepository users, EntryRepository entries,
      JudgeProfileRepository judges, SponsorProfileRepository sponsors, PartnerInquiryRepository inquiries,
      HostSignoffRepository signoffs, HostAccessService hosts) {
    this.accounts = accounts;
    this.users = users;
    this.entries = entries;
    this.judges = judges;
    this.sponsors = sponsors;
    this.inquiries = inquiries;
    this.signoffs = signoffs;
    this.hosts = hosts;
  }

  /** One person, merged from every source. */
  public static final class Person {
    String email;
    String id = "";
    String name = "";
    String phone = "";
    String organisation = "";
    final Set<String> roles = new TreeSet<>();
    final Set<String> locations = new TreeSet<>();
    final Map<String, String> challenges = new LinkedHashMap<>(); // id -> title
    final Set<String> sources = new TreeSet<>();
    boolean hasLocalAccount;
    boolean verified;
    boolean suspended;
    boolean admin;
    /** Has an entry marked as a child's or teen's: never given a login of their own. */
    boolean minor;
    Instant joined;
    Instant lastEntry;
    int entryCount;

    String status() {
      if (suspended) {
        return "suspended";
      }
      return hasLocalAccount && !verified ? "pending" : "active";
    }

    Map<String, Object> toMap() {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("email", email);
      m.put("id", id);
      m.put("name", name);
      m.put("phone", phone);
      m.put("organisation", organisation);
      m.put("roles", new ArrayList<>(roles));
      m.put("status", status());
      m.put("verified", verified);
      m.put("has_account", hasLocalAccount);
      m.put("is_admin", admin);
      m.put("locations", new ArrayList<>(locations));
      List<Map<String, String>> ch = new ArrayList<>();
      challenges.forEach((cid, title) -> ch.add(Map.of("id", cid, "title", title)));
      m.put("challenges", ch);
      m.put("entry_count", entryCount);
      m.put("joined", joined == null ? null : joined.toString());
      m.put("last_entry", lastEntry == null ? null : lastEntry.toString());
      m.put("sources", new ArrayList<>(sources));
      return m;
    }
  }

  /**
   * People listed without a login who may be given one: not suspended and
   * with no child's or teen's entry. Name included for the invitation.
   */
  public List<Map<String, String>> contactsWithoutLogin() {
    List<Map<String, String>> out = new ArrayList<>();
    for (Person p : all()) {
      if (p.hasLocalAccount || p.suspended || p.minor || p.email == null || !p.email.contains("@")) continue;
      out.add(Map.of("email", p.email, "name", p.name == null ? "" : p.name));
    }
    return out;
  }

  public void invalidate() {
    cache = null;
  }

  /** The whole list, rebuilt when older than a minute. */
  public List<Person> all() {
    List<Person> c = cache;
    if (c != null && System.currentTimeMillis() - cachedAt < TTL_MS) {
      return c;
    }
    Map<String, Person> byEmail = new LinkedHashMap<>();

    each("local_account", accounts::findAll, (LocalAccountEntity a) -> {
      Person p = person(byEmail, a.getEmail());
      if (p == null) return;
      p.hasLocalAccount = true;
      p.verified |= a.isEmailVerified();
      p.id = firstNonBlank(p.id, a.getId());
      p.name = firstNonBlank(a.getFullName(), p.name);
      p.joined = earliest(p.joined, a.getCreatedDate());
      p.sources.add("account");
    });
    each("user", users::findAll, (UserEntity u) -> {
      Person p = person(byEmail, u.getEmail());
      if (p == null) return;
      p.id = firstNonBlank(u.getId(), p.id);
      p.name = firstNonBlank(p.name, u.getFullName());
      p.suspended |= u.isDisabled();
      if ("admin".equals(u.getRole()) || "creator".equals(u.getRole())) {
        p.admin = true;
        p.roles.add("admin");
      }
      p.joined = earliest(p.joined, u.getCreatedDate());
      p.sources.add("role");
    });
    each("entry", entries::findAll, (EntryEntity e) -> {
      Person p = person(byEmail, e.getCreatorEmail());
      if (p == null) return;
      p.roles.add("participant");
      p.minor |= Boolean.TRUE.equals(e.getIsMinor());
      p.name = firstNonBlank(p.name, e.getCreatorName());
      addLocation(p, e.getState());
      if (e.getChallengeId() != null && !e.getChallengeId().isBlank()) {
        p.challenges.putIfAbsent(e.getChallengeId(), firstNonBlank(e.getChallengeTitle(), e.getChallengeId()));
      }
      p.entryCount++;
      p.lastEntry = latest(p.lastEntry, e.getCreatedDate());
      p.joined = earliest(p.joined, e.getCreatedDate());
      p.sources.add("entry");
    });
    each("judge_profile", judges::findAll, (JudgeProfileEntity j) -> {
      Person p = person(byEmail, j.getEmail());
      if (p == null) return;
      p.roles.add("judge");
      p.name = firstNonBlank(p.name, j.getName());
      addLocation(p, j.getState());
      p.joined = earliest(p.joined, j.getCreatedDate());
      p.sources.add("judge");
    });
    each("sponsor_profile", sponsors::findAll, (SponsorProfileEntity s) -> {
      Person p = person(byEmail, s.getContactEmail());
      if (p == null) return;
      p.roles.add("sponsor");
      p.name = firstNonBlank(p.name, s.getContactName(), s.getName());
      p.organisation = firstNonBlank(p.organisation, s.getOrganisation(), s.getName());
      p.joined = earliest(p.joined, s.getCreatedDate());
      p.sources.add("sponsor");
    });
    each("partner_inquiry", inquiries::findAll, (PartnerInquiryEntity q) -> {
      Person p = person(byEmail, q.getContactEmail());
      if (p == null) return;
      p.roles.add("sponsor");
      p.name = firstNonBlank(p.name, q.getContactName());
      p.phone = firstNonBlank(p.phone, q.getContactPhone());
      p.organisation = firstNonBlank(p.organisation, q.getCompanyName());
      p.joined = earliest(p.joined, q.getCreatedDate());
      p.sources.add("enquiry");
    });
    try {
      hosts.hostApplicants().forEach((email, at) -> {
        Person p = person(byEmail, email);
        if (p == null) return;
        p.roles.add("host");
        p.joined = earliest(p.joined, Instant.EPOCH.equals(at) ? null : at);
        p.sources.add("host");
      });
    } catch (Exception e) {
      log.warn("User directory: host applications unreadable: {}", e.toString());
    }
    each("host_signoff", signoffs::findAll, (HostSignoffEntity s) -> {
      Person p = person(byEmail, s.getHostEmail());
      if (p == null) return;
      p.roles.add("host");
      p.sources.add("host");
    });

    List<Person> built = new ArrayList<>(byEmail.values());
    cache = built;
    cachedAt = System.currentTimeMillis();
    return built;
  }

  /** The query an admin builds in the Users tab. */
  public record Query(String q, boolean exact, String role, String status, String verified,
      String location, String challenge, String sort, String dir, int page, int pageSize) {}

  /** Search, filter, sort and page over the whole list. */
  public Map<String, Object> search(Query query) {
    String q = norm(query.q());
    List<Person> matched = new ArrayList<>();
    for (Person p : all()) {
      if (!q.isEmpty() && !matchesText(p, q, query.exact())) continue;
      if (!blank(query.role()) && !p.roles.contains(query.role())) continue;
      if (!blank(query.status()) && !query.status().equals(p.status())) continue;
      if ("yes".equals(query.verified()) && !p.verified) continue;
      if ("no".equals(query.verified()) && p.verified) continue;
      // Has a login on this site, or is only a contact (entrant, sponsor, judge,
      // enquirer or host who never made one).
      if ("account".equals(query.verified()) && !p.hasLocalAccount) continue;
      if ("no_account".equals(query.verified()) && p.hasLocalAccount) continue;
      if (!blank(query.location()) && p.locations.stream().noneMatch(l -> l.equalsIgnoreCase(query.location()))) continue;
      if (!blank(query.challenge()) && !inChallenge(p, norm(query.challenge()))) continue;
      matched.add(p);
    }

    Comparator<Person> order = switch (blank(query.sort()) ? "joined" : query.sort()) {
      case "name" -> Comparator.comparing((Person p) -> norm(p.name.isBlank() ? p.email : p.name));
      case "email" -> Comparator.comparing((Person p) -> p.email);
      case "last_entry" -> Comparator.comparing((Person p) -> p.lastEntry, Comparator.nullsFirst(Comparator.naturalOrder()));
      default -> Comparator.comparing((Person p) -> p.joined, Comparator.nullsFirst(Comparator.naturalOrder()));
    };
    boolean asc = "asc".equals(query.dir()) || (blank(query.dir()) && Set.of("name", "email").contains(query.sort()));
    matched.sort(asc ? order : order.reversed());

    int size = Math.max(5, Math.min(100, query.pageSize() <= 0 ? 25 : query.pageSize()));
    int pages = Math.max(1, (matched.size() + size - 1) / size);
    int page = Math.max(1, Math.min(pages, query.page() <= 0 ? 1 : query.page()));
    List<Map<String, Object>> rows = new ArrayList<>();
    for (Person p : matched.subList(Math.min(matched.size(), (page - 1) * size), Math.min(matched.size(), page * size))) {
      rows.add(p.toMap());
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("users", rows);
    out.put("total", matched.size());
    out.put("all_total", all().size());
    out.put("page", page);
    out.put("pages", pages);
    out.put("page_size", size);
    out.put("facets", facets());
    return out;
  }

  /** The values the filter menus offer, from the whole list. */
  private Map<String, Object> facets() {
    Set<String> locations = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    Map<String, String> challenges = new LinkedHashMap<>();
    for (Person p : all()) {
      locations.addAll(p.locations);
      p.challenges.forEach(challenges::putIfAbsent);
    }
    List<Map<String, String>> ch = new ArrayList<>();
    challenges.entrySet().stream()
        .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
        .forEach(e -> ch.add(Map.of("id", e.getKey(), "title", e.getValue())));
    Map<String, Object> f = new LinkedHashMap<>();
    f.put("roles", ROLES);
    f.put("statuses", STATUSES);
    f.put("locations", new ArrayList<>(locations));
    f.put("challenges", ch);
    return f;
  }

  public Person find(String email) {
    String key = norm(email);
    for (Person p : all()) {
      if (p.email.equals(key)) return p;
    }
    return null;
  }

  // ─────────────────────────────── helpers ───────────────────────────────

  private static boolean matchesText(Person p, String q, boolean exact) {
    if (exact) {
      // Exact for identifiers: the whole email or id.
      return p.email.equals(q) || norm(p.id).equals(q);
    }
    if (p.email.contains(q) || norm(p.id).contains(q) || norm(p.name).contains(q)
        || norm(p.organisation).contains(q) || digits(p.phone).contains(digits(q)) && digits(q).length() >= 4) {
      return true;
    }
    // Every word of a multi-word search must match somewhere (e.g. "lotte qld").
    String[] words = q.split("\\s+");
    if (words.length < 2) return false;
    String hay = String.join(" ", p.email, norm(p.name), norm(p.organisation), norm(p.id),
        String.join(" ", p.locations).toLowerCase(Locale.ROOT), String.join(" ", p.roles));
    for (String w : words) {
      if (!hay.contains(w)) return false;
    }
    return true;
  }

  private static boolean inChallenge(Person p, String c) {
    for (Map.Entry<String, String> e : p.challenges.entrySet()) {
      if (norm(e.getKey()).equals(c) || norm(e.getValue()).contains(c)) return true;
    }
    return false;
  }

  private static <T> void each(String what, Supplier<? extends Collection<T>> rows, java.util.function.Consumer<T> add) {
    try {
      for (T row : rows.get()) {
        add.accept(row);
      }
    } catch (Exception e) {
      // One unreadable table must not empty the whole directory.
      log.warn("User directory: {} unreadable: {}", what, e.toString());
    }
  }

  private static Person person(Map<String, Person> byEmail, String rawEmail) {
    String email = norm(rawEmail);
    if (email.isEmpty() || !email.contains("@")) return null;
    return byEmail.computeIfAbsent(email, k -> {
      Person p = new Person();
      p.email = k;
      return p;
    });
  }

  private static void addLocation(Person p, String state) {
    if (state != null && !state.isBlank()) p.locations.add(state.trim().toUpperCase(Locale.ROOT));
  }

  private static Instant earliest(Instant a, Instant b) {
    if (a == null) return b;
    if (b == null) return a;
    return a.isBefore(b) ? a : b;
  }

  private static Instant latest(Instant a, Instant b) {
    if (a == null) return b;
    if (b == null) return a;
    return a.isAfter(b) ? a : b;
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) return v.trim();
    }
    return "";
  }

  private static String digits(String v) {
    return v == null ? "" : v.replaceAll("\\D", "");
  }

  static boolean blank(String v) {
    return v == null || v.isBlank();
  }

  static String norm(String v) {
    return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
  }
}
