package com.fiftythree.challenges.media;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves uploaded files ({@link MediaStorage}). Public: entries, covers and
 * avatars are shown to everyone. Names are random and never reused, so a
 * file can be cached for a year. Range requests (video seeking) are handled
 * by Spring's resource support.
 */
@RestController
public class MediaFileController {

  private final MediaStorage storage;

  public MediaFileController(MediaStorage storage) {
    this.storage = storage;
  }

  @GetMapping("/api/apps/{appId}/functions/files/{name:.+}")
  public ResponseEntity<FileSystemResource> file(@PathVariable("name") String name) {
    Path p = storage.find(name).orElse(null);
    if (p == null) return ResponseEntity.notFound().build();
    String type = MediaStorage.typeOf(name);
    boolean inline = type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/")
        || type.equals("application/pdf");
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(type))
        .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
        .header(HttpHeaders.CONTENT_DISPOSITION,
            (inline ? ContentDisposition.inline() : ContentDisposition.attachment()).filename(name).build().toString())
        .header("X-Content-Type-Options", "nosniff")
        // A stored file is content, never a page: nothing in it may run.
        // "sandbox" only on downloads: on an image, video or PDF opened in the
        // browser it gives the viewer page an opaque origin, so media-src
        // 'self' matches nothing and the video never loads (stuck at 0:00).
        // Their contents were checked against the type on upload, and nosniff
        // stops them being read as anything else.
        .header("Content-Security-Policy", inline
            ? "default-src 'none'; img-src 'self'; media-src 'self'; style-src 'unsafe-inline'; object-src 'self'"
            : "default-src 'none'; sandbox")
        .body(new FileSystemResource(p));
  }
}
