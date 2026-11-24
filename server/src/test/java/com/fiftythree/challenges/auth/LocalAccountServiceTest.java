package com.fiftythree.challenges.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.mail.MailService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** "Create account" with a code sent through our own mail server. */
class LocalAccountServiceTest {

  private static final String EMAIL = "new@example.com";
  private static final String PASSWORD = "correct-horse";

  private final Map<String, LocalAccountEntity> rows = new HashMap<>();
  private final LocalAccountRepository repository = mock(LocalAccountRepository.class);
  private final MailService mail = mock(MailService.class);
  private Instant now = Instant.parse("2026-11-17T00:00:00Z");
  private LocalAccountService service;

  @BeforeEach
  void setUp() {
    when(repository.findByEmail(anyString()))
        .thenAnswer(i -> Optional.ofNullable(rows.get((String) i.getArgument(0))));
    when(repository.findByResetTokenHash(anyString())).thenAnswer(i -> rows.values().stream()
        .filter(r -> i.getArgument(0).equals(r.getResetTokenHash())).findFirst());
    when(repository.save(any())).thenAnswer(i -> {
      LocalAccountEntity e = i.getArgument(0);
      rows.put(e.getEmail(), e);
      return e;
    });
    when(mail.isConfigured()).thenReturn(true);
    when(mail.send(anyString(), anyString(), anyString())).thenReturn(true);
    service = clockAt(now);
  }

  private LocalAccountService clockAt(Instant at) {
    return new LocalAccountService(repository, mail, Clock.fixed(at, ZoneOffset.UTC), "https://53challenges.com/");
  }

  /** The code from the last email sent. */
  private String lastCode() {
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail, org.mockito.Mockito.atLeastOnce()).send(eq(EMAIL), anyString(), body.capture());
    Matcher m = Pattern.compile("(\\d{6})").matcher(body.getValue());
    assertTrue(m.find(), "the email must contain the code");
    return m.group(1);
  }

  @Test
  void signingUpEmailsACodeAndConfirmingItSignsThePersonIn() {
    assertTrue(service.register(" New@Example.com ", PASSWORD, "New Person").succeeded());
    LocalAccountEntity row = rows.get(EMAIL);
    assertFalse(row.isEmailVerified(), "not an account until the code is confirmed");
    assertFalse(row.getPasswordHash().contains(PASSWORD), "only the hash is stored");

    LocalAccountService.Outcome done = service.verify(EMAIL, lastCode(), PASSWORD);

    assertTrue(done.succeeded());
    assertEquals(EMAIL, done.user().email());
    assertEquals("New Person", done.user().name());
    assertTrue(rows.get(EMAIL).isEmailVerified());
    assertNull(rows.get(EMAIL).getCodeHash(), "a used code cannot be used again");
    assertTrue(service.login(EMAIL, PASSWORD).isPresent());
  }

  @Test
  void anUnconfirmedSignUpCannotSignIn() {
    service.register(EMAIL, PASSWORD, "");
    assertTrue(service.login(EMAIL, PASSWORD).isEmpty());
  }

  @Test
  void aWrongPasswordCannotSignIn() {
    service.register(EMAIL, PASSWORD, "");
    service.verify(EMAIL, lastCode(), PASSWORD);
    assertTrue(service.login(EMAIL, "wrong-password").isEmpty());
  }

  @Test
  void aWrongCodeIsRefusedAndCountedAndFiveEndIt() {
    service.register(EMAIL, PASSWORD, "");
    String right = lastCode();
    String wrong = right.equals("000000") ? "111111" : "000000";
    for (int i = 0; i < LocalAccountService.MAX_ATTEMPTS; i++) {
      assertEquals(401, service.verify(EMAIL, wrong, PASSWORD).status());
    }
    assertEquals(429, service.verify(EMAIL, right, PASSWORD).status(),
        "after five misses even the right code is refused until a new one is sent");
  }

  @Test
  void anExpiredCodeIsRefused() {
    service.register(EMAIL, PASSWORD, "");
    String code = lastCode();
    LocalAccountService later = clockAt(now.plus(LocalAccountService.CODE_TTL).plusSeconds(1));
    assertEquals(410, later.verify(EMAIL, code, PASSWORD).status());
  }

  /**
   * Someone re-submits your address with their own password. The code goes to
   * your inbox; entering it must not confirm their password.
   */
  @Test
  void aCodeOnlyConfirmsThePasswordItWasRequestedWith() {
    service.register(EMAIL, PASSWORD, "");
    LocalAccountService later = clockAt(now.plus(Duration.ofMinutes(2)));
    later.register(EMAIL, "attackers-password", "");

    LocalAccountService.Outcome mine = later.verify(EMAIL, lastCode(), PASSWORD);

    assertFalse(mine.succeeded());
    assertFalse(rows.get(EMAIL).isEmailVerified());
  }

  @Test
  void aConfirmedAddressCannotBeRegisteredAgain() {
    service.register(EMAIL, PASSWORD, "");
    service.verify(EMAIL, lastCode(), PASSWORD);

    LocalAccountService.Outcome again =
        clockAt(now.plus(Duration.ofMinutes(5))).register(EMAIL, "another-password", "");

    assertEquals(409, again.status());
    assertTrue(service.login(EMAIL, PASSWORD).isPresent(), "the original password still works");
  }

  @Test
  void resendingWithinAMinuteIsRefused() {
    service.register(EMAIL, PASSWORD, "");
    assertEquals(429, clockAt(now.plusSeconds(30)).resend(EMAIL).status());
    assertTrue(clockAt(now.plusSeconds(61)).resend(EMAIL).succeeded());
  }

  @Test
  void aCodeThatCouldNotBeSentSaysSo() {
    when(mail.send(anyString(), anyString(), anyString())).thenReturn(false);

    LocalAccountService.Outcome outcome = service.register(EMAIL, PASSWORD, "");

    assertEquals(502, outcome.status());
    assertNull(rows.get(EMAIL).getCodeSentAt(), "they may ask again straight away");
  }

  @Test
  void withNoMailServerNothingIsPretendedToBeSent() {
    when(mail.isConfigured()).thenReturn(false);

    assertEquals(503, service.register(EMAIL, PASSWORD, "").status());
    verify(mail, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void aShortPasswordIsRefusedBeforeAnythingIsSent() {
    assertEquals(400, service.register(EMAIL, "short", "").status());
    verify(mail, never()).send(anyString(), anyString(), anyString());
    assertNotNull(service);
  }

  // ── Forgot password ──

  private void confirmedAccount() {
    service.register(EMAIL, PASSWORD, "");
    service.verify(EMAIL, lastCode(), PASSWORD);
  }

  /** The token from the last reset email's link. */
  private String lastResetToken() {
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail, org.mockito.Mockito.atLeastOnce()).send(eq(EMAIL), eq("Reset your 53 Challenges password"), body.capture());
    Matcher m = Pattern.compile("https://53challenges\\.com/reset-password\\?token=(la_[0-9a-f]{64})").matcher(body.getValue());
    assertTrue(m.find(), "the email must link to this site's reset page: " + body.getValue());
    return m.group(1);
  }

  @Test
  void aResetLinkSetsANewPasswordOnceOnly() {
    confirmedAccount();
    assertTrue(service.ownsAccount(EMAIL));
    assertTrue(service.requestReset(EMAIL).succeeded());
    String token = lastResetToken();
    assertTrue(LocalAccountService.isLocalResetToken(token));
    assertFalse(rows.get(EMAIL).getResetTokenHash().contains(token.substring(3)), "only the hash is stored");

    assertTrue(service.checkReset(token).succeeded());
    assertTrue(service.completeReset(token, "a-new-password").succeeded());

    assertTrue(service.login(EMAIL, "a-new-password").isPresent());
    assertTrue(service.login(EMAIL, PASSWORD).isEmpty(), "the old password stops working");
    assertEquals(410, service.completeReset(token, "third-password").status(), "a used link is dead");
  }

  @Test
  void anExpiredResetLinkIsRefused() {
    confirmedAccount();
    service.requestReset(EMAIL);
    String token = lastResetToken();
    LocalAccountService later = clockAt(now.plus(LocalAccountService.RESET_TTL).plusSeconds(1));
    assertFalse(later.checkReset(token).succeeded());
    assertEquals(410, later.completeReset(token, "a-new-password").status());
  }

  @Test
  void aNewerResetLinkReplacesTheOlderOne() {
    confirmedAccount();
    service.requestReset(EMAIL);
    String first = lastResetToken();
    service.requestReset(EMAIL);
    String second = lastResetToken();
    assertFalse(service.checkReset(first).succeeded());
    assertTrue(service.checkReset(second).succeeded());
  }

  @Test
  void anUnknownOrUnconfirmedAddressGetsNoEmailAndNoHint() {
    service.register(EMAIL, PASSWORD, ""); // pending, not confirmed
    assertFalse(service.ownsAccount(EMAIL));
    assertTrue(service.requestReset(EMAIL).succeeded());
    assertTrue(service.requestReset("nobody@example.com").succeeded());
    verify(mail, never()).send(anyString(), eq("Reset your 53 Challenges password"), anyString());
  }

  @Test
  void aTokenWithoutOurPrefixIsNeverTreatedAsOurs() {
    assertFalse(LocalAccountService.isLocalResetToken("abc123"));
    assertFalse(service.checkReset("abc123").succeeded());
  }

  @Test
  void aShortNewPasswordIsRefusedAndTheLinkSurvives() {
    confirmedAccount();
    service.requestReset(EMAIL);
    String token = lastResetToken();
    assertEquals(400, service.completeReset(token, "short").status());
    assertTrue(service.checkReset(token).succeeded());
  }

  // ── Accounts made for applicants ──

  @Test
  void anApplicantWithNoAccountGetsOneTheyCanSignInWith() {
    java.util.Optional<String> temp = service.provisionWithTemporaryPassword("Sponsor@Example.com", "Sam Sponsor");

    assertTrue(temp.isPresent());
    assertTrue(rows.get("sponsor@example.com").isEmailVerified());
    assertTrue(service.login("sponsor@example.com", temp.get()).isPresent());
  }

  @Test
  void someoneWhoAlreadyHasAnAccountKeepsIt() {
    service.register(EMAIL, PASSWORD, "");
    service.verify(EMAIL, lastCode(), PASSWORD);

    assertTrue(service.provisionWithTemporaryPassword(EMAIL, "X").isEmpty());
    assertTrue(service.login(EMAIL, PASSWORD).isPresent(), "their own password is untouched");
  }
}
