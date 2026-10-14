package com.fiftythree.challenges.plesk;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Plesk operations that need a shell on the server.
 *
 * <p>Plesk subscriptions run with {@code /bin/false} as their shell, which is
 * correct and should stay that way. A handful of operations — writing an nginx
 * include, installing a certificate — have no REST equivalent and can only be
 * done by running a command. The pattern is therefore: enable {@code /bin/bash}
 * on the subscription, do the work, and <b>always</b> put {@code /bin/false}
 * back.
 *
 * <p>{@link #withShell} exists so that restore cannot be forgotten. It is the
 * only way to run one of these, and the restore is in a finally block: a
 * subscription left with a live shell because an exception took an early return
 * is precisely the failure this class is shaped to prevent.
 */
@Service
public class PleskShellOps {

  private static final Logger log = LoggerFactory.getLogger(PleskShellOps.class);

  /** Base44's app id for the endpoint the proxy health check fetches. */
  private static final String PROXY_HEALTH_APP_ID = "6a683318ec3c2cc96e77b420";

  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(10))
      .followRedirects(HttpClient.Redirect.NEVER)
      .build();

  private final PleskClient plesk;
  private final PrivateFileStore files;
  private final String apiProxyTarget;
  private final String apiFallbackTarget;

  public PleskShellOps(
      PleskClient plesk,
      PrivateFileStore files,
      @Value("${app.plesk.api-proxy-target:http://127.0.0.1:8081}") String apiProxyTarget,
      @Value("${app.plesk.api-fallback-target:https://base44.app}") String apiFallbackTarget) {
    this.plesk = plesk;
    this.files = files;
    this.apiProxyTarget = apiProxyTarget == null || apiProxyTarget.isBlank()
        ? "http://127.0.0.1:8081"
        : apiProxyTarget.trim();
    this.apiFallbackTarget = apiFallbackTarget == null || apiFallbackTarget.isBlank()
        ? "https://base44.app"
        : apiFallbackTarget.trim();
  }

  /** The outcome of a shell-backed operation. */
  public record ShellResult(boolean success, String method, String error, String output) {

    static ShellResult failed(String error) {
      return new ShellResult(false, "failed", error, "");
    }
  }

  /**
   * Runs {@code work} with a shell enabled on the base subscription, and
   * restores {@code /bin/false} afterwards whatever happens.
   */
  private ShellResult withShell(Supplier<ShellResult> work) {
    PleskClient.CliResult enabled = plesk.cli("subscription",
        List.of("--update", plesk.baseDomain(), "-shell", "/bin/bash"));
    if (!enabled.ok()) {
      return ShellResult.failed("Could not enable shell access: " + enabled.error());
    }
    try {
      return work.get();
    } finally {
      PleskClient.CliResult restored = plesk.cli("subscription",
          List.of("--update", plesk.baseDomain(), "-shell", "/bin/false"));
      if (!restored.ok()) {
        // Loud, because the subscription is now sitting with a usable shell
        // and no further code will notice.
        log.error("FAILED TO RESTORE /bin/false on {} — the subscription still has "
            + "shell access and needs manual attention: {}",
            plesk.baseDomain(), restored.error());
      }
    }
  }

  /** Runs a command on a domain via the exec API, with the output it produced. */
  private ShellResult exec(String domainId, String command, String marker, String method) {
    PleskClient.Result result = plesk.post("/domains/" + domainId + "/exec",
        Map.of("command", List.of("bash", "-c", command)));
    if (!result.ok()) {
      return ShellResult.failed(result.error());
    }
    JsonNode data = result.data();
    String stdout = data == null ? "" : data.path("stdout").asText("").trim();
    if (marker != null && !stdout.contains(marker)) {
      return new ShellResult(false, "failed",
          stdout.isEmpty() ? "The command produced no output" : stdout, stdout);
    }
    return new ShellResult(true, method, null, stdout);
  }

  // ------------------------------------------------------- reverse proxy



  /**
   * The host name nginx must present to the fallback upstream.
   *
   * <p>Derived from the configured target rather than written alongside it:
   * these were a hardcoded {@code base44.app} while the target was
   * configurable, so pointing the fallback elsewhere produced a vhost that
   * connected to the new host and then asked it for base44.app — wrong Host
   * header, wrong SNI, and a TLS or routing failure at the far end.
   */
  private String fallbackHost() {
    try {
      String host = java.net.URI.create(apiFallbackTarget).getHost();
      return host == null || host.isBlank() ? "base44.app" : host;
    } catch (Exception e) {
      return "base44.app";
    }
  }
  /**
   * The nginx directives a challenge subdomain needs.
   *
   * <p>Mirrors the apex: this app serves what it has ported, and everything
   * else still reaches Base44. Sending all of {@code /api/} here would break
   * the SDK's platform calls — {@code /api/apps/public/...} and
   * {@code /api/apps/auth/...} have no route in this application and would
   * 404.
   *
   * <p>Exactly one {@code location /api/} block, deliberately. Two in the same
   * server context is an nginx configuration error, and the reconfigure that
   * follows a provision fails outright rather than degrading.
   *
   * <p>The app id is a wildcard rather than pinned, so a subdomain provisioned
   * before the app id changes does not silently stop working.
   */
  String proxyDirectives() {
    return """
        location ~ ^/api/apps/[^/]+/(functions|entities)/ {
            proxy_pass %s;
            proxy_set_header Host $host;
            proxy_set_header X-Real-IP $remote_addr;
            proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
            proxy_set_header X-Forwarded-Proto $scheme;
            proxy_http_version 1.1;
            proxy_redirect off;
            proxy_read_timeout 90s;
        }

        location /api/ {
            proxy_pass %s;
            proxy_set_header Host %s;
            proxy_ssl_server_name on;
            proxy_ssl_name %s;
            proxy_ssl_protocols TLSv1.2 TLSv1.3;
            proxy_http_version 1.1;
            proxy_redirect off;
            proxy_read_timeout 60s;
        }
        """.formatted(apiProxyTarget, apiFallbackTarget,
        fallbackHost(), fallbackHost());
  }
  /**
   * Writes the {@code /api/} reverse-proxy include for a subdomain.
   *
   * <p><b>The proxy target has changed from the original.</b> It pointed at
   * {@code https://base44.app}, which was right before this migration and is
   * wrong now: a subdomain configured that way sends its API traffic straight
   * past this application, so none of the ported functions serve it and the
   * subdomain behaves differently from the apex. It now points at
   * {@code app.plesk.api-proxy-target}, defaulting to the local app, which is
   * where the apex already sends {@code /api/}.
   *
   * <p>A failed write is not a failed provision. The subscription's system
   * user often lacks write access to the vhost conf directory, in which case
   * a root-level Plesk task applies the directives instead — so
   * {@link #checkProxyHealth} is the source of truth, not this.
   */
  public ShellResult setupReverseProxy(String fullDomain) {
    if (!plesk.isConfigured()) {
      return ShellResult.failed(plesk.missingConfiguration());
    }
    if (!files.isConfigured()) {
      return ShellResult.failed("Private file storage is not configured. Set PRIVATE_FILES_DIR.");
    }
    // Through the CLI gateway, which runs as Plesk and regenerates the vhost
    // itself. This used to write vhost_nginx.conf through a per-domain "exec"
    // REST call that Plesk does not have, so it never succeeded.
    String path = null;
    try {
      path = files.write("nginx-" + fullDomain.replace('.', '-'), proxyDirectives());
      List<String> params = List.of("--update-web-server-settings", fullDomain,
          "-additional-nginx-settings-file", path);
      PleskClient.CliResult result = plesk.cli("site", params);
      if (!result.ok()) {
        PleskClient.CliResult viaDomain = plesk.cli("domain", params);
        if (!viaDomain.ok()) {
          return ShellResult.failed("Plesk could not apply the nginx directives: "
              + firstNonBlank(result.error(), viaDomain.error()));
        }
      }
      return new ShellResult(true, "vhost-nginx", null, "");
    } catch (PrivateFileStore.StorageException e) {
      return ShellResult.failed(e.getMessage());
    } finally {
      deleteQuietly(path);
    }
  }

  // ---------------------------------------------------------- git deploy

  /**
   * Clones a repository into a domain's document root.
   *
   * <p><b>The URL is validated and quoted before it reaches a shell.</b> The
   * original interpolated it straight into a {@code bash -c} string, and
   * {@code createChallengeSubdomain} passed it through unvalidated — so a
   * semicolon in that form field ran as a command on the server. Admin-only,
   * but that turns one compromised admin account into a compromised host.
   *
   * <p>A failure here is reported, not thrown: the subdomain exists either way
   * and the host can deploy by SFTP.
   */
  public ShellResult cloneGit(String gitUrl, String documentRoot, String domainId) {
    if (!plesk.isConfigured()) {
      return ShellResult.failed(plesk.missingConfiguration());
    }
    SubdomainValidation.Result validation = SubdomainValidation.validateGitUrl(gitUrl);
    if (!validation.valid()) {
      return ShellResult.failed(validation.error());
    }
    if (documentRoot == null || documentRoot.isBlank()) {
      // Guarded explicitly: the command below removes the directory contents,
      // and an empty root would make that "rm -rf /*".
      return ShellResult.failed("Could not determine the document root for this domain");
    }
    if (domainId == null || domainId.isBlank()) {
      return ShellResult.failed("Could not find the Plesk domain ID for this domain");
    }

    String url = shellQuote(validation.normalized());
    String root = shellQuote(documentRoot);
    String command = "rm -rf " + root + "/* " + root + "/.[!.]* 2>/dev/null; "
        + "cd " + root + " && git clone --depth 1 " + url + " . && echo CLONED";

    return withShell(() -> {
      ShellResult cloned = exec(domainId, command, "CLONED", "exec");
      return cloned.success() ? cloned : ShellResult.failed(
          "Git clone failed: " + cloned.error()
              + ". Please deploy the repository manually via SFTP or Plesk File Manager.");
    });
  }

  // ------------------------------------------------------------- ssl

  /**
   * Installs a certificate on a domain.
   *
   * <p>Accepts a separate key, or one PEM containing both — several
   * authorities issue them that way and people upload the same file twice.
   * Both are base64-encoded on the way to the server so the PEM survives shell
   * quoting, and the temporary files are removed whether the install worked or
   * not: a private key left in {@code /tmp} is readable by anything on the box.
   */
  public ShellResult installCertificate(
      String fullDomain, String certificate, String privateKey, String domainId) {

    if (!plesk.isConfigured()) {
      return ShellResult.failed(plesk.missingConfiguration());
    }

    String cert = certificate == null ? "" : certificate;
    String key = privateKey == null ? "" : privateKey;
    if (!PRIVATE_KEY_BLOCK.matcher(key).find()) {
      Matcher embedded = PRIVATE_KEY_BLOCK.matcher(cert);
      key = embedded.find() ? embedded.group() : "";
    }
    List<String> blocks = new ArrayList<>();
    Matcher certBlocks = CERTIFICATE_BLOCK.matcher(cert);
    while (certBlocks.find()) {
      blocks.add(certBlocks.group());
    }
    if (blocks.isEmpty() || key.isBlank()) {
      return ShellResult.failed(
          "SSL certificate or private key not found. Please provide both the "
              + "certificate (.pem/.crt) and the private key (.key), or a single "
              + "PEM file containing both.");
    }
    if (!files.isConfigured()) {
      return ShellResult.failed("Private file storage is not configured. Set PRIVATE_FILES_DIR.");
    }

    // Plesk's certificate tool wants the leaf, the key and the chain as files
    // on this server. They go to private storage (owner-only) for the length
    // of the call and are removed whatever happens. This used to run a shell
    // through a per-domain "exec" REST call that Plesk does not have, so no
    // certificate was ever installed.
    String name = "ssl-" + fullDomain.replace('.', '-');
    String certPath = null;
    String keyPath = null;
    String chainPath = null;
    try {
      certPath = files.write("plesk-cert", blocks.get(0) + System.lineSeparator());
      keyPath = files.write("plesk-key", key.trim() + System.lineSeparator());
      if (blocks.size() > 1) {
        chainPath = files.write("plesk-chain",
            String.join(System.lineSeparator(), blocks.subList(1, blocks.size()))
                + System.lineSeparator());
      }

      String stored = storeCertificate(name, fullDomain, certPath, keyPath, chainPath);
      if (stored != null) {
        // A subdomain may have no repository of its own; the parent's serves.
        String base = plesk.baseDomain();
        if (base == null || base.equals(fullDomain)
            || storeCertificate(name, base, certPath, keyPath, chainPath) != null) {
          return ShellResult.failed("Plesk could not store the certificate: " + stored);
        }
      }

      String assigned = assignCertificate(fullDomain, name);
      if (assigned != null) {
        return ShellResult.failed("Certificate stored in Plesk as " + name
            + " but could not be assigned to " + fullDomain + ": " + assigned);
      }
      return new ShellResult(true, "certificate", null, name);
    } catch (PrivateFileStore.StorageException e) {
      return ShellResult.failed(e.getMessage());
    } finally {
      deleteQuietly(certPath);
      deleteQuietly(keyPath);
      deleteQuietly(chainPath);
    }
  }

  /** Adds or replaces a certificate in one domain's repository; null on success. */
  private String storeCertificate(
      String name, String repository, String certPath, String keyPath, String chainPath) {
    List<String> paths = new ArrayList<>(List.of(
        "-domain", repository, "-cert-file", certPath, "-key-file", keyPath));
    if (chainPath != null) {
      paths.add("-cacert-file");
      paths.add(chainPath);
    }
    List<String> create = new ArrayList<>(List.of("--create", name));
    create.addAll(paths);
    PleskClient.CliResult created = plesk.cli("certificate", create);
    if (created.ok()) {
      return null;
    }
    String error = created.error() == null ? "" : created.error();
    if (!error.toLowerCase().contains("exist")) {
      return error;
    }
    // A retry, or a renewal: replace what is there under the same name.
    List<String> update = new ArrayList<>(List.of("--update", name));
    update.addAll(paths);
    PleskClient.CliResult updated = plesk.cli("certificate", update);
    return updated.ok() ? null : updated.error();
  }

  /** Turns SSL on for a site and points it at a certificate; null on success. */
  private String assignCertificate(String fullDomain, String name) {
    // Older Plesk needs SSL support switched on first; newer ones ignore it,
    // and some reject the option outright, so its outcome is not checked.
    plesk.cli("site", List.of("--update", fullDomain, "-ssl", "true"));
    PleskClient.CliResult site = plesk.cli("site",
        List.of("--update", fullDomain, "-certificate-name", name));
    if (site.ok()) {
      return null;
    }
    String base = plesk.baseDomain();
    if (base != null && fullDomain.endsWith("." + base)) {
      String slug = fullDomain.substring(0, fullDomain.length() - base.length() - 1);
      PleskClient.CliResult sub = plesk.cli("subdomain",
          List.of("--update", slug, "-domain", base, "-certificate-name", name));
      if (sub.ok()) {
        return null;
      }
    }
    return site.error();
  }

  private static void deleteQuietly(String path) {
    if (path == null) {
      return;
    }
    try {
      java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(path));
    } catch (Exception e) {
      log.error("Could not remove temporary file {}: {}", path, e.toString());
    }
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return "unknown error";
  }

  private static final Pattern CERTIFICATE_BLOCK = Pattern.compile(
      "-----BEGIN CERTIFICATE-----[\\s\\S]*?-----END CERTIFICATE-----");

  private static final Pattern PRIVATE_KEY_BLOCK = Pattern.compile(
      "-----BEGIN (?:RSA )?PRIVATE KEY-----[\\s\\S]*?-----END (?:RSA )?PRIVATE KEY-----");

  /**
   * Wraps a value in single quotes for bash, escaping any it contains.
   *
   * <p>Inside single quotes bash treats everything literally, so the only
   * character needing care is the quote itself — closed, escaped, reopened.
   */
  private static String shellQuote(String value) {
    return "'" + value.replace("'", "'\\''") + "'";
  }

  /** Whether the domain's {@code /api/} proxy is actually serving. */
  public ProxyHealth checkProxyHealth(String fullDomain) {
    String url = "https://" + fullDomain
        + "/api/apps/public/prod/public-settings/by-id/" + PROXY_HEALTH_APP_ID;
    try {
      HttpRequest request = HttpRequest.newBuilder(URI.create(url))
          .timeout(Duration.ofSeconds(15))
          .header("Accept", "application/json")
          .GET()
          .build();
      HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

      // A 200 is not enough. A misconfigured proxy happily serves the SPA's
      // index.html with a 200, and treating that as healthy would report a
      // broken subdomain as working.
      boolean json = response.headers().firstValue("content-type")
          .map(type -> type.contains("application/json"))
          .orElse(false);
      return new ProxyHealth(response.statusCode() == 200 && json, response.statusCode());
    } catch (Exception e) {
      return new ProxyHealth(false, 0);
    }
  }

  /** Whether the proxy answered, and with what. */
  public record ProxyHealth(boolean healthy, int statusCode) {}
}
