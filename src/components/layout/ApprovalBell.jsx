// Bell beside the account avatar: how many participant entries are waiting
// for the signed-in person to approve — admins for admin-managed challenges,
// a host for their own host-managed ones (decided on the server, see
// ModerationRouting). Rechecked every 5 minutes and on focus.
import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { Bell } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';

const EVERY_MS = 5 * 60 * 1000;

export default function ApprovalBell({ isAdmin = false }) {
  const [info, setInfo] = useState({ count: 0, link: '/dashboard?tab=approvals' });
  const [open, setOpen] = useState(false);
  const ref = useRef(null);

  useEffect(() => {
    let active = true;
    const load = () => base44.functions.invoke('moderateSubmission', { action: 'pending_count', session_token: getSessionToken() })
      .then((res) => { if (active && res?.data) setInfo((i) => ({ ...i, ...res.data })); })
      .catch(() => {});
    load();
    const id = setInterval(load, EVERY_MS);
    window.addEventListener('focus', load);
    return () => { active = false; clearInterval(id); window.removeEventListener('focus', load); };
  }, []);

  useEffect(() => {
    const close = (e) => { if (ref.current && !ref.current.contains(e.target)) setOpen(false); };
    document.addEventListener('mousedown', close);
    return () => document.removeEventListener('mousedown', close);
  }, []);

  const count = Number(info.count) || 0;
  const entryCount = (Number(info.admin_count) || 0) + (Number(info.host_count) || 0);
  const sponsorCount = Number(info.sponsor_count) || 0;
  // Everyone else only sees it when something is actually waiting on them.
  if (!isAdmin && count === 0) return null;

  const label = count === 0
    ? 'Nothing waiting for your approval'
    : `${count} ${count === 1 ? 'item' : 'items'} waiting for your approval`;

  return (
    <div className="relative" ref={ref}>
      <button
        type="button"
        onClick={() => setOpen((o) => !o)}
        aria-label={label}
        aria-expanded={open}
        className="relative grid h-10 w-10 place-items-center rounded-full border border-white/10 bg-white/5 text-foreground transition hover:bg-white/10"
      >
        <Bell className="h-5 w-5" />
        {count > 0 && (
          <span className="absolute -right-1 -top-1 grid h-5 min-w-5 place-items-center rounded-full bg-orange-600 px-1 text-[11px] font-bold text-white">
            {count > 99 ? '99+' : count}
          </span>
        )}
      </button>
      {open && (
        <div className="absolute right-0 z-50 mt-2 w-72 rounded-xl border border-border bg-card p-4 text-sm shadow-xl">
          <p className="font-semibold">{label}</p>
          {count > 0 ? (
            <div className="mt-3 space-y-2">
              {entryCount > 0 && (
                <Link to={info.link || '/dashboard?tab=approvals'} onClick={() => setOpen(false)}
                  className="flex items-center justify-between rounded-lg border border-border px-3 py-2 hover:bg-muted">
                  <span>{entryCount} {entryCount === 1 ? 'entry' : 'entries'} to approve</span>
                  <span className="text-xs font-bold text-orange-500">Review</span>
                </Link>
              )}
              {sponsorCount > 0 && (
                <Link to="/dashboard?tab=sponsors" onClick={() => setOpen(false)}
                  className="flex items-center justify-between rounded-lg border border-border px-3 py-2 hover:bg-muted">
                  <span>{sponsorCount} sponsor {sponsorCount === 1 ? 'application' : 'applications'}</span>
                  <span className="text-xs font-bold text-orange-500">Review</span>
                </Link>
              )}
              <p className="text-xs text-muted-foreground">
                We email a reminder every 12 hours while entries are waiting.
              </p>
            </div>
          ) : (
            <p className="mt-1 text-xs text-muted-foreground">You're all caught up.</p>
          )}
        </div>
      )}
    </div>
  );
}
