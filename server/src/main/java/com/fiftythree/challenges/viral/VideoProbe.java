package com.fiftythree.challenges.viral;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Reads an uploaded video's type, size and duration without downloading it.
 *
 * The link must point at an allow-listed host (the media storage the upload
 * widget uses). That host may redirect to its CDN: redirects are followed
 * only to https hosts with public addresses (never loopback, private or
 * link-local), at most three times. At most
 * two small ranges of the file are read. Duration comes from the MP4/MOV
 * "mvhd" box, which phones write at the start or the end of the file.
 */
@Component
public class VideoProbe {

  /** Bytes read from each end of the file when looking for the mvhd box. */
  static final int WINDOW = 2 * 1024 * 1024;

  public record Result(String contentType, long sizeBytes, Double durationSeconds, String error) {
    public boolean ok() {
      return error == null;
    }
  }

  private final List<String> allowedHosts;
  private final HttpClient http = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NEVER)
      .connectTimeout(Duration.ofSeconds(8))
      .build();

  public VideoProbe(@Value("${viral.video-hosts:53challenges.com,media.base44.com,base44.app,base44.com}") String hosts) {
    this.allowedHosts = Arrays.stream(hosts.split(",")).map(String::trim).filter(s -> !s.isEmpty())
        .map(s -> s.toLowerCase(Locale.ROOT)).toList();
  }

  boolean allowed(URI uri) {
    if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return false;
    String h = uri.getHost().toLowerCase(Locale.ROOT);
    return allowedHosts.stream().anyMatch(a -> h.equals(a) || h.endsWith("." + a));
  }

  /** https, and every address the host resolves to is public. */
  static boolean publicHttps(URI uri) {
    if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return false;
    try {
      for (InetAddress a : InetAddress.getAllByName(uri.getHost())) {
        if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
            || a.isAnyLocalAddress() || a.isMulticastAddress()) {
          return false;
        }
        byte[] b = a.getAddress();
        // IPv6 unique-local (fc00::/7) and IPv4 carrier-grade NAT (100.64/10).
        if (b.length == 16 && (b[0] & 0xfe) == 0xfc) return false;
        if (b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64) return false;
      }
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  public Result probe(String url) {
    URI uri;
    try {
      uri = URI.create(url);
    } catch (Exception e) {
      return new Result(null, 0, null, "The video link is not valid.");
    }
    if (!allowed(uri)) {
      return new Result(null, 0, null, "Please upload your video with the upload button.");
    }
    try {
      HttpResponse<byte[]> head = send(uri, 0, WINDOW - 1);
      if (head == null) return new Result(null, 0, null, "We couldn't read your video. Please upload it again.");
      String type = head.headers().firstValue("content-type").orElse("").toLowerCase(Locale.ROOT);
      long size = totalSize(head);
      Double duration = mvhdSeconds(head.body());
      if (duration == null && size > WINDOW) {
        HttpResponse<byte[]> tail = send(head.uri(), Math.max(0, size - WINDOW), size - 1);
        if (tail != null) duration = mvhdSeconds(tail.body());
      }
      return new Result(type, size, duration, null);
    } catch (Exception e) {
      return new Result(null, 0, null, "We couldn't read your video. Please upload it again.");
    }
  }

  private HttpResponse<byte[]> send(URI uri, long from, long to) throws Exception {
    URI current = uri;
    for (int hop = 0; hop < 4; hop++) {
      if (hop == 0 ? !allowed(current) : !publicHttps(current)) return null;
      HttpRequest req = HttpRequest.newBuilder(current).timeout(Duration.ofSeconds(20))
          .header("Range", "bytes=" + from + "-" + to).GET().build();
      // At most the window asked for, even if the server ignores Range.
      HttpResponse<byte[]> res = http.send(req,
          com.fiftythree.challenges.support.CappedBody.upTo(to - from + 1, false));
      int s = res.statusCode();
      if (s >= 300 && s < 400) {
        String loc = res.headers().firstValue("location").orElse(null);
        if (loc == null) return null;
        current = current.resolve(loc);
        continue;
      }
      return s == 200 || s == 206 ? res : null;
    }
    return null;
  }

  private static long totalSize(HttpResponse<byte[]> res) {
    String range = res.headers().firstValue("content-range").orElse("");
    int slash = range.lastIndexOf('/');
    if (slash >= 0) {
      try {
        return Long.parseLong(range.substring(slash + 1).trim());
      } catch (NumberFormatException ignored) {
        // fall through
      }
    }
    return res.headers().firstValueAsLong("content-length").orElse(res.body().length);
  }

  /** Duration in seconds from the first "mvhd" box in the bytes, or null. */
  static Double mvhdSeconds(byte[] b) {
    if (b == null) return null;
    for (int i = 4; i + 4 < b.length; i++) {
      if (b[i] == 'm' && b[i + 1] == 'v' && b[i + 2] == 'h' && b[i + 3] == 'd') {
        int p = i + 4;
        if (p + 1 > b.length) return null;
        int version = b[p] & 0xff;
        p += 4; // version + flags
        long timescale;
        long duration;
        if (version == 1) {
          if (p + 28 > b.length) return null;
          p += 16; // creation + modification (8 + 8)
          timescale = u32(b, p);
          duration = u64(b, p + 4);
        } else {
          if (p + 16 > b.length) return null;
          p += 8; // creation + modification (4 + 4)
          timescale = u32(b, p);
          duration = u32(b, p + 4);
        }
        if (timescale <= 0 || duration < 0) return null;
        return duration / (double) timescale;
      }
    }
    return null;
  }

  private static long u32(byte[] b, int p) {
    return ((long) (b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff);
  }

  private static long u64(byte[] b, int p) {
    return (u32(b, p) << 32) | u32(b, p + 4);
  }
}
