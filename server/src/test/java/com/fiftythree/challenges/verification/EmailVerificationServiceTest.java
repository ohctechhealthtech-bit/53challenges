package com.fiftythree.challenges.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.entity.EmailVerificationEntity;
import com.fiftythree.challenges.mail.MailService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Email codes sent and checked by this site (Phase 3). */
class EmailVerificationServiceTest {

  private static final String EMAIL = "entrant@example.com";
  private final List<EmailVerificationEntity> rows = new ArrayList<>();
  private final EmailVerificationQueryRepository repo = mock(EmailVerificationQueryRepository.class);
  private final MailService mail = mock(MailService.class);
  private EmailVerificationService service;

  @BeforeEach
  void setUp() {
    when(repo.save(any())).thenAnswer(i -> {
      EmailVerificationEntity e = i.getArgument(0);
      rows.remove(e);
      rows.add(e);
      return e;
    });
    when(repo.findRecentForEmail(anyString(), anyString())).thenAnswer(i -> rows.stream()
        .filter(r -> r.getEmail().equals(i.getArgument(0)) && r.getPurpose().equals(i.getArgument(1)))
        .sorted(Comparator.comparing(EmailVerificationEntity::getCreatedDate).reversed()
            .thenComparing(r -> -rows.indexOf(r)))
        .toList());
    when(repo.findUsable(anyString(), anyString(), anyString())).thenAnswer(i -> rows.stream()
        .filter(r -> r.getEmail().equals(i.getArgument(0)) && r.getPurpose().equals(i.getArgument(1))
            && i.getArgument(2).equals(r.getToken()) && Boolean.TRUE.equals(r.getVerified())
            && !Boolean.TRUE.equals(r.getConsumed()))
        .toList());
    when(mail.isConfigured()).thenReturn(true);
    when(mail.trySend(anyString(), anyString(), anyString())).thenReturn(null);
    service = new EmailVerificationService(repo, mail);
  }

  private String lastCode() {
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail, org.mockito.Mockito.atLeastOnce()).trySend(eq(EMAIL), anyString(), body.capture());
    Matcher m = Pattern.compile("(\\d{6})").matcher(body.getValue());
    assertTrue(m.find());
    return m.group(1);
  }

  @Test
  void aCodeIsEmailedFromHereAndOnlyItsHashIsStored() {
    service.send(EMAIL, "challenge_entry");
    String code = lastCode();
    assertEquals(1, rows.size());
    assertNotEquals(code, rows.get(0).getCode());
    assertEquals(64, rows.get(0).getCode().length());
  }

  @Test
  void theRightCodeGivesATokenTheSubmissionAccepts() {
    service.send(EMAIL, "challenge_entry");
    Map<String, Object> r = service.confirm(EMAIL, "challenge_entry", lastCode());
    String token = (String) r.get("verification_token");
    assertNotNull(token);
    assertNotNull(service.check(EMAIL, "challenge_entry", token));
    // Not for another purpose or address.
    assertThrows(IllegalStateException.class, () -> service.check(EMAIL, "guardian_consent", token));
    assertThrows(IllegalStateException.class, () -> service.check("other@example.com", "challenge_entry", token));
  }

  @Test
  void aWrongCodeIsRefusedAndFiveWrongCodesEndIt() {
    service.send(EMAIL, "challenge_entry");
    String right = lastCode();
    String wrong = right.equals("000000") ? "111111" : "000000";
    for (int i = 0; i < EmailVerificationService.MAX_ATTEMPTS; i++) {
      assertNotNull(service.confirm(EMAIL, "challenge_entry", wrong).get("error"));
    }
    assertNotNull(service.confirm(EMAIL, "challenge_entry", right).get("error"),
        "after five wrong tries even the right code no longer works");
  }

  @Test
  void requestingCodesIsRateLimited() {
    for (int i = 0; i < EmailVerificationService.SENDS_PER_WINDOW; i++) {
      service.send(EMAIL, "challenge_entry");
    }
    assertThrows(IllegalStateException.class, () -> service.send(EMAIL, "challenge_entry"));
  }

  @Test
  void sponsorCodesAreIssuedAndCheckedHereToo() {
    service.send(EMAIL, "sponsor_application");
    Map<String, Object> out = service.confirm(EMAIL, "sponsor_application", lastCode());
    assertTrue(String.valueOf(out.get("verification_token")).length() > 10, out.toString());
  }

  @Test
  void anUnknownPurposeIsRefused() {
    assertThrows(IllegalArgumentException.class, () -> service.send(EMAIL, "anything"));
  }
}
