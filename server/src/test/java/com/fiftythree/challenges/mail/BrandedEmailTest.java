package com.fiftythree.challenges.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** The designed version of the site's plain-text emails. */
class BrandedEmailTest {

  private final BrandedEmail email = new BrandedEmail("https://53challenges.com");

  static final String CODE = "368971 is your 53 Challenges verification code.\n\n"
      + "Enter it on the sign-up page to finish creating your account. It expires in 15 minutes.\n\n"
      + "If you didn't try to create an account, you can ignore this email.";

  static final String INVITE = "Hi Raj,\n\nYou've taken part in 53 Challenges, so we've made a login for you with this "
      + "email address. Choose your password here to start using it (the link works once, for 7 days):\n"
      + "https://53challenges.com/reset-password?token=la_abc\n\n"
      + "With a login you can follow your entries, votes and applications in one place.\n\n"
      + "— The 53 Challenges team";

  static final String ALERT = "A new sponsorship application is waiting for a decision.\n\n"
      + "  From: Sam <sam@brand.com>\n  Organisation: Brand Co\n  Challenge idea: Big Idea\n\n"
      + "Review it here:\nhttps://53challenges.com/dashboard?tab=sponsors\n\n— 53 Challenges";

  @Test
  void aCodeIsShownLargeAndALinkBecomesAButton() throws Exception {
    String code = email.render("Your 53 Challenges verification code", CODE);
    assertTrue(code.contains("letter-spacing:10px") && code.contains(">368971</div>"));
    String invite = email.render("Your 53 Challenges login is ready", INVITE);
    assertTrue(invite.contains(">Set your password &rarr;</a>"));
    assertTrue(invite.contains("Warm regards,<br><strong"));
    String alert = email.render("New sponsor application waiting for approval", ALERT);
    assertTrue(alert.contains(">Organisation</td>"));
    assertTrue(alert.contains(">Open the dashboard &rarr;</a>"));

    // Samples to look at in a browser (target/email-samples).
    Path out = Path.of("target", "email-samples");
    Files.createDirectories(out);
    Files.writeString(out.resolve("code.html"), code);
    Files.writeString(out.resolve("invite.html"), invite);
    Files.writeString(out.resolve("alert.html"), alert);
  }

  @Test
  void nothingInAMessageCanInjectMarkup() {
    String html = email.render("<b>x</b>", "Hello <script>alert(1)</script>\n\n  Name: <img src=x onerror=1>");
    assertFalse(html.contains("<script>"));
    assertFalse(html.contains("<img src=x"));
    assertTrue(html.contains("&lt;script&gt;"));
  }

  @Test
  void buttonsAreLabelledByWhereTheyGo() {
    assertEquals("Sign in", BrandedEmail.labelFor("https://53challenges.com/login"));
    assertEquals("Review and respond", BrandedEmail.labelFor("https://53challenges.com/guardian/approve?x=1"));
    assertEquals("Open", BrandedEmail.labelFor("https://example.com/"));
  }
}
