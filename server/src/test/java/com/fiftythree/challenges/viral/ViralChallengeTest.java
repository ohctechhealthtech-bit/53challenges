package com.fiftythree.challenges.viral;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ViralChallengeTest {

  // ---- content cleaning ----------------------------------------------------

  @Test
  void cleanKeepsOnlyKnownKeysAndHttpsImages() {
    Map<String, Object> in = new HashMap<>();
    in.put("hook", "  Two parents. One choice!  ");
    in.put("script", "<script>alert(1)</script>");
    in.put("images", Map.of("hero", "https://cdn.example.com/a.jpg", "card", "javascript:alert(1)", "share", "http://x/y.jpg"));
    in.put("hashtags", List.of("53Challenges", "#Real Reactions!", ""));
    in.put("max_seconds", "9999");
    Map<String, Object> out = ViralContent.clean(in);
    assertEquals("Two parents. One choice!", out.get("hook"));
    assertFalse(out.containsKey("script"));
    Map<?, ?> images = (Map<?, ?>) out.get("images");
    assertEquals("https://cdn.example.com/a.jpg", images.get("hero"));
    assertEquals("", images.get("card"));
    assertEquals("", images.get("share"));
    assertEquals(List.of("#53Challenges", "#RealReactions"), out.get("hashtags"));
    assertEquals(180, out.get("max_seconds"));
  }

  @Test
  void childrenAlwaysMeansCommentsOff() {
    Map<String, Object> out = ViralContent.clean(Map.of("involves_children", true, "comments_disabled", false));
    assertEquals(true, out.get("comments_disabled"));
  }

  @Test
  void publishNeedsImagesAndAltText() {
    Map<String, Object> c = ViralContent.clean(Map.of(
        "hook", "h", "description", "d", "steps", List.of(Map.of("text", "do it"))));
    List<String> missing = ViralContent.missingForPublish(c);
    assertTrue(missing.contains("hero image"));
    assertTrue(missing.contains("card image"));
    assertTrue(missing.contains("share image"));
    assertTrue(missing.contains("image alt text"));
  }

  @Test
  void slugify() {
    assertEquals("mum-vs-dad-who-will-baby-choose", ViralChallengeController.slugify("Mum vs Dad: Who Will Baby Choose?"));
    assertEquals("challenge", ViralChallengeController.slugify("!!!"));
  }

  // ---- video probe -----------------------------------------------------------

  static byte[] mvhd(int version, long timescale, long duration) {
    ByteBuffer b = ByteBuffer.allocate(200);
    b.put(new byte[] {0, 0, 0, 0, 'f', 't', 'y', 'p'});
    b.putInt(108);
    b.put(new byte[] {'m', 'v', 'h', 'd'});
    b.put((byte) version).put(new byte[3]);
    if (version == 1) {
      b.putLong(0).putLong(0).putInt((int) timescale).putLong(duration);
    } else {
      b.putInt(0).putInt(0).putInt((int) timescale).putInt((int) duration);
    }
    return b.array();
  }

  @Test
  void readsDurationFromMvhd() {
    assertEquals(53.0, VideoProbe.mvhdSeconds(mvhd(0, 1000, 53000)), 0.001);
    assertEquals(61.5, VideoProbe.mvhdSeconds(mvhd(1, 600, 36900)), 0.001);
    assertNull(VideoProbe.mvhdSeconds(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}));
  }

  @Test
  void onlyAllowListedHttpsHosts() {
    VideoProbe p = new VideoProbe("media.base44.com,base44.app");
    assertTrue(p.allowed(URI.create("https://media.base44.com/x.mp4")));
    assertTrue(p.allowed(URI.create("https://eu.media.base44.com/x.mp4")));
    assertFalse(p.allowed(URI.create("http://media.base44.com/x.mp4")));
    assertFalse(p.allowed(URI.create("https://169.254.169.254/latest")));
    assertFalse(p.allowed(URI.create("https://media.base44.com.evil.com/x.mp4")));
    assertFalse(p.allowed(URI.create("https://localhost/x.mp4")));
  }

  @Test
  void redirectsNeverReachPrivateAddresses() {
    assertFalse(VideoProbe.publicHttps(URI.create("https://127.0.0.1/x")));
    assertFalse(VideoProbe.publicHttps(URI.create("https://10.0.0.5/x")));
    assertFalse(VideoProbe.publicHttps(URI.create("https://169.254.169.254/x")));
    assertFalse(VideoProbe.publicHttps(URI.create("https://192.168.1.1/x")));
    assertFalse(VideoProbe.publicHttps(URI.create("http://8.8.8.8/x")));
    assertTrue(VideoProbe.publicHttps(URI.create("https://8.8.8.8/x")));
  }

  // ---- entry checks ----------------------------------------------------------

  private final ViralChallengeRepository repo = mock(ViralChallengeRepository.class);
  private final ViralEntryCheckRepository checks = mock(ViralEntryCheckRepository.class);
  private final VideoProbe probe = mock(VideoProbe.class);
  private ViralEntryService service;

  @BeforeEach
  void setUp() {
    service = new ViralEntryService(repo, checks, probe, new ObjectMapper(), 200L * 1024 * 1024);
  }

  private void viral(boolean children, String status) throws Exception {
    ViralChallengeEntity v = new ViralChallengeEntity();
    v.setId("v1");
    v.setStatus(status);
    v.setContent(new ObjectMapper().writeValueAsString(ViralContent.clean(Map.of("involves_children", children))));
    when(repo.findFirstByUpstreamChallengeId("up1")).thenReturn(Optional.of(v));
  }

  private static Map<String, Object> allConsent() {
    return Map.of("rules_accepted", true, "participants_consent", true, "public_display_consent", true);
  }

  @Test
  void otherChallengesPassStraightThrough() {
    when(repo.findFirstByUpstreamChallengeId(anyString())).thenReturn(Optional.empty());
    ViralEntryService.Check c = service.check("other", Map.of(), null, "a@b.c");
    assertTrue(c.ok());
    assertNull(c.pending());
    verify(probe, never()).probe(anyString());
  }

  @Test
  void draftChallengeRefusesEntries() throws Exception {
    viral(false, "draft");
    assertFalse(service.check("up1", Map.of("work_url", "https://media.base44.com/v.mp4"), allConsent(), "a@b.c").ok());
  }

  @Test
  void childrenNeedGuardianConfirmation() throws Exception {
    viral(true, "published");
    ViralEntryService.Check c = service.check("up1", Map.of("work_url", "https://media.base44.com/v.mp4"), allConsent(), "a@b.c");
    assertFalse(c.ok());
    assertTrue(c.error().contains("guardian"));
  }

  @Test
  void rejectsVideoOver53Seconds() throws Exception {
    viral(false, "published");
    when(probe.probe(anyString())).thenReturn(new VideoProbe.Result("video/mp4", 5_000_000, 61.0, null));
    ViralEntryService.Check c = service.check("up1", Map.of("work_url", "https://media.base44.com/v.mp4"), allConsent(), "a@b.c");
    assertFalse(c.ok());
    assertTrue(c.error().contains("61 seconds"));
  }

  @Test
  void rejectsNonVideoAndOversize() throws Exception {
    viral(false, "published");
    when(probe.probe(anyString())).thenReturn(new VideoProbe.Result("image/png", 10, null, null));
    assertFalse(service.check("up1", Map.of("work_url", "https://media.base44.com/x"), allConsent(), "a@b.c").ok());
    when(probe.probe(anyString())).thenReturn(new VideoProbe.Result("video/mp4", 300L * 1024 * 1024, 20.0, null));
    assertFalse(service.check("up1", Map.of("work_url", "https://media.base44.com/x"), allConsent(), "a@b.c").ok());
  }

  @Test
  void acceptsAndRecordsAValidEntry() throws Exception {
    viral(false, "published");
    when(probe.probe(anyString())).thenReturn(new VideoProbe.Result("video/mp4; codecs=avc1", 8_000_000, 52.7, null));
    ViralEntryService.Check c = service.check("up1", Map.of("work_url", "https://media.base44.com/v.mp4", "description", "Our try!"), allConsent(), "a@b.c");
    assertTrue(c.ok(), c.error());
    assertNotNull(c.pending());
    service.record(c, "entry9");
    assertEquals("entry9", c.pending().getEntryId());
    verify(checks).save(c.pending());
  }
}
