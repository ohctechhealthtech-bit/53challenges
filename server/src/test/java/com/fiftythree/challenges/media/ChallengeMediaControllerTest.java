package com.fiftythree.challenges.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fiftythree.challenges.security.CallerResolver;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ChallengeMediaControllerTest {

  @Test
  void keepsOnlyKnownFieldsAndHttpsLinks() {
    Map<String, Object> out = ChallengeMediaController.clean(Map.of(
        "hero_image", "https://cdn.example.com/h.jpg",
        "demo_video", "javascript:alert(1)",
        "poster", "http://insecure/p.jpg",
        "evil", "<script>",
        "steps", List.of(Map.of("title", "Get ready", "text", "Find a safe space", "image_url", "data:x"), Map.of("text", "")),
        "gallery", List.of(Map.of("url", "https://cdn.example.com/g.jpg", "alt", "Kids laughing"), Map.of("url", "ftp://x"))));
    assertEquals("https://cdn.example.com/h.jpg", out.get("hero_image"));
    assertEquals("", out.get("demo_video"));
    assertEquals("", out.get("poster"));
    assertFalse(out.containsKey("evil"));
    assertEquals(1, ((List<?>) out.get("steps")).size());
    assertEquals("", ((Map<?, ?>) ((List<?>) out.get("steps")).get(0)).get("image_url"));
    assertEquals(1, ((List<?>) out.get("gallery")).size());
  }

  @Test
  void onlyAdminsCanSave() {
    ChallengeMediaRepository repo = mock(ChallengeMediaRepository.class);
    CallerResolver caller = mock(CallerResolver.class);
    when(caller.isAdmin(any())).thenReturn(false);
    ChallengeMediaController c = new ChallengeMediaController(repo, caller, new ObjectMapper());
    var res = c.handle(Map.of("action", "save", "challenge_id", "abc123", "media", Map.of()));
    assertEquals(403, res.getStatusCode().value());
    verify(repo, never()).save(any());
  }

  @Test
  void rejectsBadIds() {
    ChallengeMediaController c = new ChallengeMediaController(mock(ChallengeMediaRepository.class), mock(CallerResolver.class), new ObjectMapper());
    assertEquals(400, c.handle(Map.of("action", "get", "challenge_id", "../etc")).getStatusCode().value());
  }
}
