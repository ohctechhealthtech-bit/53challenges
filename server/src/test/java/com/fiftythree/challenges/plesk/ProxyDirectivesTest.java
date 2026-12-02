package com.fiftythree.challenges.plesk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;

/**
 * The nginx a challenge subdomain is given.
 *
 * <p>These directives are written to a vhost and then applied by a Plesk
 * reconfigure, so a mistake does not surface as a failing request — it
 * surfaces as a subdomain that will not come up at all, minutes later, on a
 * machine nobody is watching. Cheap to pin here.
 */
class ProxyDirectivesTest {

  private PleskShellOps ops(String target) {
    return new PleskShellOps(mock(PleskClient.class), mock(PrivateFileStore.class), target);
  }

  private static int countLocations(String directives, String prefix) {
    int count = 0;
    for (String line : directives.split("\n")) {
      if (line.trim().startsWith(prefix)) {
        count++;
      }
    }
    return count;
  }

  /**
   * Two {@code location /api/} blocks in one server context is an nginx
   * configuration error. A cron on the server appends its own, so the one
   * written here must be the only one this code contributes.
   */
  @Test
  void thereIsExactlyOneApiLocation() {
    String directives = ops("http://127.0.0.1:8081").proxyDirectives();

    assertEquals(1, countLocations(directives, "location /api/ {"));
    assertEquals(1, countLocations(directives, "location"));
  }

  /** Base44 is gone: every API call goes to this application, nothing to base44.app. */
  @Test
  void allOfTheApiGoesToThisApplication() {
    String directives = ops("http://127.0.0.1:8081").proxyDirectives();

    assertTrue(directives.contains("proxy_pass http://127.0.0.1:8081;"));
    assertFalse(directives.contains("base44"), directives);
  }

  /** Uploads go through /api/ too, so the body limit must allow them. */
  @Test
  void largeUploadsAreAllowed() {
    assertTrue(ops("http://127.0.0.1:8081").proxyDirectives().contains("client_max_body_size 500m;"));
  }

  @Test
  void theTargetIsConfigurableAndBlankFallsBackToTheDefault() {
    assertTrue(ops("http://127.0.0.1:9999").proxyDirectives().contains("proxy_pass http://127.0.0.1:9999;"));
    assertTrue(ops("  ").proxyDirectives().contains("proxy_pass http://127.0.0.1:8081;"));
    assertTrue(ops(null).proxyDirectives().contains("proxy_pass http://127.0.0.1:8081;"));
  }
}
