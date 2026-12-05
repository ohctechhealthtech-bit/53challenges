package com.fiftythree.challenges.results;

import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.security.CallerResolver;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code tieBreakVote}: the public side of a tie-break vote.
 *
 * <pre>
 *   rounds  {challenge_id}             open tie-break votes and their entries (public)
 *   cast    {resolution_id, entry_id}  one vote per signed-in person per round
 * </pre>
 *
 * Running totals are not shown while a round is open.
 */
@RestController
public class TieBreakVoteController {

  private final ResultsService results;
  private final EntryQueryRepository entries;
  private final CallerResolver caller;

  public TieBreakVoteController(ResultsService results, EntryQueryRepository entries, CallerResolver caller) {
    this.results = results;
    this.entries = entries;
    this.caller = caller;
  }

  private com.fiftythree.challenges.judging.JudgeConflictService judgeConflict;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setJudgeConflict(com.fiftythree.challenges.judging.JudgeConflictService judgeConflict) {
    this.judgeConflict = judgeConflict;
  }

  @PostMapping("/api/apps/{appId}/functions/tieBreakVote")
  public ResponseEntity<?> handle(@RequestBody(required = false) Map<String, Object> body) {
    Map<String, Object> b = body == null ? Map.of() : body;
    String action = str(b.get("action"));
    String email = caller.email(str(b.get("session_token")));
    if ("rounds".equals(action)) {
      String challengeId = str(b.get("challenge_id"));
      Map<String, EntryEntity> byId = new HashMap<>();
      for (EntryEntity e : entries.findApprovedByChallengeId(challengeId)) byId.put(e.getId(), e);
      List<Map<String, Object>> rounds = new ArrayList<>();
      for (TieResolutionEntity t : results.openVotes(challengeId)) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (String id : results.entryIds(t)) {
          EntryEntity e = byId.get(id);
          if (e == null) continue;
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("id", e.getId());
          m.put("title", e.getTitle() == null ? "" : e.getTitle());
          m.put("work_url", e.getWorkLink() == null ? "" : e.getWorkLink());
          m.put("work_type", e.getWorkType() == null ? "" : e.getWorkType());
          list.add(m);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", t.getId());
        r.put("place", t.getPlace());
        r.put("award_key", t.getAwardKey());
        r.put("ends_at", t.getRoundEndsAt());
        r.put("entries", list);
        rounds.add(r);
      }
      return ResponseEntity.ok(Map.of("rounds", rounds));
    }
    if ("cast".equals(action)) {
      if (email == null) return ResponseEntity.status(401).body(Map.of("error", "Please sign in to vote."));
      if (judgeConflict != null) {
        String challengeId = results.resolution(str(b.get("resolution_id")))
            .map(TieResolutionEntity::getChallengeId).orElse("");
        if (judgeConflict.judges(challengeId, email)) {
          return ResponseEntity.status(403).body(Map.of("error",
              com.fiftythree.challenges.judging.JudgeConflictService.MESSAGE, "judge_conflict", true));
        }
      }
      try {
        results.castTieVote(str(b.get("resolution_id")), str(b.get("entry_id")), email);
        return ResponseEntity.ok(Map.of("success", true));
      } catch (IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
      } catch (org.springframework.dao.DataIntegrityViolationException e) {
        return ResponseEntity.status(409).body(Map.of("error", "You have already voted in this tie-break."));
      }
    }
    return ResponseEntity.badRequest().body(Map.of("error", "Unknown action"));
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }
}
