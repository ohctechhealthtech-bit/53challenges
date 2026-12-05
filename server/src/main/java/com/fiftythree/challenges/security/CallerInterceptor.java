package com.fiftythree.challenges.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Resolves the signed-in caller before the controller runs.
 *
 * <p>Interceptors run outside the controller's {@code @Transactional} proxy,
 * so the revocation, suspension and user lookups happen in their own short
 * transactions. A failure there is caught and logged by {@link CallerResolver}
 * and can no longer mark the controller's transaction rollback-only — which is
 * what turned intermittent lookup faults into HTTP 500s on the entity API.
 * The result is memoised on the request, so the controller's own calls are
 * free.
 */
@Component
public class CallerInterceptor implements HandlerInterceptor {

  private final CallerResolver caller;

  public CallerInterceptor(CallerResolver caller) {
    this.caller = caller;
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
    try {
      caller.identity();
    } catch (RuntimeException ignored) {
      // Never block a request here; the controller resolves again if needed.
    }
    return true;
  }
}
