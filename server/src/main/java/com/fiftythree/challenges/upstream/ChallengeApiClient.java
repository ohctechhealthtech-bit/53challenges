package com.fiftythree.challenges.upstream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Challenges and approved entries in the JSON shape the old parent API used,
 * read from this site's own catalogue and entry table.
 *
 * <p>The name is historical: this was the HTTP client of the parent Base44
 * app. Every parent call has gone (migration/REMOVE-BASE44.md); what remains
 * is the two local reads many controllers were written against.
 */
@Component
public class ChallengeApiClient {

  private final ObjectMapper mapper = new ObjectMapper();

  /**
   * This site's catalogue (Phase 1).
   */
  private com.fiftythree.challenges.catalog.ChallengeCatalog catalog;

  @org.springframework.beans.factory.annotation.Autowired
  public void setCatalog(com.fiftythree.challenges.catalog.ChallengeCatalog catalog) {
    this.catalog = catalog;
  }

  /** Open challenges as {@code {id, title}} pairs for the admin picker. */
  public List<Map<String, String>> activeChallenges(int limit) {
    return catalog.active(limit);
  }

  /**
   * Challenges in the old JSON shape. Inactive ones (drafts, archived)
   * are included when the caller asks for one id, a status, or
   * include_inactive=true; otherwise only public ones.
   */
  public List<JsonNode> challenges(Map<String, String> params) {
    boolean inactive = "true".equals(params.get("include_inactive"))
        || params.containsKey("id") || params.containsKey("status");
    return new ArrayList<>(catalog.list(params, inactive));
  }

  /**
   * Approved entries of one challenge, from this site's own entry table
   * (Phase 2). Server-side only: the nodes carry the entrant's email and the
   * guardian status, so callers must not return them to a browser unfiltered.
   */
  public List<JsonNode> entries(String challengeId, int limit) {
    if (localEntries == null || challengeId == null || challengeId.isBlank()) {
      return List.of();
    }
    Map<String, Long> counts = new java.util.HashMap<>();
    if (votes != null) {
      for (Object[] r : votes.countsByEntry(challengeId)) {
        counts.put((String) r[0], ((Number) r[1]).longValue());
      }
    }
    List<JsonNode> out = new ArrayList<>();
    for (com.fiftythree.challenges.entity.EntryEntity e
        : localEntries.findApprovedByChallengeId(challengeId)) {
      if (out.size() >= limit) {
        break;
      }
      com.fasterxml.jackson.databind.node.ObjectNode n = mapper.createObjectNode();
      n.put("id", e.getId());
      n.put("challenge_id", nz(e.getChallengeId()));
      n.put("title", nz(e.getTitle()));
      n.put("description", nz(e.getDescription()));
      n.put("creator_name", nz(e.getCreatorName()));
      n.put("creator_email", nz(e.getCreatorEmail()));
      n.put("division", nz(e.getDivision()));
      n.put("state", nz(e.getState()));
      n.put("city", nz(e.getCity()));
      n.put("work_type", nz(e.getWorkType()));
      n.put("media_type", com.fiftythree.challenges.entry.EntryMediaType.of(e.getWorkType(), e.getWorkLink()));
      n.put("work_link", nz(e.getWorkLink()));
      n.put("work_url", nz(e.getWorkLink()));
      n.put("work_text", nz(e.getWorkText()));
      n.put("status", nz(e.getStatus()));
      n.put("is_minor", Boolean.TRUE.equals(e.getIsMinor()));
      n.put("guardian_approval_status", nz(e.getGuardianApprovalStatus()));
      n.put("is_finalist", Boolean.TRUE.equals(e.getIsFinalist()));
      n.put("is_winner", Boolean.TRUE.equals(e.getIsWinner()));
      long v = counts.getOrDefault(e.getId(), 0L);
      n.put("community_votes", v);
      n.put("vote_count", v);
      java.time.Instant at = e.getSubmittedAt() != null ? e.getSubmittedAt() : e.getCreatedDate();
      n.put("submitted_at", at == null ? "" : at.toString());
      n.put("created_date", e.getCreatedDate() == null ? "" : e.getCreatedDate().toString());
      out.add(n);
    }
    return out;
  }

  private com.fiftythree.challenges.engine.EntryQueryRepository localEntries;
  private com.fiftythree.challenges.vote.VoteRepository votes;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setLocalEntries(com.fiftythree.challenges.engine.EntryQueryRepository localEntries,
      com.fiftythree.challenges.vote.VoteRepository votes) {
    this.localEntries = localEntries;
    this.votes = votes;
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
