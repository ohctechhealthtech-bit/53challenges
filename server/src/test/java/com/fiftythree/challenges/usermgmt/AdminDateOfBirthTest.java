package com.fiftythree.challenges.usermgmt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.auth.LocalAccountService;
import com.fiftythree.challenges.entity.AgeAttestationEntity;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.misc.AgeAttestationQueryRepository;
import com.fiftythree.challenges.security.CallerResolver;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.user.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;
import org.springframework.http.ResponseEntity;

/** Admins can see and clear the date of birth the entry age check uses. */
class AdminDateOfBirthTest {

  private static final String EMAIL = "entrant@example.com";

  private CallerResolver caller;
  private AgeAttestationQueryRepository ages;
  private AdminUsersController controller;

  @BeforeEach
  void setUp() {
    caller = mock(CallerResolver.class);
    ages = mock(AgeAttestationQueryRepository.class);
    controller = new AdminUsersController(mock(UserDirectory.class), mock(UserRepository.class),
        mock(LocalAccountService.class), mock(ChallengeApiClient.class), caller, mock(MailService.class));
    controller.setAges(ages);
    when(caller.email("admin")).thenReturn("admin@example.com");
    when(caller.isAdmin("admin")).thenReturn(true);
    when(caller.email("user")).thenReturn("user@example.com");
    when(caller.isAdmin("user")).thenReturn(false);
  }

  private static AgeAttestationEntity row(LocalDate dob) {
    AgeAttestationEntity a = new AgeAttestationEntity();
    a.setEmail(EMAIL);
    a.setDateOfBirth(dob);
    a.setCreatedDate(Instant.now());
    return a;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> body(ResponseEntity<?> r) {
    return (Map<String, Object>) r.getBody();
  }

  @Test
  void showsTheDateOnRecordAndWhetherItIsUnderSixteen() {
    LocalDate child = LocalDate.now().minusYears(10);
    when(ages.findLatestByEmail(EMAIL)).thenReturn(List.of(row(child)));
    ResponseEntity<?> r = controller.handle(Map.of("session_token", "admin", "action", "date_of_birth", "email", EMAIL));
    assertEquals(200, r.getStatusCode().value());
    assertEquals(true, body(r).get("on_record"));
    assertEquals(child.toString(), body(r).get("date_of_birth"));
    assertEquals(true, body(r).get("under_16"));
  }

  @Test
  void resetRemovesEveryRecordForThatEmail() {
    List<AgeAttestationEntity> rows = List.of(row(LocalDate.now().minusYears(10)), row(LocalDate.of(1999, 11, 17)));
    when(ages.findByEmailOrderByCreatedDateDescIdAsc(eq(EMAIL), any(Limit.class))).thenReturn(rows);
    ResponseEntity<?> r = controller.handle(Map.of("session_token", "admin", "action", "reset_date_of_birth", "email", EMAIL));
    assertEquals(200, r.getStatusCode().value());
    assertEquals(2, body(r).get("removed"));
    verify(ages).deleteAll(rows);
  }

  @Test
  void onlyAdminsCanResetADateOfBirth() {
    ResponseEntity<?> r = controller.handle(Map.of("session_token", "user", "action", "reset_date_of_birth", "email", EMAIL));
    assertEquals(403, r.getStatusCode().value());
    verify(ages, never()).deleteAll(anyIterable());
  }
}
