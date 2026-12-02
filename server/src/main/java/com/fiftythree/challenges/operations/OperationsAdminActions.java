package com.fiftythree.challenges.operations;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.results.ResultsService;
import com.fiftythree.challenges.vote.VoteEntity;
import com.fiftythree.challenges.vote.VoteRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Phase 5 admin actions on this site's own data ({@code {ok, data}}):
 * Stage & config (config.*), Funds (funds.*), Exclusions (exclusions.*),
 * the scrutineer (scrutineer.*), Stats (stats.get), and every tab's
 * toolbar: audit download (audit.export), field guide (guide.get) and
 * analysis (analysis.run, computed from the data; no AI).
 */
@Component
public class OperationsAdminActions {

  public static final Set<String> ACTIONS = Set.of(
      "config.get", "config.reference", "config.seasonPipeline", "config.setStage", "config.selectFinalists",
      "config.openFinalRound", "config.computeResults", "config.updateInfluence", "config.seasonAction",
      "config.previewSeason", "config.createSeason",
      "funds.get", "funds.update", "exclusions.list", "exclusions.add", "exclusions.remove",
      "scrutineer.get", "scrutineer.update", "stats.get", "audit.export", "guide.get", "analysis.run");

  private final SeasonService seasons;
  private final FundsService funds;
  private final ExclusionService exclusions;
  private final ResultsService results;
  private final ChallengeCatalog catalog;
  private final EntryQueryRepository entries;
  private final VoteRepository votes;
  private final JudgingStore judging;

  public OperationsAdminActions(SeasonService seasons, FundsService funds, ExclusionService exclusions,
      ResultsService results, ChallengeCatalog catalog, EntryQueryRepository entries, VoteRepository votes,
      JudgingStore judging) {
    this.seasons = seasons;
    this.funds = funds;
    this.exclusions = exclusions;
    this.results = results;
    this.catalog = catalog;
    this.entries = entries;
    this.votes = votes;
    this.judging = judging;
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  public ResponseEntity<?> handle(String action, Map<String, Object> p, String actor) {
    String cid = str(first(p, "challengeId", "challenge_id"));
    try {
      return switch (action) {
        case "config.get" -> ok(seasons.config(cid));
        case "config.reference" -> ok(Map.of("stages", List.of("state", "national", "grand_final")));
        case "config.seasonPipeline" -> ok(seasons.pipeline(cid));
        case "config.setStage" -> {
          seasons.setStage(cid, str(p.get("stage")), actor);
          yield ok(Map.of("success", true));
        }
        case "config.selectFinalists" -> ok(Map.of("finalists", seasons.selectFinalists(cid, actor)));
        case "config.openFinalRound" -> {
          seasons.openFinalRound(cid, actor);
          yield ok(Map.of("success", true));
        }
        case "config.computeResults" -> {
          results.calculate(cid, actor);
          yield ok(Map.of("success", true));
        }
        case "config.updateInfluence" -> {
          @SuppressWarnings("unchecked")
          Map<String, Object> cfg = p.get("config") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
          seasons.updateInfluence(cid, cfg, actor);
          yield ok(Map.of("success", true));
        }
        case "config.seasonAction" -> {
          seasons.seasonAction(cid, str(p.get("operation")), str(first(p, "entryId", "entry_id")), actor);
          yield ok(Map.of("success", true));
        }
        case "config.previewSeason" -> {
          var plan = seasons.planSeason(p);
          yield ok(Map.of("plan", plan, "count", plan.size()));
        }
        case "config.createSeason" -> ok(Map.of("created", seasons.createSeason(p, actor)));
        case "funds.get" -> ok(funds.view(cid));
        case "funds.update" -> ok(funds.update(str(p.get("operation")), p, actor));
        case "exclusions.list" -> {
          var list = exclusions.list();
          yield ok(Map.of("exclusions", list.size() > 200 ? list.subList(0, 200) : list, "count", list.size(),
              "reasons", ExclusionService.REASONS,
              "note", "Excluded people cannot enter or vote in any challenge on this site."));
        }
        case "exclusions.add" -> {
          exclusions.add(str(p.get("email")), str(p.get("reason")), actor);
          yield ok(Map.of("success", true));
        }
        case "exclusions.remove" -> {
          exclusions.remove(str(p.get("id")));
          yield ok(Map.of("success", true));
        }
        case "scrutineer.get" -> ok(seasons.scrutineer(cid));
        case "scrutineer.update" -> {
          seasons.scrutineerUpdate(cid, str(p.get("operation")), str(p.get("scrutineerName")), actor);
          yield ok(Map.of("success", true));
        }
        case "stats.get" -> ok(stats(cid));
        case "audit.export" -> ok(audit(str(p.get("section")), cid));
        case "guide.get" -> ok(Guides.of(str(p.get("section"))));
        case "analysis.run" -> ok(analysis(str(p.get("section")), cid));
        default -> fail(400, "UNKNOWN_ACTION", "Unknown action " + action);
      };
    } catch (IllegalArgumentException e) {
      return fail(400, "VALIDATION", e.getMessage());
    }
  }

  // ─────────────────────────────── stats ───────────────────────────────────

  Map<String, Object> stats(String challengeId) {
    List<EntryEntity> list = challengeId.isEmpty() ? entries.findAll()
        : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId);
    List<VoteEntity> vs = challengeId.isEmpty() ? votes.findAll() : votes.findByChallengeId(challengeId);
    Map<String, Integer> byStatus = new TreeMap<>();
    Map<String, Integer> byDivision = new TreeMap<>();
    Map<String, Integer> byType = new TreeMap<>();
    Map<String, Integer> byState = new TreeMap<>();
    int winners = 0;
    int guardianPending = 0;
    for (EntryEntity e : list) {
      byStatus.merge(nz(e.getStatus(), "pending"), 1, Integer::sum);
      byDivision.merge(nz(e.getDivision(), "unknown"), 1, Integer::sum);
      byType.merge(nz(e.getWorkType(), "unknown"), 1, Integer::sum);
      byState.merge(nz(e.getState(), "unknown"), 1, Integer::sum);
      if (Boolean.TRUE.equals(e.getIsWinner())) winners++;
      if ("pending".equals(e.getGuardianApprovalStatus())) guardianPending++;
    }
    long verified = vs.stream().filter(v -> !Boolean.TRUE.equals(v.getExcluded())).count();
    int total = list.size();
    int approved = byStatus.getOrDefault("approved", 0);
    int pending = byStatus.getOrDefault("pending", 0);
    Map<String, Object> counts = new LinkedHashMap<>();
    counts.put("rejected", byStatus.getOrDefault("rejected", 0));
    counts.put("winners", winners);
    counts.put("total_votes", vs.size());
    counts.put("verified_votes", verified);
    counts.put("guardian_pending", guardianPending);
    counts.put("approved_percent", total == 0 ? null : Math.round(100.0 * approved / total));
    counts.put("pending_percent", total == 0 ? null : Math.round(100.0 * pending / total));
    Map<String, Object> panel = Map.of("assigned", 0, "accepted", 0, "pending", 0);
    Map<String, Object> challenge = null;
    if (!challengeId.isEmpty()) {
      JsonNode c = catalog.get(challengeId).orElse(null);
      challenge = c == null ? null : Map.of("title", c.path("title").asText(""));
      var inv = judging.invitations(challengeId);
      panel = Map.of("assigned", inv.size(),
          "accepted", inv.stream().filter(a -> "accepted".equals(a.getStatus())).count(),
          "pending", inv.stream().filter(a -> "pending".equals(a.getStatus())).count());
      var round = judging.round(challengeId);
      counts.put("scored_entries", round.entries().stream().filter(e -> !round.scoresFor(e.getId()).isEmpty()).count());
      var f = funds.view(challengeId);
      @SuppressWarnings("unchecked")
      Map<String, Object> totals = (Map<String, Object>) f.get("totals");
      counts.put("paid_entries", totals.get("paid_entries"));
      counts.put("entry_fees_collected", totals.get("entry_fees_collected"));
      counts.put("refunds_pending", f.get("refund_queue_count"));
    }
    List<Map<String, Object>> attention = new ArrayList<>();
    if (pending > 0) attention.add(Map.of("label", "Entries waiting for review", "count", pending));
    if (guardianPending > 0) attention.add(Map.of("label", "Waiting for a guardian", "count", guardianPending));
    long flagged = vs.stream().filter(v -> v.getFlagType() != null && !Boolean.TRUE.equals(v.getExcluded())).count();
    if (flagged > 0) attention.add(Map.of("label", "Votes flagged for a look", "count", flagged));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("challenge", challenge);
    out.put("cards", List.of(
        Map.of("key", "entries", "label", "Entries", "value", total),
        Map.of("key", "approved", "label", "Approved", "value", approved),
        Map.of("key", "pending", "label", "Waiting for review", "value", pending),
        Map.of("key", "votes", "label", "Counted votes", "value", verified)));
    out.put("needs_attention", attention);
    out.put("panel", panel);
    out.put("counts", counts);
    out.put("by_status", rows(byStatus));
    out.put("by_division", rows(byDivision));
    out.put("by_entry_type", rows(byType));
    out.put("by_state", rows(byState));
    return out;
  }

  private static List<Map<String, Object>> rows(Map<String, Integer> m) {
    List<Map<String, Object>> out = new ArrayList<>();
    m.forEach((k, v) -> out.add(Map.of("name", k, "count", v)));
    return out;
  }

  // ─────────────────────────────── audit download ──────────────────────────

  Map<String, Object> audit(String section, String challengeId) {
    List<Map<String, Object>> out = new ArrayList<>();
    switch (section) {
      case "entries", "approvals" -> {
        for (EntryEntity e : challengeId.isEmpty() ? entries.findAll()
            : entries.findByChallengeIdOrderByCreatedDateDesc(challengeId)) {
          if ("approvals".equals(section) && !"pending".equals(e.getStatus())) continue;
          out.add(row("id", e.getId(), "challenge", e.getChallengeTitle(), "title", e.getTitle(),
              "entrant", e.getCreatorName(), "email", e.getCreatorEmail(), "division", e.getDivision(),
              "status", e.getStatus(), "reviewed_by", e.getReviewerEmail(), "reviewed_at", e.getReviewedAt(),
              "submitted_at", e.getSubmittedAt()));
        }
      }
      case "challenges" -> {
        for (ObjectNode c : catalog.list(Map.of(), true)) {
          out.add(row("id", c.path("id").asText(), "title", c.path("title").asText(), "season", c.path("season").asText(),
              "stage", c.path("stage").asText(), "status", c.path("status").asText(), "start", c.path("start_date").asText(),
              "end", c.path("end_date").asText(), "entries", c.path("submission_count").asLong(),
              "rules_version", c.path("rules_version").asInt()));
        }
      }
      case "votes" -> {
        for (VoteEntity v : challengeId.isEmpty() ? votes.findAll() : votes.findByChallengeId(challengeId)) {
          out.add(row("id", v.getId(), "entry_id", v.getEntryId(), "voter", v.getUserEmail(), "cast_at", v.getCreatedDate(),
              "excluded", Boolean.TRUE.equals(v.getExcluded()), "reason", v.getExcludedReason(), "by", v.getExcludedBy(),
              "flag", v.getFlagType()));
        }
      }
      case "exclusions" -> exclusions.list().forEach(m -> out.add(new LinkedHashMap<>(m)));
      case "funds" -> {
        JsonNode c = challengeId.isEmpty() ? null : catalog.get(challengeId).orElse(null);
        String season = c == null ? "" : c.path("season").asText("");
        if (!season.isEmpty()) {
          for (ObjectNode t : funds.transactions(season)) {
            out.add(row("id", t.path("id").asText(), "timestamp", t.path("timestamp").asText(), "source", t.path("source").asText(),
                "pool", t.path("pool").asText(), "amount", t.path("amount").asDouble(), "recipient", t.path("recipient").asText(""),
                "purpose", t.path("purpose").asText(""), "note", t.path("note").asText(""), "by", t.path("created_by_email").asText("")));
          }
        }
      }
      case "results", "scoring" -> {
        if (!challengeId.isEmpty()) {
          for (var a : results.auditFor(challengeId)) {
            out.add(row("at", a.getAt(), "actor", a.getActor(), "action", a.getAction(), "version", a.getResultVersion(),
                "reason", a.getReason(), "detail", a.getDetail()));
          }
        }
      }
      case "judges" -> judging.register().forEach(j -> out.add(row("id", j.getId(), "name", j.getName(),
          "email", j.getEmail(), "status", j.getStatus(), "state", j.getState(), "since", j.getCreatedDate())));
      case "config" -> {
        if (!challengeId.isEmpty()) {
          Map<String, Object> cfg = seasons.config(challengeId);
          out.add(row("section", "stage_tracker", "data", cfg.get("stage_tracker")));
          out.add(row("section", "judging_influence", "data", cfg.get("judging_influence")));
        }
      }
      case "stats" -> {
        Map<String, Object> s = stats(challengeId);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cards = (List<Map<String, Object>>) s.get("cards");
        cards.forEach(card -> out.add(row("measure", card.get("label"), "value", card.get("value"))));
      }
      default -> { }
    }
    List<String> headers = out.isEmpty() ? List.of() : new ArrayList<>(out.get(0).keySet());
    return Map.of("rows", out, "headers", headers, "count", out.size());
  }

  private static Map<String, Object> row(Object... kv) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1] == null ? "" : kv[i + 1]);
    return m;
  }

  // ─────────────────────────────── analysis ────────────────────────────────

  /** A plain reading of the section's own numbers: what stands out and what to do next. */
  Map<String, Object> analysis(String section, String challengeId) {
    Map<String, Object> s = stats(challengeId);
    @SuppressWarnings("unchecked")
    Map<String, Object> counts = (Map<String, Object>) s.get("counts");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> cards = (List<Map<String, Object>>) s.get("cards");
    List<Map<String, Object>> keyNumbers = new ArrayList<>();
    cards.forEach(c -> keyNumbers.add(Map.of("label", c.get("label"), "value", c.get("value"))));
    List<Object> risks = new ArrayList<>();
    List<Object> next = new ArrayList<>();
    int pending = ((Number) cards.get(2).get("value")).intValue();
    if (pending > 0) {
      risks.add(Map.of("title", pending + " entries waiting for review", "detail", "Entrants see nothing until an entry is approved."));
      next.add(Map.of("action", "Review the waiting entries", "reason", "Content approvals tab."));
    }
    if (counts.get("guardian_pending") instanceof Number g && g.intValue() > 0) {
      risks.add(Map.of("title", g + " children's entries waiting for a guardian", "detail", "They cannot be approved until a guardian consents."));
    }
    if (!challengeId.isEmpty()) {
      var state = results.state(challengeId);
      if ("tie_break_pending".equals(state.getStatus())) {
        risks.add(Map.of("title", "A result is tied", "detail", "No winner is shown and no prize is paid until it is settled."));
        next.add(Map.of("action", "Settle the tie in Results", "reason", "As the published rules say."));
      }
      if ("awaiting_approval".equals(state.getStatus())) {
        next.add(Map.of("action", "Have a second administrator approve the results", "reason", "Results tab."));
      }
      JsonNode c = catalog.get(challengeId).orElse(null);
      if (c != null && c.path("judges_needed").asInt(0) > 0) {
        next.add(Map.of("action", "Invite more judges", "reason", "The panel is short of the judges required."));
      }
      if (counts.get("refunds_pending") instanceof Number r && r.intValue() > 0) {
        next.add(Map.of("action", "Process " + r + " refund(s)", "reason", "Funds tab, refund queue."));
      }
    }
    String summary = "Section " + (section.isEmpty() ? "overview" : section) + ": " + cards.get(0).get("value")
        + " entries, " + cards.get(1).get("value") + " approved, " + cards.get(3).get("value") + " counted votes."
        + (risks.isEmpty() ? " Nothing needs urgent attention." : " " + risks.size() + " thing(s) need attention.");
    return Map.of("summary", summary, "key_numbers", keyNumbers, "risks", risks, "next_actions", next);
  }

  // ─────────────────────────────── plumbing ────────────────────────────────

  private static Object first(Map<String, Object> p, String... keys) {
    for (String k : keys) {
      if (p.get(k) != null && !String.valueOf(p.get(k)).isBlank()) return p.get(k);
    }
    return "";
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }

  private static String nz(String s, String dflt) {
    return s == null || s.isBlank() ? dflt : s;
  }

  private static ResponseEntity<?> ok(Object data) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("data", data);
    return ResponseEntity.ok(out);
  }

  private static ResponseEntity<?> fail(int status, String code, String message) {
    return ResponseEntity.status(status).body(Map.of("ok", false, "error", Map.of("code", code, "message", message)));
  }
}
