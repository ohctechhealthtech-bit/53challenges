// Single client helper for the hostPortal backend:
// hostPortal(action, payload) → response data (throws on error).
// Every call carries the signed session_token so the backend can resolve
// the user even without a platform session.
import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/appSession';
import { functionErrorMessage } from '@/lib/functionErrors';

const GUEST_KEY = 'c53_host_guest_proof';

/**
 * A host who is not signed in proves their email with the wizard's code; the
 * server only accepts a guest email together with that verification token.
 * Kept for this browser tab only.
 */
export function setHostGuestProof(email, token) {
  try {
    if (email && token) sessionStorage.setItem(GUEST_KEY, JSON.stringify({ email, token }));
    else sessionStorage.removeItem(GUEST_KEY);
  } catch { /* storage unavailable: the host signs in instead */ }
}

function guestProof() {
  try {
    const p = JSON.parse(sessionStorage.getItem(GUEST_KEY) || 'null');
    return p?.email && p?.token ? { guest_email: p.email, guest_verification_token: p.token } : {};
  } catch {
    return {};
  }
}

export async function hostPortal(action, payload = {}) {
  let res;
  try {
    res = await base44.functions.invoke('hostPortal', {
      action,
      session_token: getSessionToken(),
      ...guestProof(),
      ...payload,
    });
  } catch (err) {
    // The SDK throws on non-2xx before we can read our own message —
    // surface the server's explanation instead of "status code 502".
    throw new Error(functionErrorMessage(err));
  }
  const data = res?.data || {};
  if (data.error) throw new Error(data.error);
  return data;
}