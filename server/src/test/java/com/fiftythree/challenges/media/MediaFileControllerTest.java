package com.fiftythree.challenges.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fiftythree.challenges.entry.EntryMediaType;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Stored files open in the browser's own viewer; downloads stay locked down. */
class MediaFileControllerTest {

  @TempDir
  Path dir;

  private static final byte[] MP4 = {0, 0, 0, 0x20, 'f', 't', 'y', 'p', 'm', 'p', '4', '2', 0, 0, 0, 0};
  private static final byte[] DOCX = {'P', 'K', 3, 4, 0, 0, 0, 0};

  private String csp(MediaFileController c, String url) {
    return c.file(url.substring(url.lastIndexOf('/') + 1)).getHeaders().getFirst("Content-Security-Policy");
  }

  @Test
  void aVideoCanBePlayedButADownloadIsSandboxed() throws Exception {
    MediaStorage storage = new MediaStorage(dir.toString(), "https://53challenges.com", "app1");
    MediaFileController c = new MediaFileController(storage);
    String video = storage.store("clip.mp4", "video/mp4", new ByteArrayInputStream(MP4));
    String doc = storage.store("cv.docx", "", new ByteArrayInputStream(DOCX));

    String videoPolicy = csp(c, video);
    assertFalse(videoPolicy.contains("sandbox"), "sandbox stops the video loading: " + videoPolicy);
    assertTrue(videoPolicy.contains("media-src 'self'"));
    assertTrue(csp(c, doc).contains("sandbox"));
  }

  @Test
  void anEntrysKindComesFromTheFormOrItsFile() {
    assertEquals("video", EntryMediaType.forNewEntry("video", "link", "https://x/f.bin"));
    assertEquals("link", EntryMediaType.forNewEntry("bogus", "link", "https://youtube.com/watch?v=1"));
    assertEquals("text", EntryMediaType.forNewEntry("", "text", ""));
    // Older rows said "link" for everything.
    assertEquals("video", EntryMediaType.of("link", "https://53challenges.com/api/apps/a/functions/files/ab.mp4"));
    assertEquals("image", EntryMediaType.of("link", "https://media.base44.com/x/photo.JPG?w=2"));
    assertEquals("document", EntryMediaType.of("link", "https://x/y.pdf"));
    assertEquals("link", EntryMediaType.of("link", "https://vimeo.com/123"));
    assertEquals("text", EntryMediaType.of("text", ""));
  }
}
