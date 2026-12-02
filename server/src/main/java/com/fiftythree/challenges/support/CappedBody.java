package com.fiftythree.challenges.support;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/**
 * A response body read into memory only up to a limit. BodyHandlers.ofByteArray
 * buffers the whole body before anyone can check its size, so a URL serving a
 * huge (or endless) file could exhaust the server's memory.
 */
public final class CappedBody {

  private CappedBody() {}

  /**
   * @param max bytes to keep
   * @param failIfLarger true: a larger body fails with "too large"; false: it
   *     is cut at {@code max} (enough for a header window, e.g. a video probe)
   */
  public static HttpResponse.BodyHandler<byte[]> upTo(long max, boolean failIfLarger) {
    return info -> new Subscriber(max, failIfLarger);
  }

  private static final class Subscriber implements HttpResponse.BodySubscriber<byte[]> {
    private final long max;
    private final boolean failIfLarger;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final CompletableFuture<byte[]> result = new CompletableFuture<>();
    private Flow.Subscription subscription;

    Subscriber(long max, boolean failIfLarger) {
      this.max = max;
      this.failIfLarger = failIfLarger;
    }

    @Override
    public CompletionStage<byte[]> getBody() {
      return result;
    }

    @Override
    public void onSubscribe(Flow.Subscription s) {
      subscription = s;
      s.request(1);
    }

    @Override
    public void onNext(List<ByteBuffer> items) {
      if (result.isDone()) {
        return;
      }
      for (ByteBuffer b : items) {
        int n = b.remaining();
        if (out.size() + (long) n > max) {
          if (failIfLarger) {
            result.completeExceptionally(new IllegalStateException("too large"));
          } else {
            byte[] part = new byte[(int) (max - out.size())];
            b.get(part);
            out.write(part, 0, part.length);
            result.complete(out.toByteArray());
          }
          subscription.cancel();
          return;
        }
        byte[] chunk = new byte[n];
        b.get(chunk);
        out.write(chunk, 0, n);
      }
      subscription.request(1);
    }

    @Override
    public void onError(Throwable t) {
      result.completeExceptionally(t);
    }

    @Override
    public void onComplete() {
      result.complete(out.toByteArray());
    }
  }
}
