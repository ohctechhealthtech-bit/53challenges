import { useEffect, useState } from 'react';
import { hostRequests } from '@/lib/hostRequestsClient';
import { hostPortal } from '@/lib/hostPortalClient';
import { useAuth } from '@/lib/AuthContext';

// Statuses that mean the application is over and the answer was no.
const DECIDED_AGAINST = new Set(['declined', 'rejected']);

// The last answer per account, kept for the tab. Every page used to start
// from "not a host" and ask again, so the header badge read USER until the
// answer came back — and stayed USER whenever a check failed — while other
// pages said HOST.
const KEY = 'c53:is_host:';
const remembered = new Map();

function readRemembered(email) {
  if (!email) return false;
  if (remembered.has(email)) return remembered.get(email);
  try {
    const v = sessionStorage.getItem(KEY + email);
    if (v != null) {
      remembered.set(email, v === '1');
      return v === '1';
    }
  } catch { /* storage unavailable */ }
  return false;
}

function remember(email, value) {
  if (!email) return;
  remembered.set(email, value);
  try { sessionStorage.setItem(KEY + email, value ? '1' : '0'); } catch { /* storage unavailable */ }
}

/**
 * True when the signed-in account is a host: either they have a challenge
 * request still in play, or they already have a host workspace from applying
 * to host one. A declined or rejected request does not count.
 *
 * This is navigation, not permission — every host screen is enforced server
 * side. It should still tell the truth, and tell it the same way on every page.
 */
export default function useIsHost() {
  const { isAuthenticated, user } = useAuth();
  const email = String(user?.email || '').toLowerCase();
  const [isHost, setIsHost] = useState(() => (isAuthenticated ? readRemembered(email) : false));

  useEffect(() => {
    if (!isAuthenticated) { setIsHost(false); return; }
    setIsHost(readRemembered(email));
    let cancelled = false;
    Promise.all([
      hostRequests('my_requests').catch(() => null),
      hostPortal('get_organisation').catch(() => null),
    ]).then(([reqs, org]) => {
      if (cancelled) return;
      // Both checks failed: no answer, so keep the last known one rather
      // than demoting a host to USER because a request timed out.
      if (reqs == null && org == null) return;
      // A request that was declined or rejected is not a host. This counted
      // any request at all, so someone whose application was turned down kept
      // the host navigation — pointing at screens the server then refuses.
      // The UI should agree with the answer they were given.
      const live = (reqs?.requests || [])
        .filter((r) => !DECIDED_AGAINST.has(String(r?.status || '').toLowerCase()));
      const next = live.length > 0 || !!org?.has_organisation;
      remember(email, next);
      setIsHost(next);
    });
    return () => { cancelled = true; };
  }, [isAuthenticated, email]);

  return isHost;
}
