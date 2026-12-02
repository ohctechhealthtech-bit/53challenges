// Analytics consent. Nothing measures visits until a person says yes, and
// saying no (or later withdrawing) stops it. The choice is kept in this
// browser with the version of the notice it answered and when.

export const CONSENT_VERSION = '2026-11-26';
const KEY = 'c53_consent';
const listeners = new Set();

/** Pages where nothing is measured even with consent: sign-in, accounts, payments. */
const SENSITIVE = [/^\/login/, /^\/register/, /^\/forgot/, /^\/reset/, /^\/verify/,
  /^\/auth/, /pay/i, /checkout/i, /^\/submit/, /^\/guardian/, /^\/my-/, /^\/profile/];

export function readConsent() {
  try {
    const c = JSON.parse(localStorage.getItem(KEY) || 'null');
    return c && c.version === CONSENT_VERSION ? c : null;
  } catch {
    return null;
  }
}

export function analyticsAllowed() {
  return readConsent()?.analytics === true;
}

export function onConsentChange(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

// Visit measurement ran through Base44's analytics, which this site no longer
// uses, so nothing is measured even with consent. The consent record is kept
// so a future first-party measure can honour it. The id the Base44 SDK kept
// for measurement (and sent with every request, consent or not) is removed.
function forgetAnalyticsId() {
  try { localStorage.removeItem('base44_analytics_session_id'); } catch { /* storage unavailable */ }
}

/** Called on every page change; measures nothing (see above). */
export function startAnalyticsIfAllowed(pathname = typeof window === 'undefined' ? '/' : window.location.pathname) {
  if (!analyticsAllowed() || SENSITIVE.some((re) => re.test(pathname))) {
    forgetAnalyticsId();
  }
}

export function saveConsent(analytics) {
  const record = { analytics: !!analytics, version: CONSENT_VERSION, at: new Date().toISOString() };
  try { localStorage.setItem(KEY, JSON.stringify(record)); } catch { /* private mode */ }
  listeners.forEach((fn) => fn(record));
  startAnalyticsIfAllowed();
}

/** Opens the banner again (footer "Cookie settings"). */
export function reopenConsent() {
  listeners.forEach((fn) => fn(null));
}
