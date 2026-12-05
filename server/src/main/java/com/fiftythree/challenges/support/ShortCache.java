package com.fiftythree.challenges.support;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A few seconds of caching for public reads that are the same for every
 * visitor (the challenge list, categories, the site theme).
 *
 * <p>At 500 concurrent visitors those reads are most of the traffic, and every
 * one of them used to go to the database. Holding the answer for a few seconds
 * turns hundreds of identical queries a second into one, while an admin's edit
 * still shows within the TTL. Only one caller rebuilds an expired entry; the
 * others wait for it rather than stampeding the database together.
 */
public final class ShortCache<V> {

  private record Entry<V>(V value, long at) {}

  private final long ttlMs;
  private final int maxEntries;
  private final ConcurrentHashMap<String, Entry<V>> entries = new ConcurrentHashMap<>();

  public ShortCache(long ttlMs, int maxEntries) {
    this.ttlMs = ttlMs;
    this.maxEntries = maxEntries;
  }

  /** The cached value, or the loader's; a null from the loader is not cached. */
  public V get(String key, Supplier<V> loader) {
    long now = System.currentTimeMillis();
    Entry<V> hit = entries.get(key);
    if (hit != null && now - hit.at() < ttlMs) {
      return hit.value();
    }
    if (entries.size() >= maxEntries) {
      // Keys come partly from request parameters; never let them grow unbounded.
      entries.clear();
    }
    Object[] out = new Object[1];
    entries.compute(key, (k, current) -> {
      if (current != null && System.currentTimeMillis() - current.at() < ttlMs) {
        out[0] = current.value();
        return current;
      }
      V loaded = loader.get();
      out[0] = loaded;
      return loaded == null ? null : new Entry<>(loaded, System.currentTimeMillis());
    });
    @SuppressWarnings("unchecked")
    V value = (V) out[0];
    return value;
  }

  /** Drops every entry whose key starts with the prefix (after a write). */
  public void invalidate(String prefix) {
    entries.keySet().removeIf(k -> k.startsWith(prefix));
  }

  public void clear() {
    entries.clear();
  }
}
