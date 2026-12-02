package com.fiftythree.challenges.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The session cookie: the only place a signed-in browser keeps its session.
 *
 * <pre>
 *   c53_session=&lt;JWT&gt;; Path=&lt;one of ours&gt;; HttpOnly; Secure; SameSite=Strict; Max-Age=&lt;ttl&gt;
 * </pre>
 *
 * <p>Set once per path this server answers:
 * {@code /api/apps/<appId>/functions} and {@code /api/apps/<appId>/entities}.
 * Other {@code /api/} paths (uploads, AI) are still proxied by nginx to Base44,
 * and a cookie scoped to these paths is never sent there.
 *
 * <ul>
 *   <li>HttpOnly: page scripts (and so any injected script) cannot read it.
 *   <li>Secure: never sent over plain http.
 *   <li>SameSite=Strict: other sites cannot make the browser send it.
 *   <li>Path: sent only with calls this server answers (see above).
 *   <li>No Domain: each site (the main domain, each challenge subdomain)
 *       holds its own session, as localStorage did before.
 * </ul>
 *
 * <p>Cookies are sent automatically, so a write made with one must come from
 * this site: {@link #sameOrigin} checks the Origin (or Referer) header, the
 * standard defence against cross-site request forgery alongside SameSite.
 */
@Component
public class SessionCookies {

  public static final String NAME = "c53_session";

  private final JwtService jwt;
  private final boolean secure;
  private final String appId;

  public SessionCookies(JwtService jwt,
      @Value("${app.session.cookie-secure:true}") boolean secure,
      @Value("${app.base44.app-id:}") String appId) {
    this.jwt = jwt;
    this.secure = secure;
    this.appId = appId == null ? "" : appId.trim();
  }

  /** The paths the cookie is set on: only routes this server answers. */
  java.util.List<String> paths() {
    String id = appId;
    if (id.isEmpty()) {
      // Taken from the request when the app id is not configured.
      HttpServletRequest req = currentRequest();
      String uri = req == null ? "" : req.getRequestURI();
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("^/api/apps/([^/]+)/").matcher(uri);
      id = m.find() ? m.group(1) : "";
    }
    if (id.isEmpty() || !id.matches("[A-Za-z0-9_-]{1,64}")) {
      return java.util.List.of("/api/apps");
    }
    return java.util.List.of("/api/apps/" + id + "/functions", "/api/apps/" + id + "/entities");
  }

  /** Signs the person in: a new session token, set as the cookie on this response. */
  public String issue(String email, String name, String uid) {
    String token = jwt.issue(email, name, uid);
    write(token, Duration.ofSeconds(jwt.ttlSeconds()));
    return token;
  }

  /** Rotation: a fresh token for the same session, keeping its sign-in time. */
  public void reissue(String email, String name, String uid, long authTime) {
    String token = jwt.issue(email, name, uid, authTime);
    write(token, Duration.ofSeconds(jwt.ttlSeconds()));
  }

  /** Signs the browser out (the cookie is removed). */
  public void clear() {
    write("", Duration.ZERO);
  }

  private void write(String value, Duration maxAge) {
    HttpServletResponse res = currentResponse();
    if (res == null) {
      return;
    }
    for (String path : paths()) {
      ResponseCookie cookie = ResponseCookie.from(NAME, value)
          .httpOnly(true)
          .secure(secure)
          .sameSite("Strict")
          .path(path)
          .maxAge(maxAge)
          .build();
      res.addHeader("Set-Cookie", cookie.toString());
    }
    // A response that sets a session must never be cached by a proxy.
    res.setHeader("Cache-Control", "no-store");
  }

  /** The session cookie's value, or null. */
  public static String read(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return null;
    }
    for (Cookie c : cookies) {
      if (NAME.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
        return c.getValue();
      }
    }
    return null;
  }

  /**
   * Whether a state-changing request comes from this site. Reads (GET, HEAD,
   * OPTIONS) always pass. A write passes when its Origin, or failing that its
   * Referer, names the host the request was made to; a write with neither is
   * refused, since every browser sends Origin on a cross-site write.
   */
  public static boolean sameOrigin(HttpServletRequest request) {
    String method = request.getMethod() == null ? "" : request.getMethod().toUpperCase(Locale.ROOT);
    if (method.equals("GET") || method.equals("HEAD") || method.equals("OPTIONS")) {
      return true;
    }
    String host = requestHost(request);
    if (host.isEmpty()) {
      return false;
    }
    String origin = request.getHeader("Origin");
    if (origin != null && !origin.isBlank() && !"null".equals(origin)) {
      return host.equals(hostOf(origin));
    }
    String referer = request.getHeader("Referer");
    if (referer != null && !referer.isBlank()) {
      return host.equals(hostOf(referer));
    }
    return false;
  }

  /** The host the browser addressed: X-Forwarded-Host from nginx, else Host. */
  static String requestHost(HttpServletRequest request) {
    String fwd = request.getHeader("X-Forwarded-Host");
    String h = fwd != null && !fwd.isBlank() ? fwd.split(",")[0] : request.getHeader("Host");
    if (h == null) {
      return "";
    }
    h = h.trim().toLowerCase(Locale.ROOT);
    int colon = h.lastIndexOf(':');
    return colon > 0 && h.indexOf(']') < colon ? h.substring(0, colon) : h;
  }

  static String hostOf(String url) {
    try {
      String host = URI.create(url.trim()).getHost();
      return host == null ? "" : host.toLowerCase(Locale.ROOT);
    } catch (Exception e) {
      return "";
    }
  }

  private static HttpServletRequest currentRequest() {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a) {
      return a.getRequest();
    }
    return null;
  }

  private static HttpServletResponse currentResponse() {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a) {
      return a.getResponse();
    }
    return null;
  }
}
