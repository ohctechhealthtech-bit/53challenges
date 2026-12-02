package com.fiftythree.challenges.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.judging.local.JudgingExtraEntity;
import com.fiftythree.challenges.judging.local.JudgingExtraRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Small JSON documents by kind and id (table {@code judging_extra}), for the
 * records that moved off the parent platform and have no table of their own:
 * host requests and their messages, host organisations, hosting packages and
 * add-on services, idea templates, sponsors and sponsor applications.
 *
 * <p>Every document carries its {@code id}, {@code created_date} and
 * {@code updated_date}.
 */
@Service
public class DocStore {

  private final JudgingExtraRepository repo;
  private final ObjectMapper mapper;

  public DocStore(JudgingExtraRepository repo, ObjectMapper mapper) {
    this.repo = repo;
    this.mapper = mapper;
  }

  public ObjectNode node() {
    return mapper.createObjectNode();
  }

  public ObjectMapper mapper() {
    return mapper;
  }

  /** All documents of a kind, newest first. */
  public List<ObjectNode> list(String kind) {
    List<ObjectNode> out = new ArrayList<>();
    for (JudgingExtraEntity e : repo.findByKind(kind)) {
      ObjectNode n = parse(e);
      if (n != null) {
        n.put("id", e.getItemId());
        out.add(n);
      }
    }
    out.sort(Comparator.comparing((ObjectNode n) -> n.path("created_date").asText("")).reversed()
        .thenComparing(n -> n.path("id").asText()));
    return out;
  }

  public Optional<ObjectNode> get(String kind, String id) {
    if (id == null || id.isBlank()) return Optional.empty();
    return repo.findById(new JudgingExtraEntity.Key(kind, id)).map(e -> {
      ObjectNode n = parse(e);
      if (n != null) n.put("id", id);
      return n;
    });
  }

  /** Saves a document; a new one gets an id and a created date. Returns the stored document. */
  public ObjectNode save(String kind, ObjectNode doc, String actor) {
    String id = doc.path("id").asText("");
    Instant now = Instant.now();
    if (id.isEmpty()) {
      id = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
      doc.put("id", id);
    }
    if (!doc.hasNonNull("created_date")) doc.put("created_date", now.toString());
    doc.put("updated_date", now.toString());
    JudgingExtraEntity e = new JudgingExtraEntity();
    e.setKind(kind);
    e.setItemId(id);
    e.setContent(doc.toString());
    e.setUpdatedBy(actor);
    e.setUpdatedDate(now);
    repo.save(e);
    return doc;
  }

  public void delete(String kind, String id) {
    repo.findById(new JudgingExtraEntity.Key(kind, id)).ifPresent(repo::delete);
  }

  private ObjectNode parse(JudgingExtraEntity e) {
    try {
      JsonNode n = mapper.readTree(e.getContent());
      return n instanceof ObjectNode o ? o : null;
    } catch (Exception ex) {
      return null;
    }
  }
}
