// Build-time settings for the API client. Nothing here is read from or
// written to browser storage.
//
// This used to persist app_id, app_base_url, functions_version and from_url
// in localStorage (base44_*), and read the session token from there. from_url
// was the full address of the current page, so on /reset-password?token=…
// the reset token was copied into localStorage. The keys are removed below.

const isNode = typeof window === 'undefined';

const OLD_KEYS = [
  'base44_app_id', 'base44_app_base_url', 'base44_from_url', 'base44_functions_version',
  'base44_access_token', 'token',
];

if (!isNode) {
  // A credential is never accepted from the URL: ?access_token= is stripped
  // from the address bar so it does not linger in history or a referrer.
  try {
    const params = new URLSearchParams(window.location.search);
    if (params.has('access_token') || params.has('clear_access_token')) {
      params.delete('access_token');
      params.delete('clear_access_token');
      const q = params.toString();
      window.history.replaceState({}, document.title,
        `${window.location.pathname}${q ? `?${q}` : ''}${window.location.hash}`);
    }
  } catch { /* history unavailable */ }
  for (const k of OLD_KEYS) {
    if (k === 'base44_access_token' || k === 'token') continue; // migrated by customSession first
    try { window.localStorage.removeItem(k); } catch { /* storage unavailable */ }
  }
}

export const appParams = {
  appId: import.meta.env.VITE_BASE44_APP_ID || '6a683318ec3c2cc96e77b420',
  // No token in the page: the session is an HttpOnly cookie.
  token: null,
  functionsVersion: import.meta.env.VITE_BASE44_FUNCTIONS_VERSION,
  appBaseUrl: '',
  fromUrl: isNode ? undefined : window.location.origin + window.location.pathname,
};
