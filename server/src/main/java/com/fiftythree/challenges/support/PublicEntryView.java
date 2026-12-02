package com.fiftythree.challenges.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What of an entry from the parent (upstream) API anyone may see.
 *
 * <p>The parent's entry shape is not ours and can grow, so private fields are
 * removed by name pattern (contact details, guardian details, dates of birth,
 * NDIS / disability references, reviewer and verification data) rather than
 * trusting a list of known fields. A child's entry additionally shows only a
 * first name and no city, and a child's entry without guardian approval is
 * not shown at all.
 */
public final class PublicEntryView {

  private PublicEntryView() {}

  private static final Set<String> CHILD_DIVISIONS = Set.of("children", "teens", "kids", "junior");

  private static final String[] PRIVATE_PARTS = {
      "email", "guardian", "mobile", "phone", "address", "birth", "dob", "ndis",
      "disab", "medical", "reviewer", "verification", "token", "postcode", "ip_",
      "consent", "parent_", "street", "suburb"};

  private static final Set<String> PRIVATE_KEYS = Set.of(
      "age", "age_years", "derived_age", "is_minor", "user_id", "created_by",
      "created_by_id", "review_note", "decline_reason", "moderation_batch_id");

  public static boolean isPrivateKey(String key) {
    String k = key.toLowerCase(Locale.ROOT);
    if (PRIVATE_KEYS.contains(k)) {
      return true;
    }
    for (String part : PRIVATE_PARTS) {
      if (k.contains(part)) {
        return true;
      }
    }
    return false;
  }

  public static boolean isChild(JsonNode e) {
    String division = e.path("division").asText("");
    if (division.isEmpty()) {
      division = e.path("division_name").asText("");
    }
    return e.path("is_minor").asBoolean(false)
        || CHILD_DIVISIONS.contains(division.toLowerCase(Locale.ROOT));
  }

  /** A child's entry the guardian has not approved: never listed publicly. */
  public static boolean isUnapprovedChild(JsonNode e) {
    return isChild(e) && !"approved".equals(e.path("guardian_approval_status").asText(""));
  }

  public static String firstNameOnly(String fullName) {
    if (fullName == null || fullName.isBlank()) {
      return "";
    }
    return fullName.trim().split("\s+")[0];
  }

  /** Strips private fields in place (child rules applied first). */
  public static ObjectNode sanitize(ObjectNode e) {
    boolean child = isChild(e);
    if (child) {
      e.put("creator_name", firstNameOnly(e.path("creator_name").asText("")));
      e.remove("city");
    }
    Iterator<Map.Entry<String, JsonNode>> it = e.fields();
    while (it.hasNext()) {
      if (isPrivateKey(it.next().getKey())) {
        it.remove();
      }
    }
    if (child) {
      // Only approved children's entries get this far; the site's own filter
      // reads this flag, so it is kept (with nothing else about the guardian).
      e.put("guardian_approval_status", "approved");
    }
    return e;
  }
}
