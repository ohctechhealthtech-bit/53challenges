package com.fiftythree.challenges.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.sponsor.SponsorAdminActions;
import com.fiftythree.challenges.sponsor.SponsorPipeline;
import com.fiftythree.challenges.sponsor.SponsorStore;
import com.fiftythree.challenges.support.DocStore;
import com.fiftythree.challenges.support.InMemoryDocs;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Host requests, applications, organisations and sponsors on this site's own data (Phase 6). */
class HostSideLocalTest {

  private DocStore docs;
  private HostRequestStore requests;
  private HostOrganisationService organisations;
  private HostRequestPushService push;
  private ChallengeCatalog catalog;
  private MailService mail;
  private HostRequestAdminActions admin;

  @BeforeEach
  void setUp() {
    docs = InMemoryDocs.create();
    requests = new HostRequestStore(docs);
    organisations = new HostOrganisationService(docs);
    push = new HostRequestPushService(requests, new HostPricing(), new ObjectMapper(), organisations);
    catalog = mock(ChallengeCatalog.class);
    when(catalog.create(any(), anyString())).thenAnswer(i ->
        new ObjectMapper().createObjectNode().put("id", "ch1").put("status", "draft"));
    mail = mock(MailService.class);
    when(mail.send(anyString(), anyString(), anyString())).thenReturn(true);
    admin = new HostRequestAdminActions(requests, catalog, mail, "https://53challenges.com");
  }

  private static Map<String, Object> answers() {
    return Map.of("contact_email", "Host@Org.com", "contact_name", "Hana", "organisation_name", "Org Ltd",
        "challenge_title", "Big Photo", "delivery_level", "supported", "addons", List.of("legal_review", "bogus"));
  }

  @Test
  void anApplicationIsPricedFromTheRateCardAndListedOnlyOnceSent() {
    var result = push.push(answers(), null, 0);
    // $149 package + $99 legal review; the unknown add-on is not charged.
    assertEquals(248.0, result.amount());
    assertEquals(248.0, result.price().path("total_price").asDouble());
    assertTrue(requests.list().isEmpty(), "only priced, not sent");
    assertFalse(organisations.byEmail("host@org.com").found());

    push.markSubmitted(result.requestId(), answers());
    assertEquals(1, requests.list().size());
    assertEquals("proposals", requests.list().get(0).path("group").asText());
    var org = organisations.byEmail("HOST@org.com");
    assertTrue(org.found());
    assertTrue(org.isOwner());
    assertEquals("Org Ltd", org.organisation().path("name").asText());
  }

  @Test
  void aPaymentIsConfirmedOnceAndMarksTheRequestPaid() {
    var result = push.push(answers(), null, 0);
    assertTrue(push.confirmPayment(result.invoiceId(), "pi_1", "host@org.com", 24800));
    assertTrue(push.confirmPayment(result.invoiceId(), "pi_1", "host@org.com", 24800), "repeat is harmless");
    ObjectNode r = requests.get(result.requestId()).orElseThrow();
    assertEquals("paid", r.path("payment_status").asText());
    assertEquals(248.0, r.path("amount_paid").asDouble());
    assertFalse(push.confirmPayment("nope", "pi_1", "host@org.com", 1));
  }

  @Test
  void aRequestConvertsIntoOneDraftChallengeOnly() {
    var r = requests.create("enquiries", Map.of("working_title", "Run club", "contact_email", "a@b.com"), true, "a@b.com");
    String id = r.path("id").asText();
    @SuppressWarnings("unchecked")
    var prefill = (Map<String, Object>) ((Map<String, Object>) admin.data("hostRequests.convertPrefill",
        Map.of("id", id), "admin")).get("prefill");
    assertEquals("Run club", prefill.get("title"));
    admin.data("hostRequests.convert", Map.of("id", id, "challenge", Map.of("title", "Run club 2027",
        "status", "active")), "admin");
    verify(catalog).create(org.mockito.ArgumentMatchers.argThat(m -> "draft".equals(m.get("status"))
        && "Run club 2027".equals(m.get("title"))), org.mockito.ArgumentMatchers.eq("admin"));
    assertEquals("ch1", requests.get(id).orElseThrow().path("converted_challenge_id").asText());
    assertThrows(IllegalArgumentException.class,
        () -> admin.data("hostRequests.convert", Map.of("id", id), "admin"));
    assertThrows(IllegalArgumentException.class,
        () -> admin.data("hostRequests.update", Map.of("id", id, "status", "declined"), "admin"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void convertingCarriesTheApplicationIntoTheChallengeForm() {
    Map<String, Object> a = new java.util.LinkedHashMap<>(answers());
    a.put("challenge_description", "Show your best shot.");
    a.put("category", "photography");
    a.put("divisions", List.of("teens", "adults"));
    a.put("accepted_entry_types", List.of("image"));
    a.put("participant_range", "50_250");
    a.put("voting_start_date", "2027-02-01");
    a.put("host_judges", List.of(Map.of("name", "Jo", "email", "Jo@Judge.com")));
    a.put("prizes", List.of(Map.of("label", "1st Place", "amount", 250, "type", "cash"),
        Map.of("label", "Runner-up", "amount", 50, "type", "non_cash")));
    for (String c : List.of("consent_terms", "consent_prizes", "consent_content", "consent_child_safety", "consent_review")) {
      a.put(c, true);
    }
    var nominations = mock(HostJudgeNominations.class);
    when(nominations.status(any())).thenReturn(List.of(Map.of("name", "Jo", "email", "jo@judge.com", "status", "joined")));
    admin.setNominations(nominations);
    var pushed = push.push(a, null, 0);
    push.markSubmitted(pushed.requestId(), a);
    var prefill = (Map<String, Object>) ((Map<String, Object>) admin.data("hostRequests.convertPrefill",
        Map.of("id", pushed.requestId()), "admin")).get("prefill");
    assertEquals("Big Photo", prefill.get("title"));
    assertEquals("2027-02-01", prefill.get("voting_start_date"));
    assertEquals("[\"teens\",\"adults\"]", prefill.get("age_divisions").toString());
    // Jo has joined as a judge, so she starts chosen.
    assertEquals(List.of("jo@judge.com"), prefill.get("judge_emails"));
    assertEquals(1L, ((Number) prefill.get("judges_required")).longValue());
    assertEquals("host_managed", prefill.get("content_type"));
    var readiness = (com.fasterxml.jackson.databind.JsonNode) prefill.get("readiness");
    assertEquals(150, readiness.path("structure").path("expected_entries").asInt());
    assertEquals(25000, readiness.path("finance").path("prizes").get(0).path("amount_cents").asInt());
    assertEquals("confirmed", readiness.path("finance").path("prizes").get(0).path("funding_status").asText());
    assertEquals("non_cash", readiness.path("finance").path("prizes").get(1).path("type").asText());
    assertEquals("host@org.com", readiness.path("host_emails").get(0).asText());
    assertTrue(((List<String>) prefill.get("consent_ticks")).containsAll(
        List.of("legal.terms", "legal.policies", "finance.prize_funding", "legal.copyright", "child.messaging", "child.pii")));
    // Converting keeps the form's helpers out of the challenge itself.
    admin.data("hostRequests.convert", Map.of("id", pushed.requestId()), "admin");
    verify(catalog).create(org.mockito.ArgumentMatchers.argThat(m -> !m.containsKey("judge_emails")
        && !m.containsKey("consent_ticks") && !m.containsKey("host_judges") && m.containsKey("readiness")), org.mockito.ArgumentMatchers.eq("admin"));
  }

  @Test
  void aMessageIsEmailedAndKeptOnTheRequest() {
    var r = requests.create("ideas", Map.of("working_title", "Poems", "contact_email", "p@q.com"), true, "p@q.com");
    String id = r.path("id").asText();
    admin.data("hostRequests.sendMessage", Map.of("id", id, "message", "Can we talk?", "sender", "admin"), "admin");
    verify(mail).send(org.mockito.ArgumentMatchers.eq("p@q.com"), anyString(), anyString());
    assertEquals(1, requests.get(id).orElseThrow().path("messages").size());
    assertThrows(IllegalArgumentException.class,
        () -> admin.data("hostRequests.update", Map.of("id", id, "status", "approved"), "admin"));
  }

  @Test
  void aSponsorApplicationIsDecidedOnceAndApprovalCreatesTheSponsor() {
    SponsorStore sponsors = new SponsorStore(docs);
    SponsorPipeline pipeline = mock(SponsorPipeline.class);
    SponsorAdminActions actions = new SponsorAdminActions(sponsors, pipeline, mail, "https://53challenges.com");
    ObjectNode app = sponsors.node();
    app.put("contact_email", "sam@brand.com");
    app.put("contact_name", "Sam");
    app.put("organisation_name", "Brand Co");
    app.put("status", "new");
    String id = sponsors.saveApplication(app, "sam@brand.com").path("id").asText();
    assertEquals(1, sponsors.pendingCount());

    var noReason = actions.handle("sponsorApplications.decide", Map.of("id", id, "decision", "reject"), "admin");
    assertEquals(400, noReason.getStatusCode().value());
    var ok = actions.handle("sponsorApplications.decide", Map.of("id", id, "decision", "approve", "tier", "gold"),
        "admin");
    assertEquals(200, ok.getStatusCode().value());
    assertEquals(1, sponsors.sponsors().size());
    assertEquals("gold", sponsors.sponsors().get(0).path("tier").asText());
    assertEquals(0, sponsors.pendingCount());
    verify(pipeline, times(1)).onApproved(id, "gold");
    var again = actions.handle("sponsorApplications.decide", Map.of("id", id, "decision", "reject",
        "reason", "x"), "admin");
    assertEquals(400, again.getStatusCode().value());
  }
}
