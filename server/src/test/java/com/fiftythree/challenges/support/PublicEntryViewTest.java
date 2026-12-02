package com.fiftythree.challenges.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

/** Public entry lists carry no contact, guardian or birth data, and children show a first name only. */
class PublicEntryViewTest {

  private static final ObjectMapper M = new ObjectMapper();

  private static ObjectNode entry(boolean minor, String approval) {
    ObjectNode e = M.createObjectNode();
    e.put("id", "e1");
    e.put("title", "My song");
    e.put("creator_name", "Sam Lee Jones");
    e.put("creator_email", "sam@example.com");
    e.put("city", "Ballarat");
    e.put("state", "VIC");
    e.put("is_minor", minor);
    e.put("guardian_approval_status", approval);
    e.put("guardian_email", "mum@example.com");
    e.put("guardian_address", "1 Street");
    e.put("guardian_mobile", "0400");
    e.put("date_of_birth", "2014-01-01");
    e.put("ndis_number", "123");
    e.put("image_url", "https://x/y.jpg");
    e.put("vote_count", 4);
    return e;
  }

  @Test
  void anAdultKeepsNameAndPlaceButNoContactDetails() {
    ObjectNode e = PublicEntryView.sanitize(entry(false, ""));
    assertEquals("Sam Lee Jones", e.path("creator_name").asText());
    assertEquals("Ballarat", e.path("city").asText());
    assertEquals("https://x/y.jpg", e.path("image_url").asText());
    assertEquals(4, e.path("vote_count").asInt());
    for (String k : new String[] {"creator_email", "guardian_email", "guardian_address",
        "guardian_mobile", "date_of_birth", "ndis_number", "is_minor"}) {
      assertFalse(e.has(k), k);
    }
  }

  @Test
  void aChildShowsAFirstNameAndNoCity() {
    ObjectNode e = PublicEntryView.sanitize(entry(true, "approved"));
    assertEquals("Sam", e.path("creator_name").asText());
    assertFalse(e.has("city"));
    assertEquals("VIC", e.path("state").asText());
    assertEquals("approved", e.path("guardian_approval_status").asText());
    assertFalse(e.has("guardian_email"));
  }

  @Test
  void anUnapprovedChildIsNotListed() {
    assertTrue(PublicEntryView.isUnapprovedChild(entry(true, "pending")));
    assertFalse(PublicEntryView.isUnapprovedChild(entry(true, "approved")));
    assertFalse(PublicEntryView.isUnapprovedChild(entry(false, "")));
  }
}
