import { useEffect, useState } from 'react';
import { mySponsorProfile } from '@/lib/marketing';
import { useAuth } from '@/lib/AuthContext';

// Whether the signed-in account is an approved (active) sponsor, for the
// header badge and the Sponsor Portal menu item. Remembered for the tab so the
// badge does not flicker between pages. Navigation only: the portal and its
// data are checked on the server.
const KEY = 'c53:is_sponsor:';

export default function useIsSponsor() {
  const { isAuthenticated, user } = useAuth();
  const email = String(user?.email || '').toLowerCase();
  const [isSponsor, setIsSponsor] = useState(() => {
    try { return isAuthenticated && sessionStorage.getItem(KEY + email) === '1'; } catch { return false; }
  });

  useEffect(() => {
    if (!isAuthenticated || !email) { setIsSponsor(false); return; }
    let cancelled = false;
    mySponsorProfile()
      .then((r) => {
        if (cancelled) return;
        const yes = r?.profile?.status === 'active';
        setIsSponsor(yes);
        try { sessionStorage.setItem(KEY + email, yes ? '1' : '0'); } catch { /* storage unavailable */ }
      })
      .catch(() => {});
    return () => { cancelled = true; };
  }, [isAuthenticated, email]);

  return isSponsor;
}
