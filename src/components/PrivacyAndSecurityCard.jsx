import { useState } from 'react';
import { Download, LogOut, Trash2, Loader2 } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';
import { useAuth } from '@/lib/AuthContext';
import { functionErrorMessage } from '@/lib/functionErrors';

const CONFIRM = 'DELETE MY ACCOUNT';

async function call(fn, payload) {
  try {
    const res = await base44.functions.invoke(fn, { ...payload, session_token: getSessionToken() });
    if (res?.data?.error) throw new Error(res.data.error);
    return res?.data || {};
  } catch (e) {
    throw new Error(functionErrorMessage(e));
  }
}

/** Download my data, sign out everywhere, delete my account. */
export default function PrivacyAndSecurityCard() {
  const { logout } = useAuth();
  const [busy, setBusy] = useState('');
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [deleting, setDeleting] = useState(false);
  const [typed, setTyped] = useState('');

  const run = async (what, work) => {
    setBusy(what); setError(''); setMessage('');
    try { await work(); } catch (e) { setError(e.message || 'That did not work. Please try again.'); }
    finally { setBusy(''); }
  };

  const download = () => run('export', async () => {
    const data = await call('accountData', { action: 'export' });
    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = '53challenges-my-data.json';
    a.click();
    URL.revokeObjectURL(a.href);
    setMessage('Your data has been downloaded.');
  });

  const signOutEverywhere = () => run('signout', async () => {
    await call('challengeApi', { action: 'sign_out_everywhere' });
    logout();
  });

  const remove = () => run('delete', async () => {
    await call('accountData', { action: 'delete', confirm: typed.trim() });
    logout();
  });

  const btn = 'inline-flex items-center gap-2 rounded-lg border border-border px-4 py-2.5 text-sm font-medium transition hover:border-primary hover:text-primary disabled:opacity-50';

  return (
    <div className="mt-6 rounded-2xl border border-border bg-card p-6">
      <h2 className="font-heading text-lg font-bold">Privacy and security</h2>
      <p className="mt-1 text-sm text-muted-foreground">Get a copy of your data, end your sessions on other devices, or delete your account.</p>
      <div className="mt-4 flex flex-wrap gap-2">
        <button type="button" className={btn} disabled={!!busy} onClick={download}>
          {busy === 'export' ? <Loader2 className="h-4 w-4 animate-spin" /> : <Download className="h-4 w-4" />} Download my data
        </button>
        <button type="button" className={btn} disabled={!!busy} onClick={signOutEverywhere}>
          {busy === 'signout' ? <Loader2 className="h-4 w-4 animate-spin" /> : <LogOut className="h-4 w-4" />} Sign out on all devices
        </button>
        <button type="button" className={`${btn} text-destructive hover:border-destructive hover:text-destructive`} disabled={!!busy} onClick={() => setDeleting(true)}>
          <Trash2 className="h-4 w-4" /> Delete my account
        </button>
      </div>
      {deleting && (
        <div className="mt-4 rounded-xl border border-destructive/40 bg-destructive/5 p-4 text-sm">
          <p className="font-semibold">This cannot be undone.</p>
          <p className="mt-1 text-muted-foreground">
            Your sign-in, profile, votes, date of birth record and mailing-list entry are deleted, and your entries are
            withdrawn and anonymised. Tax invoices are kept because the law requires it. Type <b>{CONFIRM}</b> to confirm.
          </p>
          <input className="c53-input mt-3" value={typed} onChange={(e) => setTyped(e.target.value)} aria-label="Type the confirmation" />
          <div className="mt-3 flex gap-2">
            <button type="button" disabled={typed.trim() !== CONFIRM || !!busy} onClick={remove}
              className="inline-flex items-center gap-2 rounded-lg bg-destructive px-4 py-2.5 text-sm font-bold text-destructive-foreground disabled:opacity-50">
              {busy === 'delete' && <Loader2 className="h-4 w-4 animate-spin" />} Delete my account
            </button>
            <button type="button" className={btn} onClick={() => { setDeleting(false); setTyped(''); }}>Cancel</button>
          </div>
        </div>
      )}
      {message && <p className="mt-3 text-sm text-emerald-700">{message}</p>}
      {error && <p className="mt-3 text-sm text-destructive">{error}</p>}
    </div>
  );
}
