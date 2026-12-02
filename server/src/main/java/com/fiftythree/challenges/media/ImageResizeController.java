package com.fiftythree.challenges.media;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves a smaller copy of a large image: GET .../functions/imageResize?src=&w=
 *
 * Cover photos are uploaded at 1920px; a card shows them at ~320px. This
 * fetches the original once (allow-listed https hosts only; redirects only
 * to public addresses), scales it to one of a few fixed widths, re-encodes
 * it as a progressive JPEG at moderate quality, keeps it in a bounded memory
 * cache and lets browsers and proxies cache it for 30 days (the result for a
 * given src+w never changes). Anything it cannot handle is answered with a
 * redirect to the original, so an image never goes missing because of this.
 */
@RestController
public class ImageResizeController {

  private static final Logger log = LoggerFactory.getLogger(ImageResizeController.class);
  static final int[] WIDTHS = {320, 480, 640, 960, 1280, 1920};
  static final int MAX_SOURCE_BYTES = 15 * 1024 * 1024;
  static final long MAX_PIXELS = 40_000_000L;
  static final float QUALITY = 0.78f;

  private final List<String> allowedHosts;
  private final long cacheBytes;
  private final Map<String, byte[]> cache = new LinkedHashMap<>(64, 0.75f, true);
  private long cached;
  private final HttpClient http = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NEVER)
      .connectTimeout(Duration.ofSeconds(6))
      .build();

  public ImageResizeController(
      @Value("${images.allowed-hosts:53challenges.com,base44.app,media.base44.com,base44.com,images.unsplash.com}") String hosts,
      @Value("${images.cache-bytes:67108864}") long cacheBytes) {
    this.allowedHosts = Arrays.stream(hosts.split(",")).map(String::trim).filter(s -> !s.isEmpty())
        .map(s -> s.toLowerCase(Locale.ROOT)).toList();
    this.cacheBytes = cacheBytes;
  }

  static int snap(int w) {
    for (int s : WIDTHS) if (w <= s) return s;
    return WIDTHS[WIDTHS.length - 1];
  }

  boolean allowed(URI u) {
    if (u == null || !"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null) return false;
    String h = u.getHost().toLowerCase(Locale.ROOT);
    return allowedHosts.stream().anyMatch(a -> h.equals(a) || h.endsWith("." + a));
  }

  static boolean publicHttps(URI u) {
    if (u == null || !"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null) return false;
    try {
      for (InetAddress a : InetAddress.getAllByName(u.getHost())) {
        if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        if (b.length == 16 && (b[0] & 0xfe) == 0xfc) return false;
        if (b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64) return false;
      }
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  @GetMapping("/api/apps/{appId}/functions/imageResize")
  public ResponseEntity<?> resize(@RequestParam("src") String src, @RequestParam(value = "w", defaultValue = "640") int w) {
    URI uri;
    try {
      uri = URI.create(src.trim());
    } catch (Exception e) {
      return ResponseEntity.badRequest().build();
    }
    if (!allowed(uri)) return ResponseEntity.badRequest().build();
    int width = snap(Math.max(1, w));
    String key = width + "|" + uri;

    byte[] out;
    synchronized (cache) {
      out = cache.get(key);
    }
    if (out == null) {
      try {
        out = scale(fetch(uri), width);
      } catch (Exception e) {
        log.debug("imageResize falling back to original for {}: {}", uri, e.toString());
        out = null;
      }
      if (out == null) {
        // Unreadable or unsupported (e.g. WebP, animated GIF): use the original.
        return ResponseEntity.status(HttpStatus.FOUND).location(uri)
            .cacheControl(CacheControl.maxAge(Duration.ofHours(1))).build();
      }
      synchronized (cache) {
        if (!cache.containsKey(key)) {
          cache.put(key, out);
          cached += out.length;
          var it = cache.entrySet().iterator();
          while (cached > cacheBytes && it.hasNext()) {
            cached -= it.next().getValue().length;
            it.remove();
          }
        }
      }
    }
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic().immutable())
        .header(HttpHeaders.VARY, "Accept-Encoding")
        .body(out);
  }

  private byte[] fetch(URI uri) throws Exception {
    URI current = uri;
    for (int hop = 0; hop < 4; hop++) {
      if (hop == 0 ? !allowed(current) : !publicHttps(current)) throw new IllegalStateException("host not allowed");
      HttpResponse<byte[]> res = http.send(
          HttpRequest.newBuilder(current).timeout(Duration.ofSeconds(15)).GET().build(),
          com.fiftythree.challenges.support.CappedBody.upTo(MAX_SOURCE_BYTES, true));
      int s = res.statusCode();
      if (s >= 300 && s < 400) {
        current = current.resolve(res.headers().firstValue("location").orElseThrow());
        continue;
      }
      if (s != 200) throw new IllegalStateException("status " + s);
      if (res.body().length > MAX_SOURCE_BYTES) throw new IllegalStateException("too large");
      return res.body();
    }
    throw new IllegalStateException("too many redirects");
  }

  /** Scales to `width` (never up) and encodes as progressive JPEG; null if the image cannot be read. */
  static byte[] scale(byte[] bytes, int width) throws Exception {
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
      if (in == null) return null;
      Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
      if (!readers.hasNext()) return null;
      ImageReader reader = readers.next();
      try {
        reader.setInput(in, true, true);
        int sw = reader.getWidth(0);
        int sh = reader.getHeight(0);
        if ((long) sw * sh > MAX_PIXELS) return null;
        BufferedImage src = reader.read(0);
        int tw = Math.min(width, sw);
        int th = Math.max(1, Math.round(sh * (tw / (float) sw)));
        BufferedImage dst = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        g.setColor(java.awt.Color.WHITE); // transparent areas become white, not black
        g.fillRect(0, 0, tw, th);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(src, 0, 0, tw, th, null);
        g.dispose();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bos)) {
          writer.setOutput(out);
          ImageWriteParam p = writer.getDefaultWriteParam();
          p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
          p.setCompressionQuality(QUALITY);
          p.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
          writer.write(null, new IIOImage(dst, null, null), p);
        } finally {
          writer.dispose();
        }
        return bos.toByteArray();
      } finally {
        reader.dispose();
      }
    }
  }
}
