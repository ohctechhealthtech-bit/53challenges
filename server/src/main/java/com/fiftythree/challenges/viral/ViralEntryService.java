package com.fiftythree.challenges.viral;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Extra checks for entries to a 53 Second Viral challenge, run by
 * submitChallengeEntry before anything is created:
 *
 *  - the entrant accepts the rules and confirms everyone identifiable agreed
 *    to appear and to public display; a challenge showing children also needs
 *    the entrant to confirm they are the parent or legal guardian;
 *  - the work is an uploaded video of an accepted type, under the size cap,
 *    no longer than the challenge's maximum (53 seconds by default), checked
 *    on the file itself, not on what the browser reports.
 *
 * Entries to other challenges pass straight through.
 */
@Service
public class ViralEntryService {

  static final Set<String> VIDEO_TYPES = Set.of(
      "video/mp4", "video/quicktime", "video/x-m4v", "video/3gpp", "video/webm");
  /** Types whose length can be read from the file (mvhd box). */
  static final Set<String> MEASURABLE = Set.of("video/mp4", "video/quicktime", "video/x-m4v", "video/3gpp");

  public record Check(String error, ViralEntryCheckEntity pending) {
    public boolean ok() {
      return error == null;
    }
  }

  private final ViralChallengeRepository challenges;
  private final ViralEntryCheckRepository checks;
  private final VideoProbe probe;
  private final ObjectMapper mapper;
  private final long maxBytes;

  public ViralEntryService(ViralChallengeRepository challenges, ViralEntryCheckRepository checks, VideoProbe probe,
      ObjectMapper mapper, @Value("${viral.max-video-bytes:209715200}") long maxBytes) {
    this.challenges = challenges;
    this.checks = checks;
    this.probe = probe;
    this.mapper = mapper;
    this.maxBytes = maxBytes;
  }

  public Optional<ViralChallengeEntity> forChallenge(String challengeId) {
    if (challengeId == null || challengeId.isBlank()) return Optional.empty();
    return challenges.findFirstByUpstreamChallengeId(challengeId);
  }

  /** null error = accepted (or not a viral challenge, with pending == null). */
  public Check check(String challengeId, Map<String, Object> entry, Object viralConsent, String email) {
    Optional<ViralChallengeEntity> found = forChallenge(challengeId);
    if (found.isEmpty()) return new Check(null, null);
    ViralChallengeEntity vc = found.get();
    if (!"published".equals(vc.getStatus())) {
      return new Check("This challenge is not open for entries yet.", null);
    }
    Map<String, Object> content = content(vc);
    boolean children = ViralContent.truthy(content.get("involves_children"));
    int maxSeconds = content.get("max_seconds") instanceof Number n ? n.intValue() : 53;
    Map<?, ?> consent = viralConsent instanceof Map<?, ?> m ? m : Map.of();

    if (!ViralContent.truthy(consent.get("rules_accepted"))) {
      return new Check("Please accept the challenge rules.", null);
    }
    if (!ViralContent.truthy(consent.get("participants_consent"))) {
      return new Check("Please confirm everyone in the video agreed to take part and be filmed.", null);
    }
    if (!ViralContent.truthy(consent.get("public_display_consent"))) {
      return new Check("Please confirm everyone in the video agreed to it being shown publicly.", null);
    }
    if (children && !ViralContent.truthy(consent.get("guardian_confirmed"))) {
      return new Check("This challenge involves children: the parent or legal guardian must submit it and confirm permission.", null);
    }

    String url = str(entry.get("work_url"));
    if (url.isEmpty()) {
      return new Check("Please upload your video (up to " + maxSeconds + " seconds).", null);
    }
    VideoProbe.Result r = probe.probe(url);
    if (!r.ok()) return new Check(r.error(), null);
    String type = r.contentType() == null ? "" : r.contentType().split(";")[0].trim().toLowerCase(Locale.ROOT);
    if (!VIDEO_TYPES.contains(type)) {
      return new Check("Please upload an MP4, MOV or WebM video.", null);
    }
    if (r.sizeBytes() > maxBytes) {
      return new Check("Your video is too large (max " + (maxBytes / (1024 * 1024)) + " MB). Try a shorter clip or lower quality.", null);
    }
    Double secs = r.durationSeconds();
    if (secs == null && MEASURABLE.contains(type)) {
      return new Check("We couldn't read your video's length. Please export it again as MP4 and re-upload.", null);
    }
    // Half a second of grace for encoder rounding.
    if (secs != null && secs > maxSeconds + 0.5) {
      return new Check(String.format(Locale.ROOT,
          "Your video is %.0f seconds long. The limit is %d seconds: please trim it and upload again.", secs, maxSeconds), null);
    }

    ViralEntryCheckEntity row = new ViralEntryCheckEntity();
    row.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    row.setChallengeId(challengeId);
    row.setEntrantEmail(email);
    row.setCaption(ViralContent.text(entry.get("description"), 500));
    row.setVideoUrl(url.length() > 1024 ? url.substring(0, 1024) : url);
    row.setDurationSeconds(secs == null ? null : BigDecimal.valueOf(secs).setScale(2, RoundingMode.HALF_UP));
    row.setSizeBytes(r.sizeBytes());
    row.setContentType(type);
    row.setInvolvesChildren(children);
    row.setGuardianConfirmed(ViralContent.truthy(consent.get("guardian_confirmed")));
    row.setParticipantsConsent(true);
    row.setPublicDisplayConsent(true);
    row.setRulesAccepted(true);
    row.setCreatedDate(Instant.now());
    return new Check(null, row);
  }

  /** Saves the check once the entry exists. */
  public void record(Check c, String entryId) {
    if (c == null || c.pending() == null) return;
    c.pending().setEntryId(entryId == null || entryId.isBlank() ? null : entryId);
    checks.save(c.pending());
  }

  Map<String, Object> content(ViralChallengeEntity vc) {
    try {
      return mapper.readValue(vc.getContent(), new TypeReference<Map<String, Object>>() {});
    } catch (Exception e) {
      return Map.of();
    }
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
