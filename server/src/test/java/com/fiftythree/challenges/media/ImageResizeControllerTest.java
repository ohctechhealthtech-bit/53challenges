package com.fiftythree.challenges.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ImageResizeControllerTest {

  private static byte[] png(int w, int h) throws Exception {
    BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
    for (int x = 0; x < w; x += 7) for (int y = 0; y < h; y += 5) img.setRGB(x, y, 0xFF000000 | (x * 31 + y * 17));
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    ImageIO.write(img, "png", b);
    return b.toByteArray();
  }

  @Test
  void scalesDownToSmallerJpeg() throws Exception {
    byte[] src = png(1920, 1080);
    byte[] out = ImageResizeController.scale(src, 640);
    assertNotNull(out);
    BufferedImage r = ImageIO.read(new ByteArrayInputStream(out));
    assertEquals(640, r.getWidth());
    assertEquals(360, r.getHeight());
    assertTrue(out.length < src.length, "resized copy should be smaller");
  }

  @Test
  void neverScalesUp() throws Exception {
    BufferedImage r = ImageIO.read(new ByteArrayInputStream(ImageResizeController.scale(png(300, 200), 1280)));
    assertEquals(300, r.getWidth());
  }

  @Test
  void unreadableInputGivesNull() throws Exception {
    assertNull(ImageResizeController.scale("not an image".getBytes(), 640));
  }

  @Test
  void widthsSnapToFixedSizes() {
    assertEquals(320, ImageResizeController.snap(100));
    assertEquals(640, ImageResizeController.snap(600));
    assertEquals(1920, ImageResizeController.snap(5000));
  }

  @Test
  void onlyAllowListedHttpsHosts() {
    ImageResizeController c = new ImageResizeController("base44.app,images.unsplash.com", 1024);
    assertTrue(c.allowed(URI.create("https://base44.app/api/apps/x/files/a.jpg")));
    assertTrue(c.allowed(URI.create("https://images.unsplash.com/photo-1")));
    assertFalse(c.allowed(URI.create("http://base44.app/a.jpg")));
    assertFalse(c.allowed(URI.create("https://evil.com/a.jpg")));
    assertFalse(c.allowed(URI.create("https://base44.app.evil.com/a.jpg")));
    assertFalse(ImageResizeController.publicHttps(URI.create("https://127.0.0.1/x")));
    assertFalse(c.resize("https://evil.com/a.jpg", 640).getStatusCode().is2xxSuccessful());
  }
}
