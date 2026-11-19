package com.fiftythree.challenges.quote;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.payments.StripeClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Quotes made here: the link goes to the request's own address, and Stripe decides "paid". */
class HostQuoteServiceTest {

  private static final String REQUEST = "req-1";
  private static final Instant NOW = Instant.parse("2026-11-19T00:00:00Z");

  private final ObjectMapper mapper = new ObjectMapper();
  private final List<HostQuoteEntity> rows = new ArrayList<>();
  private final HostQuoteRepository repository = mock(HostQuoteRepository.class);
  private final HostRequestLookup lookup = mock(HostRequestLookup.class);
  private final StripeClient stripe = mock(StripeClient.class);
  private final MailService mail = mock(MailService.class);
  private HostQuoteService service;
  private int sessions;

  @BeforeEach
  void setUp() {
    when(repository.save(any())).thenAnswer(i -> {
      HostQuoteEntity q = i.getArgument(0);
      rows.removeIf(r -> r.getId().equals(q.getId()));
      rows.add(q);
      return q;
    });
    when(repository.findByRequestIdAndStatus(anyString(), anyString())).thenAnswer(i -> rows.stream()
        .filter(r -> r.getRequestId().equals(i.getArgument(0)) && r.getStatus().equals(i.getArgument(1)))
        .toList());
    when(repository.findFirstByRequestIdOrderByCreatedDateDesc(anyString())).thenAnswer(i -> rows.stream()
        .filter(r -> r.getRequestId().equals(i.getArgument(0)))
        .max(Comparator.comparing(HostQuoteEntity::getCreatedDate).thenComparing(r -> rows.indexOf(r))));
    when(lookup.find(eq(REQUEST), anyString())).thenReturn(Optional.of(
        new HostRequestLookup.Applicant("local", "host@example.com", "Lotte", "Six-Word Stories", "")));
    when(stripe.isConfigured()).thenReturn(true);
    when(stripe.createCheckoutSession(anyLong(), anyString(), anyString(), anyString(), any(),
        anyString(), anyString(), anyLong(), any())).thenAnswer(i -> {
          sessions++;
          ObjectNode s = mapper.createObjectNode();
          s.put("id", "cs_" + sessions);
          s.put("url", "https://checkout.stripe.com/c/pay/cs_" + sessions);
          return s;
        });
    when(mail.send(anyString(), anyString(), anyString())).thenReturn(true);
    service = new HostQuoteService(repository, lookup, stripe, mail,
        Clock.fixed(NOW, ZoneOffset.UTC), "https://53challenges.com");
  }

  @Test
  void sendingChargesTheAmountAndEmailsTheRequestsOwnAddress() {
    HostQuoteService.Reply reply = service.send(REQUEST, 5500, "One-month run", "admin@53.com");

    assertEquals(200, reply.status());
    ArgumentCaptor<Long> cents = ArgumentCaptor.forClass(Long.class);
    verify(stripe).createCheckoutSession(cents.capture(), eq("aud"), eq("host@example.com"),
        anyString(), any(), anyString(), anyString(), anyLong(), any());
    assertEquals(550_000L, cents.getValue());
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(mail).send(eq("host@example.com"), anyString(), body.capture());
    assertTrue(body.getValue().contains("https://checkout.stripe.com/c/pay/cs_1"));
    assertTrue(body.getValue().contains("A$5,500.00"));
    assertEquals("pending", reply.body().get("payment_status"));
    assertEquals("5500.00", reply.body().get("quote_amount"));
  }

  @Test
  void resendingCancelsTheEarlierLink() {
    service.send(REQUEST, 5500, "", "admin@53.com");
    service.send(REQUEST, "4800.50", "", "admin@53.com");

    verify(stripe).expireCheckoutSession("cs_1");
    assertEquals("superseded", rows.get(0).getStatus());
    assertEquals(480_050L, rows.get(1).getAmountCents());
  }

  @Test
  void stripeDecidesWhenAQuoteIsPaid() {
    service.send(REQUEST, 5500, "", "admin@53.com");
    ObjectNode paid = mapper.createObjectNode();
    paid.put("status", "complete");
    paid.put("payment_status", "paid");
    when(stripe.getCheckoutSession("cs_1")).thenReturn(paid);

    Map<String, Object> body = service.status(REQUEST).body();

    assertEquals("paid", body.get("payment_status"));
    assertEquals(NOW.toString(), body.get("payment_paid_at"));
  }

  @Test
  void anUnknownRequestSendsNothing() {
    when(lookup.find(eq("nope"), anyString())).thenReturn(Optional.empty());

    assertEquals(404, service.send("nope", 100, "", "admin@53.com").status());
    verify(mail, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void aRequestWithNoUsableEmailSendsNothing() {
    when(lookup.find(eq("noemail"), anyString())).thenReturn(Optional.of(
        new HostRequestLookup.Applicant("parent", "", "", "Untitled", "")));

    assertEquals(400, service.send("noemail", 100, "", "admin@53.com").status());
    verify(stripe, never()).createCheckoutSession(anyLong(), anyString(), anyString(), anyString(),
        any(), anyString(), anyString(), anyLong(), any());
  }

  @Test
  void aZeroOrNonsenseAmountIsRefused() {
    assertEquals(400, service.send(REQUEST, 0, "", "a").status());
    assertEquals(400, service.send(REQUEST, "abc", "", "a").status());
    assertEquals(400, service.send(REQUEST, -5, "", "a").status());
  }

  @Test
  void aLinkThatCouldNotBeEmailedIsStillReturnedAndSaysSo() {
    when(mail.send(anyString(), anyString(), anyString())).thenReturn(false);

    HostQuoteService.Reply reply = service.send(REQUEST, 100, "", "admin@53.com");

    assertEquals(200, reply.status());
    assertEquals(false, reply.body().get("email_sent"));
    assertEquals("https://checkout.stripe.com/c/pay/cs_1", reply.body().get("payment_link_url"));
  }

  @Test
  void noQuoteYetIsReportedAsNone() {
    assertEquals("none", service.status("other").body().get("payment_status"));
  }

  @Test
  void amountsAreReadAsDollarsToTheCent() {
    assertEquals(550_000L, HostQuoteService.toCents(5500));
    assertEquals(550_000L, HostQuoteService.toCents("5,500.00"));
    assertEquals(1_235L, HostQuoteService.toCents(12.345));
    assertEquals(0L, HostQuoteService.toCents(null));
  }
}
