// Analytics consent. Nothing measures visits until a person says yes, and
// saying no (or later withdrawing) stops it. The choice is kept in this
// browser with the version of the notice it answered and when.
import { createClient } from '@base44/sdk';
import { appParams } from '@/lib/app-params';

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

let analyticsClient = null;

function stopAnalytics() {
  if (!analyticsClient) return;
  try { analyticsClient.cleanup(); } catch { /* already stopped */ }
  analyticsClient = null;
}

/**
 * Measures only if the person agreed and this page is not sensitive; called on
 * every page change, so it also stops on the way into a sensitive page.
 */
export function startAnalyticsIfAllowed(pathname = window.location.pathname) {
  if (!analyticsAllowed() || SENSITIVE.some((re) => re.test(pathname))) {
    stopAnalytics();
    return;
  }
  if (analyticsClient) return;
  const { appId, functionsVersion } = appParams;
  analyticsClient = createClient({
    appId, functionsVersion, serverUrl: '', requiresAuth: false,
    analytics: { enabled: true },
  });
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
