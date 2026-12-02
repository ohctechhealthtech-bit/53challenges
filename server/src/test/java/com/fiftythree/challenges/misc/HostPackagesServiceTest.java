package com.fiftythree.challenges.misc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.entity.CategoryRepository;
import com.fiftythree.challenges.host.MastersService;
import com.fiftythree.challenges.support.DocStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Hosting packages and add-on services from Admin > Masters & packages, on in-memory documents. */
class HostPackagesServiceTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private final Map<String, ObjectNode> docs = new LinkedHashMap<>();
  private MastersService masters;
  private HostPackagesService packages;

  @BeforeEach
  void setUp() {
    DocStore store = mock(DocStore.class);
    when(store.node()).thenAnswer(i -> mapper.createObjectNode());
    when(store.mapper()).thenReturn(mapper);
    when(store.save(anyString(), any(), anyString())).thenAnswer(i -> {
      ObjectNode d = i.getArgument(1);
      if (!d.hasNonNull("id")) d.put("id", "d" + docs.size());
      docs.put(i.getArgument(0) + "|" + d.path("id").asText(), d.deepCopy());
      return d;
    });
    when(store.get(anyString(), anyString())).thenAnswer(i ->
        Optional.ofNullable(docs.get(i.getArgument(0) + "|" + i.getArgument(1))).map(ObjectNode::deepCopy));
    when(store.list(anyString())).thenAnswer(i -> {
      List<ObjectNode> out = new ArrayList<>();
      String prefix = i.getArgument(0) + "|";
      docs.forEach((k, v) -> { if (k.startsWith(prefix)) out.add(v.deepCopy()); });
      return out;
    });
    org.mockito.Mockito.doAnswer(i -> docs.remove(i.getArgument(0) + "|" + i.getArgument(1)))
        .when(store).delete(anyString(), anyString());
    masters = new MastersService(store, mock(CategoryRepository.class));
    packages = new HostPackagesService(masters);
  }

  @Test
  void theDefaultPackagesAreSeededOnceAndSortedByDisplayOrder() {
    List<Map<String, Object>> list = packages.activePackages();
    assertEquals(List.of("self_service", "supported", "fully_managed"),
        list.stream().map(p -> p.get("key")).toList());
    assertEquals(true, list.get(1).get("highlight"));
    // Deleting every package does not bring the defaults back on the next read.
    masters.activePackages().forEach(p -> masters.handle("masters.packages.delete", Map.of("id", p.path("id").asText()), "a"));
    assertTrue(packages.activePackages().isEmpty());
  }

  @Test
  void anInactivePackageIsHidden() {
    String id = masters.activePackages().get(0).path("id").asText();
    masters.handle("masters.packages.update", Map.of("id", id, "package", Map.of("is_active", false)), "a");
    assertEquals(2, packages.activePackages().size());
  }

  @Test
  void addOnServicesUseTheRateCardKeys() {
    var keys = masters.services(false).stream().map(s -> s.path("key").asText()).toList();
    assertTrue(keys.containsAll(List.of("legal_review", "social_campaign", "entry_moderation", "judging_panel",
        "prize_handling", "winner_showcase")), keys.toString());
    assertTrue(masters.service("judging_panel").isPresent());
  }

  @Test
  void aTemplateNeedsANameAndIsADraftUntilActivated() {
    var bad = masters.handle("masters.templates.create", Map.of("template", Map.of("summary", "x")), "a");
    assertEquals(400, bad.getStatusCode().value());
    masters.handle("masters.templates.create", Map.of("template", Map.of("template_name", "Photo walk")), "a");
    assertTrue(masters.templates("active").isEmpty());
    assertFalse(masters.templates(null).isEmpty());
  }
}
