package com.fiftythree.challenges.entry;

import java.util.Locale;
import java.util.Set;

/**
 * What kind of work an entry is: image, video, audio, document, text or
 * link. Entries saved before 30 Nov 2026 only recorded "text" or "link", so
 * for those the kind is read from the file's extension; that is what lets a
 * reviewer's preview play an uploaded video instead of offering a link.
 */
public final class EntryMediaType {

  public static final Set<String> KINDS = Set.of("image", "video", "audio", "document", "text", "link");

  private EntryMediaType() {}

  /** The kind to store for a new entry: the one the entry form sent, when it is a known one. */
  public static String forNewEntry(String declared, String workType, String url) {
    String d = declared == null ? "" : declared.trim().toLowerCase(Locale.ROOT);
    if (KINDS.contains(d) && !"link".equals(d)) {
      return d;
    }
    return of("text".equals(workType) ? "text" : "link", url);
  }

  /** The kind of a stored entry, inferring it from the file for older rows. */
  public static String of(String workType, String url) {
    String w = workType == null ? "" : workType.trim().toLowerCase(Locale.ROOT);
    if (KINDS.contains(w) && !"link".equals(w)) {
      return w;
    }
    String u = url == null ? "" : url.toLowerCase(Locale.ROOT);
    int q = u.indexOf('?');
    if (q >= 0) u = u.substring(0, q);
    if (u.matches(".*\\.(mp4|webm|mov|m4v)$")) return "video";
    if (u.matches(".*\\.(png|jpe?g|webp|gif|heic|avif)$")) return "image";
    if (u.matches(".*\\.(mp3|wav|ogg|m4a)$")) return "audio";
    if (u.matches(".*\\.(pdf|docx?|pptx?)$")) return "document";
    if (u.endsWith(".txt")) return "text";
    return w.isEmpty() ? (u.isEmpty() ? "text" : "link") : w;
  }
}
