package com.fiftythree.challenges.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Uploaded files, kept on this server (migration/REMOVE-BASE44.md, Phase 7;
 * they used to go to Base44's file store).
 *
 * <p>Each file is stored under a random 32-hex-character name with its
 * extension, in {@code app.uploads.dir}, and served back by
 * {@link MediaFileController} at {@code /api/apps/<appId>/functions/files/<name>}.
 * Only the types below are accepted; the type is decided by the extension
 * and checked against the file's first bytes, so a script cannot be stored
 * as an image.
 */
@Service
public class MediaStorage {

  private static final Logger log = LoggerFactory.getLogger(MediaStorage.class);
  private static final SecureRandom RANDOM = new SecureRandom();
  public static final Pattern NAME = Pattern.compile("^[0-9a-f]{32}\\.[a-z0-9]{2,5}$");

  /** Accepted extensions and the content type they are served with. */
  public static final Map<String, String> TYPES = Map.ofEntries(
      Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"), Map.entry("png", "image/png"),
      Map.entry("webp", "image/webp"), Map.entry("gif", "image/gif"), Map.entry("heic", "image/heic"),
      Map.entry("mp4", "video/mp4"), Map.entry("mov", "video/quicktime"), Map.entry("webm", "video/webm"),
      Map.entry("m4v", "video/mp4"), Map.entry("mp3", "audio/mpeg"), Map.entry("m4a", "audio/mp4"),
      Map.entry("wav", "audio/wav"), Map.entry("ogg", "audio/ogg"), Map.entry("pdf", "application/pdf"),
      Map.entry("doc", "application/msword"),
      Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
      Map.entry("ppt", "application/vnd.ms-powerpoint"),
      Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
      Map.entry("txt", "text/plain"));

  private final Path dir;
  private final String publicBase;

  public MediaStorage(@Value("${app.uploads.dir:${user.home}/53c-uploads}") String dir,
      @Value("${app.site-url:https://53challenges.com}") String siteUrl,
      @Value("${app.base44.app-id:6a683318ec3c2cc96e77b420}") String appId) {
    this.dir = Path.of(dir).toAbsolutePath().normalize();
    this.publicBase = siteUrl.replaceAll("/+$", "") + "/api/apps/" + appId + "/functions/files/";
  }

  /** Stores an upload; returns its public URL. */
  public String store(String originalName, String declaredType, InputStream in) throws IOException {
    return store(originalName, declaredType, in, Hold.NONE);
  }

  /** How long an unclaimed entry upload is kept before it is deleted. */
  static final java.time.Duration PENDING_TTL = java.time.Duration.ofHours(24);
  /** How long an unclaimed upload on a saved draft (a host's banner) is kept. */
  static final java.time.Duration DRAFT_TTL = java.time.Duration.ofDays(30);

  /**
   * Where an upload waits until the form it belongs to is submitted.
   * PENDING: not viewable, deleted after a day (entries, judge applications,
   * enquiries: sent in one go). DRAFT: viewable, so a saved draft can show
   * its preview, deleted after 30 days (the host application's banner).
   */
  public enum Hold {
    NONE(null, null), PENDING("pending", PENDING_TTL), DRAFT("drafts", DRAFT_TTL);

    final String folder;
    final java.time.Duration ttl;

    Hold(String folder, java.time.Duration ttl) {
      this.folder = folder;
      this.ttl = ttl;
    }

    /** The hold an upload's {@code purpose} asks for. */
    public static Hold forPurpose(String purpose) {
      if (purpose == null) return NONE;
      return switch (purpose) {
        case "entry", "pending" -> PENDING;
        case "draft" -> DRAFT;
        default -> NONE;
      };
    }
  }

  /** Same as {@code store(..., Hold.PENDING)} when {@code pending}. */
  public String store(String originalName, String declaredType, InputStream in, boolean pending)
      throws IOException {
    return store(originalName, declaredType, in, pending ? Hold.PENDING : Hold.NONE);
  }

  /**
   * Stores an upload. A {@code pending} one (an entry's file, sent with the
   * final submit) goes to {@code pending/}, is not served, and only becomes
   * public when {@link #claim} is called after the entry has been saved. If
   * the entry never is (verification or payment failed, the entrant gave
   * up), {@link #sweepPending} deletes it after {@link #PENDING_TTL}.
   */
  public String store(String originalName, String declaredType, InputStream in, Hold hold)
      throws IOException {
    String ext = extension(originalName, declaredType);
    if (ext == null) {
      throw new IllegalArgumentException("This kind of file can't be uploaded. Use an image, video, audio, PDF, Word or PowerPoint file.");
    }
    Path target = hold.folder == null ? dir : dir.resolve(hold.folder);
    Files.createDirectories(target);
    byte[] raw = new byte[16];
    RANDOM.nextBytes(raw);
    String name = HexFormat.of().formatHex(raw) + "." + ext;
    Path tmp = Files.createTempFile(target, "up-", ".part");
    try {
      Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
      if (!contentMatches(tmp, ext)) {
        throw new IllegalArgumentException("The file's contents don't match its type.");
      }
      Files.move(tmp, target.resolve(name), StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(tmp);
    }
    log.info("Stored upload {} ({}){}", name, TYPES.get(ext), hold.folder == null ? "" : " in " + hold.folder);
    return publicBase + name;
  }

  /**
   * Makes a pending upload public, once its entry has been saved. Takes the
   * file's public URL; anything that is not one of this site's pending files
   * (a link, an older upload, a file already claimed) is left alone. Returns
   * whether a file was moved.
   */
  public boolean claim(String url) {
    if (url == null || !url.startsWith(publicBase)) return false;
    String name = url.substring(publicBase.length());
    if (!NAME.matcher(name).matches()) return false;
    Path from = dir.resolve(Hold.PENDING.folder).resolve(name);
    if (!Files.isRegularFile(from)) from = dir.resolve(Hold.DRAFT.folder).resolve(name);
    if (!Files.isRegularFile(from)) return false;
    try {
      Files.move(from, dir.resolve(name), StandardCopyOption.ATOMIC_MOVE);
      return true;
    } catch (IOException e) {
      log.error("Could not make upload {} public", name, e);
      return false;
    }
  }

  /** Deletes pending uploads older than {@link #PENDING_TTL}: entries that were never submitted. */
  @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
  public int sweepPending() {
    return sweep(Hold.PENDING) + sweep(Hold.DRAFT);
  }

  private int sweep(Hold hold) {
    Path pending = dir.resolve(hold.folder);
    if (!Files.isDirectory(pending)) return 0;
    java.time.Instant cutoff = java.time.Instant.now().minus(hold.ttl);
    int removed = 0;
    try (var files = Files.list(pending)) {
      for (Path f : (Iterable<Path>) files::iterator) {
        try {
          if (Files.isRegularFile(f) && Files.getLastModifiedTime(f).toInstant().isBefore(cutoff)) {
            Files.delete(f);
            removed++;
          }
        } catch (IOException e) {
          log.warn("Could not delete abandoned upload {}: {}", f.getFileName(), e.toString());
        }
      }
    } catch (IOException e) {
      log.warn("Could not sweep pending uploads: {}", e.toString());
    }
    if (removed > 0) log.info("Deleted {} abandoned upload(s) from {}", removed, hold.folder);
    return removed;
  }

  /** The stored file for a public name, if it exists. Names are checked, so no path can escape the folder. */
  public Optional<Path> find(String name) {
    if (name == null || !NAME.matcher(name).matches()) return Optional.empty();
    for (Path folder : java.util.List.of(dir, dir.resolve(Hold.DRAFT.folder))) {
      Path p = folder.resolve(name).normalize();
      if (p.startsWith(dir) && Files.isRegularFile(p)) return Optional.of(p);
    }
    return Optional.empty();
  }

  public static String typeOf(String name) {
    String ext = name.substring(name.lastIndexOf('.') + 1);
    return TYPES.getOrDefault(ext, "application/octet-stream");
  }

  static String extension(String originalName, String declaredType) {
    String n = originalName == null ? "" : originalName.toLowerCase(Locale.ROOT);
    int dot = n.lastIndexOf('.');
    String ext = dot >= 0 ? n.substring(dot + 1) : "";
    if (TYPES.containsKey(ext)) return ext;
    // No usable extension: take it from the declared type.
    String t = declaredType == null ? "" : declaredType.toLowerCase(Locale.ROOT);
    return TYPES.entrySet().stream().filter(e -> e.getValue().equals(t)).map(Map.Entry::getKey)
        .findFirst().orElse(null);
  }

  /** The first bytes must look like the claimed type (text and Office formats are only size-checked). */
  static boolean contentMatches(Path file, String ext) throws IOException {
    byte[] h = new byte[16];
    int n;
    try (InputStream in = Files.newInputStream(file)) {
      n = in.read(h);
    }
    if (n <= 0) return false;
    String hex = HexFormat.of().formatHex(h, 0, Math.max(0, n));
    String ascii = new String(h, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1);
    return switch (ext) {
      case "jpg", "jpeg" -> hex.startsWith("ffd8ff");
      case "png" -> hex.startsWith("89504e47");
      case "gif" -> ascii.startsWith("GIF8");
      case "webp" -> ascii.startsWith("RIFF") && ascii.contains("WEBP");
      case "pdf" -> ascii.startsWith("%PDF");
      case "mp4", "m4v", "mov", "m4a", "heic" -> ascii.length() >= 8 && ascii.substring(4, 8).matches("ftyp|moov|mdat|wide|free");
      case "webm" -> hex.startsWith("1a45dfa3");
      case "mp3" -> ascii.startsWith("ID3") || hex.startsWith("fff");
      case "wav" -> ascii.startsWith("RIFF");
      case "ogg" -> ascii.startsWith("OggS");
      case "docx", "pptx" -> hex.startsWith("504b0304");
      case "doc", "ppt" -> hex.startsWith("d0cf11e0");
      case "txt" -> true;
      default -> false;
    };
  }
}
