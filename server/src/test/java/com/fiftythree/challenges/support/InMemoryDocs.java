package com.fiftythree.challenges.support;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A {@link DocStore} backed by a map, for tests. */
public final class InMemoryDocs {

  private InMemoryDocs() {}

  public static DocStore create() {
    ObjectMapper mapper = new ObjectMapper();
    Map<String, ObjectNode> docs = new LinkedHashMap<>();
    DocStore store = mock(DocStore.class);
    when(store.node()).thenAnswer(i -> mapper.createObjectNode());
    when(store.mapper()).thenReturn(mapper);
    when(store.save(anyString(), any(), any())).thenAnswer(i -> {
      ObjectNode d = i.getArgument(1);
      if (!d.hasNonNull("id") || d.path("id").asText().isEmpty()) d.put("id", "d" + docs.size());
      if (!d.hasNonNull("created_date")) d.put("created_date", java.time.Instant.now().toString());
      docs.put(i.getArgument(0) + "|" + d.path("id").asText(), d.deepCopy());
      return d;
    });
    when(store.get(anyString(), any())).thenAnswer(i ->
        Optional.ofNullable(docs.get(i.getArgument(0) + "|" + i.getArgument(1))).map(ObjectNode::deepCopy));
    when(store.list(anyString())).thenAnswer(i -> {
      List<ObjectNode> out = new ArrayList<>();
      String prefix = i.getArgument(0) + "|";
      docs.forEach((k, v) -> { if (k.startsWith(prefix)) out.add(v.deepCopy()); });
      return out;
    });
    org.mockito.Mockito.doAnswer(i -> docs.remove(i.getArgument(0) + "|" + i.getArgument(1)))
        .when(store).delete(anyString(), anyString());
    return store;
  }
}
