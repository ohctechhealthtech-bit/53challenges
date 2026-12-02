// Shared by the auth pages (Login, Register, and any page that resumes a flow
// after sign-in, e.g. the MCP OAuth consent page). Keep the redirect
// validation in one place — it is security-sensitive and easy to drift.

// Resolve ?returnTo= to a safe same-origin path, else "/".
//
// The same-origin check alone is not enough: a value like /.//evil.com or
// /\evil.com parses same-origin but normalizes to a protocol-relative
// //evil.com when assigned to location.href — an open redirect. So require the
// resolved path to be exactly one leading slash (no "//" prefix, no backslash).
export function safeReturnTo(value) {
  const raw = value ?? new URLSearchParams(window.location.search).get("returnTo");
  if (!raw) return "/";
  try {
    const url = new URL(raw, window.location.origin);
    if (url.origin !== window.location.origin) return "/";
    // Strip app-bootstrap params: app-params.js persists these from the URL into
    // localStorage before the SDK initializes, so a crafted returnTo could
    // otherwise poison the freshly issued session — repointing the app at an
    // attacker's backend (app_base_url/app_id/functions_version) or overwriting
    // the token. Normal app-flow params (e.g. the OAuth consent ctx) are kept.
    // The full app-params.js bootstrap set (src/lib/app-params.js) — any of
    // these in a crafted returnTo would be persisted at next load.
    for (const p of ["access_token", "clear_access_token", "app_id", "app_base_url", "functions_version", "from_url"]) {
      url.searchParams.delete(p);
    }
    const path = url.pathname + url.search;
    if (!path.startsWith("/") || path.startsWith("//") || path.includes("\\")) return "/";
    return path;
  } catch {
    return "/";
  }
}

// The destination survives detours inside one visit (sign in -> verify email
// -> sign in, or create account -> verify), so the visitor still lands on the
// challenge and action they started from. Stored for this tab only and
// validated again by safeReturnTo when read.
const KEY = "c53-return-to";

export function rememberReturnTo() {
  const path = safeReturnTo();
  if (path === "/") return;
  try { sessionStorage.setItem(KEY, path); } catch { /* storage off */ }
}

export function resumeReturnTo() {
  const fromQuery = safeReturnTo();
  let stored = "/";
  try { stored = safeReturnTo(sessionStorage.getItem(KEY) || ""); sessionStorage.removeItem(KEY); } catch { /* storage off */ }
  return fromQuery !== "/" ? fromQuery : stored;
}

/** "/login?returnTo=<this page>" for sign-in links. */
export function loginHref(path = (typeof window === "undefined" ? "/" : window.location.pathname + window.location.search)) {
  const p = safeReturnTo(path);
  return p === "/" || p.startsWith("/login") ? "/login" : `/login?returnTo=${encodeURIComponent(p)}`;
}
