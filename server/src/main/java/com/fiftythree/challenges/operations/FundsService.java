package com.fiftythree.challenges.operations;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.engine.EntryQueryRepository;
import com.fiftythree.challenges.entity.EntryEntity;
import com.fiftythree.challenges.judging.local.JudgingStore;
import com.fiftythree.challenges.payments.StripeClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The season fund ledger (Phase 5): entry fees, sponsor contributions and
 * donations coming in; prizes, sponsorship grants and costs going out;
 * refunds. Two pools per season, the sponsorship pool and the competition
 * fund; money arriving "split" is divided by the season's split percentage.
 *
 * <p>Ledger rows are append-only (kind {@code fund_txn}); a refund is its
 * own negative row, never an edit. Amounts are dollars (AUD), two decimals.
 */
@Service
public class FundsService {

  private static final Logger log = LoggerFactory.getLogger(FundsService.class);
  static final String TXN = "fund_txn";
  static final String SEASON = "fund_season";
  static final int DEFAULT_SPONSOR_PERCENT = 20;
  static final Set<String> CONTRIBUTIONS = Set.of("sponsor_contribution", "donation");
  static final Set<String> ALLOCATIONS = Set.of("split", "sponsorship_pool", "competition_fund");
  static final Set<String> PURPOSES = Set.of("prize_paid", "sponsorship_granted", "cost");
  static final Set<String> POOLS = Set.of("sponsorship_pool", "competition_fund");

  private final JudgingStore store;
  private final ChallengeCatalog catalog;
  private final EntryQueryRepository entries;
  private StripeClient stripe;

  @org.springframework.beans.factory.annotation.Value("${app.base44.app-id:6a683318ec3c2cc96e77b420}")
  private String appId;

  public FundsService(JudgingStore store, ChallengeCatalog catalog, EntryQueryRepository entries) {
    this.store = store;
    this.catalog = catalog;
    this.entries = entries;
  }

  @Autowired(required = false)
  public void setStripe(StripeClient stripe) {
    this.stripe = stripe;
  }

  // ─────────────────────────────── ledger ──────────────────────────────────

  public List<ObjectNode> transactions(String season) {
    List<ObjectNode> out = new ArrayList<>();
    store.all(TXN).forEach((id, t) -> {
      if (season.equals(t.path("season").asText(""))) {
        t.put("id", id);
        out.add(t);
      }
    });
    out.sort(Comparator.comparing((ObjectNode t) -> t.path("timestamp").asText("")).reversed());
    return out;
  }

  public int sponsorPercent(String season) {
    return store.extra(SEASON, season).path("sponsorship_pool_percent").asInt(DEFAULT_SPONSOR_PERCENT);
  }

  private ObjectNode txn(String season, String source, double amount, String pool, String actor) {
    ObjectNode t = store.newNode();
    t.put("season", season);
    t.put("source", source);
    t.put("amount", round(amount));
    t.put("gross_amount", round(amount));
    t.put("pool", pool);
    t.put("split_percent", "split".equals(pool) ? sponsorPercent(season) : 100);
    t.put("timestamp", Instant.now().toString());
    t.put("created_by_email", actor == null ? "" : actor);
    return t;
  }

  private String save(ObjectNode t, String actor) {
    String id = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
    store.putExtra(TXN, id, t, actor);
    return id;
  }

  /** Records a paid entry fee (called once the paid entry exists). */
  public void recordEntryFee(String challengeId, String entryId, long cents, String paymentIntentId) {
    String season = seasonOf(challengeId);
    ObjectNode t = txn(season.isEmpty() ? "unassigned" : season, "entry_fee", cents / 100.0, "split", "system");
    t.put("challenge_id", challengeId);
    t.put("entry_id", entryId);
    t.put("payment_intent_id", paymentIntentId);
    t.put("purpose", "entry_fee");
    save(t, "system");
  }

  // ─────────────────────────────── view ────────────────────────────────────

  public Map<String, Object> view(String challengeId) {
    JsonNode c = catalog.get(challengeId).orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
    String season = c.path("season").asText("");
    List<ObjectNode> txns = season.isEmpty() ? List.of() : transactions(season);
    double sponsorPool = 0;
    double fund = 0;
    double fees = 0;
    double contributions = 0;
    double donations = 0;
    double disbursed = 0;
    double refunded = 0;
    int paidEntries = 0;
    for (ObjectNode t : txns) {
      double amount = t.path("amount").asDouble();
      String pool = t.path("pool").asText();
      double share = t.path("split_percent").asDouble(100) / 100.0;
      switch (pool) {
        case "split" -> {
          sponsorPool += amount * share;
          fund += amount * (1 - share);
        }
        case "sponsorship_pool" -> sponsorPool += amount;
        default -> fund += amount;
      }
      switch (t.path("source").asText()) {
        case "entry_fee" -> {
          fees += amount;
          paidEntries++;
        }
        case "sponsor_contribution" -> contributions += amount;
        case "donation" -> donations += amount;
        case "refund" -> refunded += -amount;
        default -> disbursed += -amount;
      }
    }
    List<Map<String, Object>> queue = refundQueue(season.isEmpty() ? List.of() : txns);
    List<Map<String, Object>> rows = new ArrayList<>();
    for (ObjectNode t : txns) {
      Map<String, Object> m = new LinkedHashMap<>();
      for (String k : List.of("id", "timestamp", "source", "pool", "split_percent", "recipient", "purpose", "note",
          "created_by_email")) {
        m.put(k, t.path(k).isMissingNode() ? null : t.path(k).asText(""));
      }
      m.put("amount", t.path("amount").asDouble());
      m.put("gross_amount", t.path("gross_amount").asDouble());
      rows.add(m);
    }
    ObjectNode s = season.isEmpty() ? store.newNode() : store.extra(SEASON, season);
    List<Map<String, Object>> divisions = new ArrayList<>();
    for (JsonNode d : c.path("age_divisions")) {
      String id = d.asText();
      double fee = c.path("entry_fee").asDouble(0);
      boolean override = false;
      for (JsonNode o : c.path("division_fee_overrides")) {
        if (id.equals(o.path("division_id").asText()) || id.equals(o.path("division_slug").asText())) {
          fee = o.path("amount").asDouble(fee);
          override = true;
        }
      }
      divisions.add(Map.of("id", id, "name", id.substring(0, 1).toUpperCase() + id.substring(1), "fee", fee,
          "is_override", override));
    }
    long seasonChallenges = season.isEmpty() ? 0 : catalog.list(Map.of("season", season), true).size();
    boolean splitLocked = txns.stream().anyMatch(t -> "split".equals(t.path("pool").asText()));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("season", season);
    out.put("season_archived", false);
    out.put("no_season_warning", season.isEmpty()
        ? "This challenge has no season, so its money is not pooled. Set a season on the challenge." : null);
    out.put("balances", Map.of("sponsorship_pool", round(sponsorPool), "competition_fund", round(fund)));
    out.put("totals", Map.of("entry_fees_collected", round(fees), "sponsor_contributions", round(contributions),
        "donations", round(donations), "disbursed", round(disbursed), "refunded", round(refunded),
        "paid_entries", paidEntries));
    out.put("entry_fee", Map.of("base_fee", c.path("entry_fee").asDouble(0), "divisions", divisions));
    out.put("split", Map.of("sponsorship_pool_percent", sponsorPercent(season), "locked", splitLocked,
        "lock_reason", splitLocked ? "Money has already been split this season; changing the split now would rewrite it." : "",
        "season_challenges", seasonChallenges));
    out.put("refund_queue", queue);
    out.put("refund_queue_count", queue.size());
    out.put("transactions", rows);
    out.put("transaction_count", rows.size());
    out.put("transparency_report", s.has("report_generated_at")
        ? Map.of("generated_at", s.path("report_generated_at").asText()) : null);
    out.put("public_report_url", s.path("public_report_url").asText(null));
    return out;
  }

  /** Paid entries that were rejected or blocked and not yet refunded. */
  List<Map<String, Object>> refundQueue(List<ObjectNode> txns) {
    Set<String> refunded = new java.util.HashSet<>();
    txns.stream().filter(t -> "refund".equals(t.path("source").asText()))
        .forEach(t -> refunded.add(t.path("entry_id").asText()));
    List<Map<String, Object>> out = new ArrayList<>();
    for (ObjectNode t : txns) {
      if (!"entry_fee".equals(t.path("source").asText())) continue;
      String entryId = t.path("entry_id").asText("");
      if (refunded.contains(entryId)) continue;
      EntryEntity e = entries.findById(entryId).orElse(null);
      if (e == null || !Set.of("rejected", "blocked").contains(String.valueOf(e.getStatus()))) continue;
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("entry_id", entryId);
      m.put("title", e.getTitle());
      m.put("challenge_title", e.getChallengeTitle());
      m.put("entrant_name", e.getCreatorName());
      m.put("entrant_email", e.getCreatorEmail());
      m.put("rejection_reason", e.getDeclineReason() != null ? e.getDeclineReason() : e.getReviewNote());
      m.put("entry_fee_paid", t.path("amount").asDouble());
      m.put("refund_status", "pending_review");
      out.add(m);
    }
    return out;
  }

  // ─────────────────────────────── updates ─────────────────────────────────

  public Map<String, Object> update(String operation, Map<String, Object> p, String actor) {
    String season = str(p.get("season"));
    switch (operation) {
      case "set_entry_fee" -> {
        double fee = num(p.get("entryFee"));
        if (fee < 0 || fee > 10000) throw new IllegalArgumentException("Entry fee must be between 0 and 10,000.");
        List<Map<String, Object>> overrides = new ArrayList<>();
        if (p.get("divisionOverrides") instanceof List<?> l) {
          for (Object o : l) {
            if (o instanceof Map<?, ?> m) {
              double a = num(m.get("amount"));
              if (a < 0 || a > 10000) throw new IllegalArgumentException("Division fees must be between 0 and 10,000.");
              overrides.add(Map.of("division_id", str(m.get("division_id")), "amount", a));
            }
          }
        }
        catalog.update(str(p.get("challengeId")), Map.of("entry_fee", fee, "division_fee_overrides", overrides), actor)
            .orElseThrow(() -> new IllegalArgumentException("Challenge not found."));
      }
      case "update_split" -> {
        requireSeason(season);
        int pct = (int) Math.round(num(p.get("sponsorshipPoolPercent")));
        if (pct < 0 || pct > 100) throw new IllegalArgumentException("The split must be between 0 and 100%.");
        if (transactions(season).stream().anyMatch(t -> "split".equals(t.path("pool").asText()))) {
          throw new IllegalArgumentException("Money has already been split this season; the split can no longer change.");
        }
        ObjectNode s = store.extra(SEASON, season);
        s.put("sponsorship_pool_percent", pct);
        store.putExtra(SEASON, season, s, actor);
      }
      case "add_contribution" -> {
        requireSeason(season);
        String source = str(p.get("source"));
        String allocation = str(p.get("allocation"));
        double amount = num(p.get("amount"));
        if (!CONTRIBUTIONS.contains(source)) throw new IllegalArgumentException("Unknown source.");
        if (!ALLOCATIONS.contains(allocation)) throw new IllegalArgumentException("Unknown allocation.");
        if (amount <= 0) throw new IllegalArgumentException("The amount must be more than zero.");
        ObjectNode t = txn(season, source, amount, allocation, actor);
        t.put("note", str(p.get("note")));
        save(t, actor);
      }
      case "record_disbursement" -> {
        requireSeason(season);
        String pool = str(p.get("pool"));
        String purpose = str(p.get("purpose"));
        double amount = num(p.get("amount"));
        if (!POOLS.contains(pool)) throw new IllegalArgumentException("Choose the pool it comes from.");
        if (!PURPOSES.contains(purpose)) throw new IllegalArgumentException("Unknown purpose.");
        if (amount <= 0) throw new IllegalArgumentException("The amount must be more than zero.");
        if (str(p.get("recipient")).isEmpty()) throw new IllegalArgumentException("Name the recipient.");
        double balance = poolBalance(season, pool);
        if (amount > balance + 0.0001) {
          throw new IllegalArgumentException("The " + pool.replace('_', ' ') + " holds only $" + round(balance) + ".");
        }
        ObjectNode t = txn(season, purpose, -amount, pool, actor);
        t.put("purpose", purpose);
        t.put("recipient", str(p.get("recipient")));
        t.put("note", str(p.get("note")));
        save(t, actor);
      }
      case "process_refund" -> {
        String entryId = str(p.get("entryId"));
        return refund(entryId, actor);
      }
      case "generate_report" -> {
        requireSeason(season);
        ObjectNode s = store.extra(SEASON, season);
        s.put("report_generated_at", Instant.now().toString());
        String url = "/api/apps/" + appId + "/functions/fundsReport?season="
            + java.net.URLEncoder.encode(season, java.nio.charset.StandardCharsets.UTF_8);
        s.put("public_report_url", url);
        store.putExtra(SEASON, season, s, actor);
        return Map.of("public_report_url", url);
      }
      default -> throw new IllegalArgumentException("Unknown operation: " + operation);
    }
    return Map.of("success", true);
  }

  /** Refunds a rejected or blocked paid entry through Stripe, once. */
  Map<String, Object> refund(String entryId, String actor) {
    ObjectNode fee = null;
    String season = null;
    for (var e : store.all(TXN).entrySet()) {
      ObjectNode t = e.getValue();
      if ("entry_fee".equals(t.path("source").asText()) && entryId.equals(t.path("entry_id").asText())) {
        fee = t;
        season = t.path("season").asText();
      }
      if ("refund".equals(t.path("source").asText()) && entryId.equals(t.path("entry_id").asText())) {
        throw new IllegalArgumentException("This entry has already been refunded.");
      }
    }
    if (fee == null) throw new IllegalArgumentException("No paid entry fee is recorded for this entry.");
    EntryEntity entry = entries.findById(entryId).orElseThrow(() -> new IllegalArgumentException("Entry not found."));
    if (!Set.of("rejected", "blocked").contains(String.valueOf(entry.getStatus()))) {
      throw new IllegalArgumentException("Only a rejected or blocked entry is refunded.");
    }
    String intent = fee.path("payment_intent_id").asText("");
    String refundId = "";
    if (!intent.isEmpty()) {
      if (stripe == null || !stripe.isConfigured()) throw new IllegalArgumentException("Payments are not configured.");
      try {
        refundId = stripe.refund(intent, "refund-" + entryId).path("id").asText("");
      } catch (StripeClient.StripeException e) {
        throw new IllegalArgumentException("Stripe refused the refund: " + e.getMessage());
      }
    }
    ObjectNode t = txn(season, "refund", -fee.path("amount").asDouble(), fee.path("pool").asText("split"), actor);
    t.put("split_percent", fee.path("split_percent").asInt(100));
    t.put("entry_id", entryId);
    t.put("purpose", "refund");
    t.put("recipient", entry.getCreatorName() == null ? "" : entry.getCreatorName());
    t.put("note", refundId.isEmpty() ? "Refund recorded" : "Stripe refund " + refundId);
    save(t, actor);
    log.info("Refunded entry {} by {}", entryId, actor);
    return Map.of("success", true, "refund_id", refundId);
  }

  double poolBalance(String season, String pool) {
    double b = 0;
    for (ObjectNode t : transactions(season)) {
      double amount = t.path("amount").asDouble();
      double share = t.path("split_percent").asDouble(100) / 100.0;
      String p = t.path("pool").asText();
      if ("split".equals(p)) b += "sponsorship_pool".equals(pool) ? amount * share : amount * (1 - share);
      else if (pool.equals(p)) b += amount;
    }
    return b;
  }

  /** The public transparency report of a season: totals only, no names. */
  public Map<String, Object> publicReport(String season) {
    ObjectNode s = store.extra(SEASON, season);
    if (!s.has("report_generated_at")) throw new IllegalArgumentException("No report has been published for this season.");
    double in = 0;
    double out = 0;
    Map<String, Double> bySource = new LinkedHashMap<>();
    for (ObjectNode t : transactions(season)) {
      double a = t.path("amount").asDouble();
      if (a >= 0) in += a;
      else out += -a;
      bySource.merge(t.path("source").asText(), round(a), Double::sum);
    }
    return Map.of("season", season, "generated_at", s.path("report_generated_at").asText(),
        "money_in", round(in), "money_out", round(out), "by_source", bySource,
        "sponsorship_pool", round(poolBalance(season, "sponsorship_pool")),
        "competition_fund", round(poolBalance(season, "competition_fund")));
  }

  private String seasonOf(String challengeId) {
    return catalog.get(challengeId).map(c -> c.path("season").asText("")).orElse("");
  }

  private static void requireSeason(String season) {
    if (season == null || season.isBlank()) throw new IllegalArgumentException("A season is required.");
  }

  static double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }

  private static double num(Object o) {
    try {
      return o == null ? 0 : Double.parseDouble(String.valueOf(o));
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Not a number: " + o);
    }
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }
}
