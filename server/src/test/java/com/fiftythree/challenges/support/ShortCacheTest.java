package com.fiftythree.challenges.support;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ShortCacheTest {

  @Test
  void servesFromCacheUntilInvalidated() {
    ShortCache<String> cache = new ShortCache<>(60_000, 10);
    AtomicInteger loads = new AtomicInteger();

    assertEquals("v1", cache.get("SiteSetting|a", () -> "v" + loads.incrementAndGet()));
    assertEquals("v1", cache.get("SiteSetting|a", () -> "v" + loads.incrementAndGet()));
    assertEquals(1, loads.get());

    cache.invalidate("SiteSetting|");
    assertEquals("v2", cache.get("SiteSetting|a", () -> "v" + loads.incrementAndGet()));
  }

  @Test
  void expiresAndDoesNotCacheNull() {
    ShortCache<String> cache = new ShortCache<>(0, 10);
    AtomicInteger loads = new AtomicInteger();
    cache.get("k", () -> "v" + loads.incrementAndGet());
    cache.get("k", () -> "v" + loads.incrementAndGet());
    assertEquals(2, loads.get(), "a zero TTL never serves a cached value");

    ShortCache<String> nulls = new ShortCache<>(60_000, 10);
    nulls.get("k", () -> null);
    assertEquals("x", nulls.get("k", () -> "x"));
  }
}
