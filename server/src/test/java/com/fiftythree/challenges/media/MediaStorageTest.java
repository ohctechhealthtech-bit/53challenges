package com.fiftythree.challenges.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Uploads on this server, and entry uploads that stay private until their entry is saved. */
class MediaStorageTest {

  @TempDir
  Path dir;

  private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13};

  private MediaStorage storage() {
    return new MediaStorage(dir.toString(), "https://53challenges.com", "app1");
  }

  private static String name(String url) {
    return url.substring(url.lastIndexOf('/') + 1);
  }

  @Test
  void anOrdinaryUploadIsPublicAtOnce() throws Exception {
    MediaStorage s = storage();
    String url = s.store("a.png", "image/png", new ByteArrayInputStream(PNG));
    assertTrue(url.startsWith("https://53challenges.com/api/apps/app1/functions/files/"));
    assertTrue(s.find(name(url)).isPresent());
  }

  @Test
  void anEntryUploadIsPrivateUntilClaimed() throws Exception {
    MediaStorage s = storage();
    String url = s.store("a.png", "image/png", new ByteArrayInputStream(PNG), true);
    assertFalse(s.find(name(url)).isPresent(), "not served before the entry exists");
    assertTrue(Files.exists(dir.resolve("pending").resolve(name(url))));

    assertTrue(s.claim(url));
    assertTrue(s.find(name(url)).isPresent(), "public once the entry is saved");
    assertFalse(s.claim(url), "claiming twice does nothing");
  }

  @Test
  void claimIgnoresLinksAndOtherSites() {
    MediaStorage s = storage();
    assertFalse(s.claim("https://youtube.com/watch?v=x"));
    assertFalse(s.claim("https://53challenges.com/api/apps/app1/functions/files/../../etc/passwd"));
    assertFalse(s.claim(null));
  }

  @Test
  void abandonedEntryUploadsAreDeletedAfterADay() throws Exception {
    MediaStorage s = storage();
    String old = s.store("a.png", "image/png", new ByteArrayInputStream(PNG), true);
    String fresh = s.store("b.png", "image/png", new ByteArrayInputStream(PNG), true);
    Path oldFile = dir.resolve("pending").resolve(name(old));
    Files.setLastModifiedTime(oldFile, FileTime.from(Instant.now().minus(MediaStorage.PENDING_TTL).minusSeconds(60)));

    assertEquals(1, s.sweepPending());
    assertFalse(Files.exists(oldFile));
    assertTrue(Files.exists(dir.resolve("pending").resolve(name(fresh))));
    assertFalse(s.claim(old), "too late: the entry needs a new upload");
  }

  @Test
  void aFileWhoseContentsDoNotMatchItsTypeIsRefused() {
    MediaStorage s = storage();
    assertThrows(IllegalArgumentException.class,
        () -> s.store("a.png", "image/png", new ByteArrayInputStream("not a png".getBytes()), true));
  }

  @Test
  void aDraftUploadCanBePreviewedAndIsKeptForThirtyDays() throws Exception {
    MediaStorage s = storage();
    String url = s.store("banner.png", "image/png", new ByteArrayInputStream(PNG), MediaStorage.Hold.DRAFT);
    Path file = dir.resolve("drafts").resolve(name(url));
    assertTrue(s.find(name(url)).isPresent(), "the saved draft shows its banner");

    Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(java.time.Duration.ofDays(2))));
    assertEquals(0, s.sweepPending(), "two days is not abandoned for a draft");
    assertTrue(s.claim(url));
    assertTrue(Files.exists(dir.resolve(name(url))), "the challenge's own once the application is sent");
  }

  @Test
  void anUnsubmittedDraftUploadGoesAfterThirtyDays() throws Exception {
    MediaStorage s = storage();
    String url = s.store("banner.png", "image/png", new ByteArrayInputStream(PNG), MediaStorage.Hold.DRAFT);
    Path file = dir.resolve("drafts").resolve(name(url));
    Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(java.time.Duration.ofDays(31))));
    assertEquals(1, s.sweepPending());
    assertFalse(s.find(name(url)).isPresent());
  }

  @Test
  void eachPurposeHasItsHold() {
    assertEquals(MediaStorage.Hold.PENDING, MediaStorage.Hold.forPurpose("entry"));
    assertEquals(MediaStorage.Hold.PENDING, MediaStorage.Hold.forPurpose("pending"));
    assertEquals(MediaStorage.Hold.DRAFT, MediaStorage.Hold.forPurpose("draft"));
    assertEquals(MediaStorage.Hold.NONE, MediaStorage.Hold.forPurpose(null));
    assertEquals(MediaStorage.Hold.NONE, MediaStorage.Hold.forPurpose("anything"));
  }
}
