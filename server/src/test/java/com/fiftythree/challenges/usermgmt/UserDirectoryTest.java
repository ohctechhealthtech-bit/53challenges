package com.fiftythree.challenges.usermgmt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.auth.LocalAccountEntity;
import com.fiftythree.challenges.auth.LocalAccountRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.entity.EntryRepository;
import com.fiftythree.challenges.entity.JudgeProfileRepository;
import com.fiftythree.challenges.entity.PartnerInquiryRepository;
import com.fiftythree.challenges.entity.SponsorProfileRepository;
import com.fiftythree.challenges.host.HostAccessService;
import com.fiftythree.challenges.signoff.HostSignoffRepository;
import com.fiftythree.challenges.user.UserEntity;
import com.fiftythree.challenges.user.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** One row per person, and searches that cover the whole list. */
class UserDirectoryTest {

  private final LocalAccountRepository accounts = mock(LocalAccountRepository.class);
  private final UserRepository users = mock(UserRepository.class);
  private final EntryRepository entries = mock(EntryRepository.class);
  private UserDirectory dir;

  @BeforeEach
  void setUp() {
    LocalAccountEntity lotte = new LocalAccountEntity();
    lotte.setId("acc1");
    lotte.setEmail("lare0902@gmail.com");
    lotte.setFullName("Lotte");
    lotte.setEmailVerified(true);
    lotte.setCreatedDate(Instant.parse("2026-11-19T00:00:00Z"));
    LocalAccountEntity pending = new LocalAccountEntity();
    pending.setId("acc2");
    pending.setEmail("new@example.com");
    pending.setEmailVerified(false);
    pending.setCreatedDate(Instant.parse("2026-11-20T00:00:00Z"));
    when(accounts.findAll()).thenReturn(List.of(lotte, pending));

    UserEntity adminRow = new UserEntity();
    adminRow.setId("u1");
    adminRow.setEmail("LARE0902@gmail.com");
    adminRow.setRole("admin");
    UserEntity suspended = new UserEntity();
    suspended.setId("u2");
    suspended.setEmail("bad@example.com");
    suspended.setRole("user");
    suspended.setDisabled(true);
    when(users.findAll()).thenReturn(List.of(adminRow, suspended));

    List<EntryEntity> es = new ArrayList<>();
    for (int i = 0; i < 60; i++) {
      EntryEntity e = new EntryEntity();
      e.setCreatorEmail("singer" + i + "@example.com");
      e.setCreatorName("Singer " + i);
      e.setState(i % 2 == 0 ? "QLD" : "NSW");
      e.setChallengeId("ch1");
      e.setChallengeTitle("Sing as Kind");
      e.setCreatedDate(Instant.parse("2026-11-10T00:00:00Z").plusSeconds(i));
      es.add(e);
    }
    when(entries.findAll()).thenReturn(es);

    HostAccessService hosts = mock(HostAccessService.class);
    when(hosts.hostApplicants()).thenReturn(Map.of("host@example.com", Instant.parse("2026-11-01T00:00:00Z")));
    dir = new UserDirectory(accounts, users, entries, mock(JudgeProfileRepository.class),
        mock(SponsorProfileRepository.class), mock(PartnerInquiryRepository.class),
        mock(HostSignoffRepository.class), hosts);
  }

  private Map<String, Object> search(String q, boolean exact, String role, String status, String location,
      String challenge, int page) {
    return dir.search(new UserDirectory.Query(q, exact, role, status, "", location, challenge, "", "", page, 25));
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> rows(Map<String, Object> r) {
    return (List<Map<String, Object>>) r.get("users");
  }

  @Test
  void onePersonFromSeveralTablesIsOneRow() {
    Map<String, Object> r = search("lare0902", false, "", "", "", "", 1);
    assertEquals(1, r.get("total"));
    Map<String, Object> lotte = rows(r).get(0);
    assertEquals("Lotte", lotte.get("name"));
    assertEquals(true, lotte.get("is_admin"));
    assertEquals("active", lotte.get("status"));
  }

  @Test
  void searchCoversTheWholeListNotJustAPage() {
    Map<String, Object> r = search("singer 59", false, "", "", "", "", 1);
    assertEquals(1, r.get("total"), "found although it sorts onto a later page");
  }

  @Test
  void exactMatchIsForWholeEmailsAndIds() {
    assertEquals(0, search("singer1", true, "", "", "", "", 1).get("total"));
    assertEquals(1, search("singer1@example.com", true, "", "", "", "", 1).get("total"));
    assertEquals(1, search("acc2", true, "", "", "", "", 1).get("total"));
  }

  @Test
  void filtersCombineWithTheSearchTerm() {
    assertEquals(30, search("", false, "participant", "", "QLD", "", 1).get("total"));
    assertEquals(60, search("", false, "", "", "", "sing as", 1).get("total"));
    assertEquals(1, search("", false, "", "pending", "", "", 1).get("total"));
    assertEquals(1, search("", false, "", "suspended", "", "", 1).get("total"));
    assertEquals(1, search("", false, "host", "", "", "", 1).get("total"));
  }

  @Test
  void resultsArePagedWithCounts() {
    Map<String, Object> r = search("", false, "", "", "", "", 3);
    int all = (int) r.get("total");
    assertEquals(64, all);
    assertEquals(3, r.get("pages"));
    assertEquals(14, rows(r).size());
    assertTrue(rows(search("", false, "", "", "", "", 99)).size() > 0, "a page past the end shows the last page");
  }
}
