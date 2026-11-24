package com.fiftythree.challenges.sponsor;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fiftythree.challenges.auth.LocalAccountService;
import com.fiftythree.challenges.entity.SponsorProfileRepository;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.moderation.ModerationRouting;
import com.fiftythree.challenges.upstream.ChallengeApiClient;
import com.fiftythree.challenges.user.UserEntity;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** A sponsor application: the applicant is confirmed (with a login if new) and every admin is alerted. */
class SponsorPipelineTest {

  private final LocalAccountService accounts = mock(LocalAccountService.class);
  private final MailService mail = mock(MailService.class);
  private final ModerationRouting routing = mock(ModerationRouting.class);
  private SponsorPipeline pipeline;

  @BeforeEach
  void setUp() {
    UserEntity admin = new UserEntity();
    admin.setEmail("admin@53.com");
    admin.setRole("admin");
    when(routing.adminUsers()).thenReturn(List.of(admin));
    when(mail.send(anyString(), anyString(), anyString())).thenReturn(true);
    pipeline = new SponsorPipeline(accounts, mail, routing, mock(ChallengeApiClient.class),
        mock(SponsorProfileRepository.class), "https://53challenges.com");
  }

  @Test
  void aNewApplicantIsSentTheirSignInAndAdminsAreAlerted() {
    when(accounts.provisionWithTemporaryPassword("sam@brand.com", "Sam")).thenReturn(Optional.of("53-TEMPpass12"));

    pipeline.afterApplication("Sam@Brand.com", "Sam", "Brand Co", "Big Idea", null);

    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).send(eq("sam@brand.com"), eq("We've received your sponsorship application"), body.capture());
    assertTrue(body.getValue().contains("53-TEMPpass12"));
    assertTrue(body.getValue().contains("User ID (email): sam@brand.com"));
    verify(mail).send(eq("admin@53.com"), eq("New sponsor application waiting for approval"), anyString());
  }

  @Test
  void someoneAlreadySignedInIsNotGivenASecondPassword() {
    pipeline.afterApplication("sam@brand.com", "Sam", "Brand Co", "", "sam@brand.com");

    verify(accounts, never()).provisionWithTemporaryPassword(anyString(), anyString());
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).send(eq("sam@brand.com"), anyString(), body.capture());
    assertTrue(!body.getValue().contains("Temporary password"));
  }
}
