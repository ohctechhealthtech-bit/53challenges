import { appParams } from '@/lib/app-params';

// The session lives in an HttpOnly cookie set by the server at sign-in, and
// page scripts never see it. This module used to keep two credentials in
// localStorage (challengeApi_session_token and base44_access_token, plus the
// Base44 SDK's copy under "token" and a profile under challengeApi_session);
// anything that could run a script on the page could read and replay them.
//
// The old functions are kept, so the ~150 call sites that pass
// `session_token: getSessionToken()` keep working: it is now always empty,
// and the server identifies the caller from the cookie.

/** Keys an older version of the site stored. Removed after migration. */
export const LEGACY_KEYS = [
  'challengeApi_session_token',
  'base44_access_token',
  'token',
  'challengeApi_session',
];

export function setSessionToken() { /* the server sets the cookie */ }
export function setAccessToken() { /* the server sets the cookie */ }
export function getSessionToken() { return ''; }
export function getAccessToken() { return ''; }

/** Removes every credential an older version stored in this browser. */
export function clearSessionToken() {
  for (const k of LEGACY_KEYS) {
    try { localStorage.removeItem(k); } catch { /* storage unavailable */ }
    try { sessionStorage.removeItem(k); } catch { /* storage unavailable */ }
  }
}

/**
 * One-time move of a session stored by an older version into the cookie, so
 * nobody is signed out by the change. The server checks the old token exactly
 * as before (signature, expiry, sign-out-everywhere, suspension) and sets the
 * cookie; the stored copies are deleted whatever the answer.
 *
 * Returns the signed-in user, or null.
 */
export async function adoptLegacySession() {
  let sessionToken = '';
  let accessToken = '';
  try {
    sessionToken = localStorage.getItem('challengeApi_session_token') || '';
    accessToken = localStorage.getItem('base44_access_token') || localStorage.getItem('token') || '';
  } catch { /* storage unavailable */ }
  if (!sessionToken && !accessToken) {
    clearSessionToken();
    return null;
  }
  let user = null;
  try {
    const res = await fetch(`/api/apps/${appParams.appId}/functions/authAdopt`, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'XMLHttpRequest' },
      body: JSON.stringify({ session_token: sessionToken, access_token: accessToken }),
    });
    const data = await res.json().catch(() => null);
    user = data?.authenticated ? data.user : null;
  } catch { /* offline: they simply sign in again */ }
  clearSessionToken();
  return user;
}
