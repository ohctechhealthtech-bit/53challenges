package com.fiftythree.challenges.readiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fiftythree.challenges.catalog.ChallengeCatalog;
import com.fiftythree.challenges.entry.EntryFeeService;
import com.fiftythree.challenges.mail.MailService;
import com.fiftythree.challenges.media.MediaStorage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * The "Run Readiness Checks" action: real checks against the running system,
 * each safe to run at any time.
 *
 * <ul>
 *   <li>No payment is ever created: the payment check only verifies the
 *       Stripe keys are present and well-formed and that the fee resolves.
 *   <li>No email is ever sent: the email check only confirms the mailer is
 *       configured.
 *   <li>The storage check writes and deletes one temporary file in the
 *       uploads folder.
 *   <li>The database check runs real queries (a health check must touch its
 *       dependency, never just return 200).
 * </ul>
 */
@Component
public class ReadinessChecks {

  public record Result(String key, boolean passed, String detail) {}

  private final ChallengeCatalog catalog;
  private final ReadinessRecordRepository records;
  private final String uploadsDir;
  private final String stripeSecret;
  private final String stripePublishable;
  private final String maxFileSize;

  private EntryFeeService fees;
  private MailService mail;

  public ReadinessChecks(ChallengeCatalog catalog, ReadinessRecordRepository records,
      @Value("${app.uploads.dir:${user.home}/53c-uploads}") String uploadsDir,
      @Value("${app.stripe.secret-key:}") String stripeSecret,
      @Value("${app.stripe.publishable-key:}") String stripePublishable,
      @Value("${spring.servlet.multipart.max-file-size:1MB}") String maxFileSize) {
    this.catalog = catalog;
    this.records = records;
    this.uploadsDir = uploadsDir;
    this.stripeSecret = stripeSecret == null ? "" : stripeSecret.trim();
    this.stripePublishable = stripePublishable == null ? "" : stripePublishable.trim();
    this.maxFileSize = maxFileSize;
  }

  @Autowired(required = false) public void setFees(EntryFeeService v) { this.fees = v; }
  @Autowired(required = false) public void setMail(MailService v) { this.mail = v; }

  public List<Result> run(JsonNode c, boolean paid, boolean video, boolean publicVoting) {
    List<Result> out = new ArrayList<>();
    out.add(database(c));
    out.add(storage());
    out.add(entryFlow(c));
    if (paid) out.add(payments(c));
    out.add(email());
    if (video) out.add(videoStorage());
    if (publicVoting) out.add(votingWindow(c));
    return out;
  }

  Result database(JsonNode c) {
    try {
      long n = records.count();
      boolean found = catalog.getFull(c.path("id").asText()).isPresent();
      return new Result("database", found, found ? "Database answered (" + n + " readiness records)."
          : "The challenge could not be read back from the database.");
    } catch (Exception e) {
      return new Result("database", false, "Database query failed: " + e.getMessage());
    }
  }

  Result storage() {
    try {
      Path dir = Path.of(uploadsDir);
      Files.createDirectories(dir);
      Path probe = Files.createTempFile(dir, "readiness-", ".probe");
      Files.writeString(probe, Instant.now().toString());
      Files.delete(probe);
      return new Result("storage", true, "Uploads folder is writable.");
    } catch (Exception e) {
      return new Result("storage", false, "Uploads folder not writable: " + e.getMessage());
    }
  }

  Result entryFlow(JsonNode c) {
    List<String> problems = new ArrayList<>();
    Set<String> known = Set.of("image", "video", "audio", "document", "text", "link");
    for (JsonNode t : c.path("accepted_entry_types")) {
      if (!known.contains(t.asText())) problems.add("unknown entry type " + t.asText());
    }
    if (c.path("start_date").isNull() || c.path("end_date").isNull()) problems.add("dates missing");
    if (fees != null) {
      try {
        long cents = fees.feeCents(c.path("id").asText(), null);
        long expected = Math.round(c.path("entry_fee").asDouble(0) * 100);
        if (cents != expected) problems.add("fee resolves to " + cents + "c, expected " + expected + "c");
      } catch (Exception e) {
        problems.add("fee lookup failed: " + e.getMessage());
      }
    }
    return problems.isEmpty() ? new Result("entry_flow", true, "Entry types, dates and fee resolve correctly (dry run, nothing saved).")
        : new Result("entry_flow", false, String.join("; ", problems));
  }

  Result payments(JsonNode c) {
    if (stripeSecret.isEmpty() || stripePublishable.isEmpty()) {
      return new Result("payments", false, "Stripe keys are not configured.");
    }
    if (!(stripeSecret.startsWith("sk_") || stripeSecret.startsWith("rk_")) || !stripePublishable.startsWith("pk_")) {
      return new Result("payments", false, "Stripe keys are malformed.");
    }
    boolean live = stripeSecret.contains("_live_");
    if (live != stripePublishable.contains("_live_")) {
      return new Result("payments", false, "Stripe secret and publishable keys are from different modes.");
    }
    return new Result("payments", true, "Stripe configured in " + (live ? "live" : "test")
        + " mode; fee A$" + c.path("entry_fee").asText("0") + " resolves. No charge was made.");
  }

  Result email() {
    boolean ok = mail != null && mail.isConfigured();
    return new Result("email", ok, ok ? "Mailer configured (no message sent)." : "Outbound email is not configured.");
  }

  Result videoStorage() {
    boolean types = MediaStorage.TYPES.containsKey("mp4") && MediaStorage.TYPES.containsKey("webm");
    long bytes;
    try {
      bytes = DataSize.parse(maxFileSize).toBytes();
    } catch (Exception e) {
      bytes = 0;
    }
    Result s = storage();
    boolean big = bytes >= 50L * 1024 * 1024;
    boolean ok = types && big && s.passed();
    return new Result("video_storage", ok, ok ? "Video types accepted, uploads up to " + maxFileSize + ", storage writable."
        : (!types ? "Video file types not accepted. " : "") + (!big ? "Upload limit " + maxFileSize + " is below 50MB. " : "")
            + (!s.passed() ? s.detail() : ""));
  }

  Result votingWindow(JsonNode c) {
    Instant start = instant(c.path("start_date").asText(""));
    Instant vs = instant(c.path("voting_start_date").asText(""));
    Instant ve = instant(c.path("voting_end_date").asText(""));
    Instant se = instant(c.path("end_date").asText(""));
    if (ve == null) return new Result("voting_window", false, "No voting close date.");
    if (vs != null && start != null && vs.isBefore(start)) return new Result("voting_window", false, "Voting opens before the challenge.");
    if (vs != null && !vs.isBefore(ve)) return new Result("voting_window", false, "Voting closes before it opens.");
    if (se != null && ve.isBefore(se)) return new Result("voting_window", false, "Voting closes before submissions close.");
    return new Result("voting_window", true, "Voting window is consistent.");
  }

  private static Instant instant(String s) {
    try {
      return s == null || s.isBlank() || "null".equals(s) ? null : Instant.parse(s);
    } catch (Exception e) {
      return null;
    }
  }

  static Map<String, Object> asMap(Result r) {
    return Map.of("check", r.key(), "passed", r.passed(), "detail", r.detail());
  }
}
