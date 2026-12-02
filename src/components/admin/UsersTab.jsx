// Admin user management: everyone this site knows about, one row per email.
// Search, filters, sorting and paging all run on the server over the whole
// list (see UserDirectory), so a search never stops at the page on screen.
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Search, X, Loader2, KeyRound, Ban, RotateCcw, ShieldCheck, ShieldOff, Bookmark, Trash2, ChevronLeft, ChevronRight, ArrowUpDown, MailCheck, CalendarX } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';
import { toast } from 'sonner';

const BLANK = { q: '', exact: false, role: '', status: '', verified: '', location: '', challenge: '', sort: 'joined', dir: 'desc', page: 1, page_size: 25 };
const VIEWS_KEY = 'c53:admin_user_views';

const STATUS_STYLE = {
  active: 'bg-emerald-500/15 text-emerald-400',
  pending: 'bg-amber-500/15 text-amber-400',
  suspended: 'bg-rose-500/15 text-rose-400',
};

async function call(body) {
  try {
    const res = await base44.functions.invoke('adminUsers', { ...body, session_token: getSessionToken() });
    return res.data;
  } catch (e) {
    const data = e?.response?.data ?? e?.data;
    throw new Error(data?.error || e?.message || 'Request failed');
  }
}

const fmtDate = (iso) => (iso ? new Date(iso).toLocaleDateString('en-AU', { day: 'numeric', month: 'short', year: 'numeric' }) : '—');

function loadViews() {
  try { return JSON.parse(localStorage.getItem(VIEWS_KEY) || '[]'); } catch { return []; }
}

export default function UsersTab({ currentEmail }) {
  const [params, setParams] = useState(BLANK);
  const [typed, setTyped] = useState('');
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState('');
  const [views, setViews] = useState(loadViews);
  const timer = useRef(null);

  const set = (patch) => setParams((p) => ({ ...p, page: 1, ...patch }));

  // Search as you type, a moment after typing stops.
  useEffect(() => {
    clearTimeout(timer.current);
    timer.current = setTimeout(() => setParams((p) => (p.q === typed ? p : { ...p, q: typed, page: 1 })), 300);
    return () => clearTimeout(timer.current);
  }, [typed]);

  const load = useCallback(async () => {
    setLoading(true); setError('');
    try {
      setData(await call({ action: 'search', ...params }));
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  }, [params]);

  useEffect(() => { load(); }, [load]);

  const facets = data?.facets || {};
  const filtersOn = useMemo(
    () => ['q', 'role', 'status', 'verified', 'location', 'challenge'].some((k) => params[k]) || params.exact,
    [params],
  );

  const clearAll = () => { setTyped(''); setParams(BLANK); };

  const saveView = () => {
    const name = window.prompt('Name this view (e.g. "QLD participants pending")');
    if (!name?.trim()) return;
    const next = [...views.filter((v) => v.name !== name.trim()), { name: name.trim(), params: { ...params, page: 1 } }];
    setViews(next);
    localStorage.setItem(VIEWS_KEY, JSON.stringify(next));
    toast.success('View saved');
  };
  const applyView = (v) => { setTyped(v.params.q || ''); setParams({ ...BLANK, ...v.params }); };
  const deleteView = (name) => {
    const next = views.filter((v) => v.name !== name);
    setViews(next);
    localStorage.setItem(VIEWS_KEY, JSON.stringify(next));
  };

  // Logins for everyone listed as "contact only" (adults; never anyone with a
  // child's or teen's entry). Counts first, asks, then sends in the background.
  const inviteAll = async () => {
    setBusy('invite-all');
    try {
      const preview = await call({ action: 'invite_contacts' });
      if (!preview?.count) { toast.info('Everyone listed already has a login (children are never given one).'); return; }
      if (!window.confirm(`Create logins for ${preview.count} people who don't have one, and email each a link to set their password?\n\nPeople with a child's or teen's entry, and suspended people, are left out.`)) return;
      const res = await call({ action: 'invite_contacts', confirm: true });
      toast.success(res?.message || 'Invitations are being sent');
    } catch (e) {
      toast.error(e.message);
    } finally {
      setBusy('');
    }
  };

  const act = async (key, body, success) => {
    setBusy(key);
    try {
      const res = await call(body);
      toast.success(res?.message || success);
      load();
    } catch (e) {
      toast.error(e.message);
    } finally {
      setBusy('');
    }
  };

  // Sends a short test email and shows the mail server's own answer, to find
  // out why a particular address is not receiving mail.
  const [testTo, setTestTo] = useState('');
  const [testResult, setTestResult] = useState(null);
  const testEmail = async (address) => {
    const to = String(address || '').trim();
    if (!to) return;
    setTestTo(to);
    setBusy(`test:${to}`);
    setTestResult(null);
    try {
      const res = await call({ action: 'test_email', email: to });
      setTestResult({ ok: !!res?.ok, to, message: res?.message || '' });
    } catch (e) {
      setTestResult({ ok: false, to, message: e.message });
    } finally {
      setBusy('');
    }
  };

  const sendReset = (u) => {
    const invite = !u.has_account;
    if (!window.confirm(invite
      ? `${u.email} has no login yet. Send them a link to set a password and create one?`
      : `Send a password reset link to ${u.email}?`)) return;
    act(`reset:${u.email}`, { action: 'send_reset', email: u.email }, invite ? 'Invitation sent' : 'Reset link sent');
  };
  // The entry age check uses the first date of birth given for an email; a
  // wrong one (a test with a child's date, a typo) refuses every later entry
  // as "under 16". Shows what is on record, then clears it on confirmation.
  const resetDob = async (u) => {
    const key = `dob:${u.email}`;
    setBusy(key);
    let info;
    try {
      info = await call({ action: 'date_of_birth', email: u.email });
    } catch (e) {
      toast.error(e.message);
      setBusy('');
      return;
    }
    setBusy('');
    if (!info?.on_record) {
      toast.info(`No date of birth on record for ${u.email}. Their next entry records the date they enter.`);
      return;
    }
    const shown = new Date(`${info.date_of_birth}T00:00:00`).toLocaleDateString('en-AU', { day: 'numeric', month: 'long', year: 'numeric' });
    const ok = window.confirm(
      `Date of birth on record for ${u.email}: ${shown} (age ${info.age}${info.under_16 ? ', under 16 — entries are refused' : ''}).

`
      + 'Clear it? Their next entry will record the date of birth they enter then. Only do this if you are sure the date on record is wrong.');
    if (!ok) return;
    act(key, { action: 'reset_date_of_birth', email: u.email }, 'Date of birth cleared');
  };
  const toggleSuspend = (u) => {
    if (u.status === 'suspended') {
      if (!window.confirm(`Reactivate ${u.email}? They will be able to sign in again.`)) return;
      act(`status:${u.email}`, { action: 'set_status', email: u.email, suspended: false }, 'Account reactivated');
      return;
    }
    const reason = window.prompt(`Suspend ${u.email}? They will be signed out and unable to sign in.\n\nReason (optional, internal):`, '');
    if (reason === null) return;
    act(`status:${u.email}`, { action: 'set_status', email: u.email, suspended: true, reason }, 'Account suspended');
  };
  const toggleAdmin = (u) => {
    const grant = !u.is_admin;
    if (!window.confirm(grant ? `Give ${u.email} full admin access?` : `Remove admin access from ${u.email}?`)) return;
    act(`admin:${u.email}`, { action: 'set_admin', email: u.email, admin: grant }, grant ? 'Admin access granted' : 'Admin access removed');
  };

  const users = data?.users || [];
  const total = data?.total ?? 0;
  const from = total === 0 ? 0 : (data.page - 1) * data.page_size + 1;
  const to = Math.min(total, (data?.page || 1) * (data?.page_size || 25));

  return (
    <div className="mt-6 space-y-4">
      <div>
        <h2 className="font-heading text-xl font-extrabold">Users</h2>
        <p className="mt-1 text-sm text-muted-foreground">
          Everyone this site knows about: accounts, admins, entrants, judges, sponsors and hosts. One row per email.
          Accounts that exist only on the main 53 site appear once they enter or apply here.
        </p>
      </div>

      {/* Email delivery check */}
      <div className="rounded-xl border border-border bg-card p-4">
        <form
          className="flex flex-wrap items-center gap-2"
          onSubmit={(e) => { e.preventDefault(); testEmail(testTo); }}
        >
          <MailCheck className="h-4 w-4 text-muted-foreground" />
          <span className="text-sm font-semibold">Check email delivery</span>
          <input
            className="c53-input h-9 min-w-[220px] flex-1"
            type="email"
            placeholder="any address, e.g. name+tag@gmail.com"
            value={testTo}
            onChange={(e) => setTestTo(e.target.value)}
            aria-label="Address to send a test email to"
          />
          <button type="submit" disabled={!testTo.trim() || busy.startsWith('test:')}
            className="rounded-lg bg-primary px-3 py-1.5 text-sm font-semibold text-primary-foreground disabled:opacity-50">
            {busy.startsWith('test:') ? 'Sending…' : 'Send test email'}
          </button>
        </form>
        {testResult && (
          <p className={`mt-2 rounded-lg px-3 py-2 text-sm ${testResult.ok ? 'bg-emerald-500/10 text-emerald-400' : 'bg-destructive/10 text-destructive'}`} role="status">
            {testResult.message}
          </p>
        )}
      </div>

      {/* Search + filters */}
      <div className="space-y-3 rounded-xl border border-border bg-card p-4">
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative min-w-[240px] flex-1">
            <Search className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
            <input
              className="c53-input pl-9"
              placeholder="Search name, email, user ID, organisation, phone…"
              value={typed}
              onChange={(e) => setTyped(e.target.value)}
              aria-label="Search users"
            />
          </div>
          <label className="flex items-center gap-2 text-sm text-muted-foreground">
            <input type="checkbox" checked={params.exact} onChange={(e) => set({ exact: e.target.checked })} />
            Exact email / ID
          </label>
        </div>

        <div className="grid gap-2 sm:grid-cols-3 lg:grid-cols-6">
          <select className="c53-input" value={params.role} onChange={(e) => set({ role: e.target.value })} aria-label="Role">
            <option value="">All roles</option>
            {(facets.roles || []).map((r) => <option key={r} value={r}>{r[0].toUpperCase() + r.slice(1)}</option>)}
          </select>
          <select className="c53-input" value={params.status} onChange={(e) => set({ status: e.target.value })} aria-label="Account status">
            <option value="">Any status</option>
            {(facets.statuses || []).map((s) => <option key={s} value={s}>{s[0].toUpperCase() + s.slice(1)}</option>)}
          </select>
          <select className="c53-input" value={params.verified} onChange={(e) => set({ verified: e.target.value })} aria-label="Email verified">
            <option value="">Verified or not</option>
            <option value="yes">Email verified</option>
            <option value="no">Not verified</option>
            <option value="account">Has a login</option>
            <option value="no_account">No login (contact only)</option>
          </select>
          <select className="c53-input" value={params.location} onChange={(e) => set({ location: e.target.value })} aria-label="Location">
            <option value="">All locations</option>
            {(facets.locations || []).map((l) => <option key={l} value={l}>{l}</option>)}
          </select>
          <select className="c53-input lg:col-span-2" value={params.challenge} onChange={(e) => set({ challenge: e.target.value })} aria-label="Challenge">
            <option value="">Any challenge</option>
            {(facets.challenges || []).map((c) => <option key={c.id} value={c.id}>{c.title}</option>)}
          </select>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2 text-sm">
            <ArrowUpDown className="h-4 w-4 text-muted-foreground" />
            <select className="c53-input h-9 w-auto" value={params.sort} onChange={(e) => set({ sort: e.target.value })} aria-label="Sort by">
              <option value="joined">Join date</option>
              <option value="name">Name</option>
              <option value="email">Email</option>
              <option value="last_entry">Last entry</option>
            </select>
            <button type="button" className="rounded-lg border border-border px-3 py-1.5 text-xs font-semibold hover:bg-muted"
              onClick={() => set({ dir: params.dir === 'asc' ? 'desc' : 'asc' })}>
              {params.dir === 'asc' ? 'Oldest / A–Z first' : 'Newest / Z–A first'}
            </button>
            {filtersOn && (
              <button type="button" onClick={clearAll} className="inline-flex items-center gap-1 rounded-lg px-3 py-1.5 text-xs font-semibold text-muted-foreground hover:bg-muted">
                <X className="h-3.5 w-3.5" /> Clear all
              </button>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {views.map((v) => (
              <span key={v.name} className="inline-flex items-center gap-1 rounded-full border border-border px-2.5 py-1 text-xs">
                <button type="button" onClick={() => applyView(v)} className="font-semibold hover:text-primary">{v.name}</button>
                <button type="button" onClick={() => deleteView(v.name)} aria-label={`Delete view ${v.name}`} className="text-muted-foreground hover:text-destructive">
                  <Trash2 className="h-3 w-3" />
                </button>
              </span>
            ))}
            <button type="button" onClick={inviteAll} disabled={busy === 'invite-all'} className="inline-flex items-center gap-1 rounded-lg border border-border px-3 py-1.5 text-xs font-semibold hover:bg-muted disabled:opacity-60">
              {busy === 'invite-all' ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <MailCheck className="h-3.5 w-3.5" />} Create logins for contacts
            </button>
            <button type="button" onClick={saveView} className="inline-flex items-center gap-1 rounded-lg border border-border px-3 py-1.5 text-xs font-semibold hover:bg-muted">
              <Bookmark className="h-3.5 w-3.5" /> Save view
            </button>
          </div>
        </div>
      </div>

      {/* Results */}
      <div className="flex items-center justify-between text-sm text-muted-foreground">
        <span>
          {loading ? 'Searching…' : `Showing ${from}–${to} of ${total} ${total === 1 ? 'person' : 'people'}`}
          {!loading && data?.all_total != null && total !== data.all_total ? ` (${data.all_total} in total)` : ''}
        </span>
        {loading && <Loader2 className="h-4 w-4 animate-spin" />}
      </div>

      {error ? (
        <p className="rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-border">
          <table className="w-full min-w-[900px] text-sm">
            <thead className="bg-muted/50 text-left text-xs uppercase tracking-wide text-muted-foreground">
              <tr>
                <th className="px-4 py-3">Person</th>
                <th className="px-4 py-3">Roles</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3">Location</th>
                <th className="px-4 py-3">Challenges</th>
                <th className="px-4 py-3">Joined</th>
                <th className="px-4 py-3">Last entry</th>
                <th className="px-4 py-3 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {users.map((u) => {
                const me = u.email === String(currentEmail || '').toLowerCase();
                return (
                  <tr key={u.email} className="align-top">
                    <td className="px-4 py-3">
                      <p className="font-semibold text-foreground">{u.name || '—'}</p>
                      <p className="text-xs text-muted-foreground">{u.email}</p>
                      {u.id && <p className="text-[11px] text-muted-foreground/80">ID {u.id}</p>}
                      {u.organisation && <p className="text-[11px] text-muted-foreground">{u.organisation}</p>}
                      {u.phone && <p className="text-[11px] text-muted-foreground">{u.phone}</p>}
                    </td>
                    <td className="px-4 py-3">
                      <div className="flex flex-wrap gap-1">
                        {(u.roles.length ? u.roles : ['—']).map((r) => (
                          <span key={r} className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${r === 'admin' ? 'bg-primary/20 text-primary' : 'bg-muted text-muted-foreground'}`}>{r}</span>
                        ))}
                      </div>
                    </td>
                    <td className="px-4 py-3">
                      <span className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${STATUS_STYLE[u.status] || ''}`}>{u.status}</span>
                      <p className="mt-1 text-[11px] text-muted-foreground">{u.has_account ? (u.verified ? 'Email verified' : 'Email not verified') : 'No login yet (contact only)'}</p>
                    </td>
                    <td className="px-4 py-3 text-muted-foreground">{u.locations.join(', ') || '—'}</td>
                    <td className="px-4 py-3 text-muted-foreground">
                      {u.challenges.length === 0 ? '—' : (
                        <span title={u.challenges.map((c) => c.title).join('\n')}>
                          {u.challenges[0].title}{u.challenges.length > 1 ? ` +${u.challenges.length - 1}` : ''}
                          <span className="block text-[11px]">{u.entry_count} {u.entry_count === 1 ? 'entry' : 'entries'}</span>
                        </span>
                      )}
                    </td>
                    <td className="px-4 py-3 text-muted-foreground">{fmtDate(u.joined)}</td>
                    <td className="px-4 py-3 text-muted-foreground">{fmtDate(u.last_entry)}</td>
                    <td className="px-4 py-3">
                      <div className="flex justify-end gap-1">
                        <IconButton label="Send test email" busy={busy === `test:${u.email}`} onClick={() => testEmail(u.email)} icon={MailCheck} />
                        <IconButton label={u.has_account ? 'Send password reset link' : 'Invite to create a login'} busy={busy === `reset:${u.email}`} onClick={() => sendReset(u)} icon={KeyRound} />
                        <IconButton label="Check or reset date of birth" busy={busy === `dob:${u.email}`} onClick={() => resetDob(u)} icon={CalendarX} />
                        {!me && (
                          <IconButton
                            label={u.status === 'suspended' ? 'Reactivate' : 'Suspend'}
                            busy={busy === `status:${u.email}`}
                            onClick={() => toggleSuspend(u)}
                            icon={u.status === 'suspended' ? RotateCcw : Ban}
                            danger={u.status !== 'suspended'}
                          />
                        )}
                        {!me && (
                          <IconButton
                            label={u.is_admin ? 'Remove admin access' : 'Make admin'}
                            busy={busy === `admin:${u.email}`}
                            onClick={() => toggleAdmin(u)}
                            icon={u.is_admin ? ShieldOff : ShieldCheck}
                          />
                        )}
                      </div>
                    </td>
                  </tr>
                );
              })}
              {!loading && users.length === 0 && (
                <tr><td colSpan={8} className="px-4 py-10 text-center text-muted-foreground">No one matches. Try fewer filters, or Clear all.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {data && data.pages > 1 && (
        <div className="flex flex-wrap items-center justify-between gap-2">
          <select className="c53-input h-9 w-auto text-sm" value={params.page_size} onChange={(e) => set({ page_size: Number(e.target.value) })} aria-label="Rows per page">
            {[25, 50, 100].map((n) => <option key={n} value={n}>{n} per page</option>)}
          </select>
          <div className="flex items-center gap-1">
            <button type="button" disabled={data.page <= 1} onClick={() => setParams((p) => ({ ...p, page: data.page - 1 }))}
              className="rounded-lg border border-border p-2 disabled:opacity-40" aria-label="Previous page">
              <ChevronLeft className="h-4 w-4" />
            </button>
            <span className="px-3 text-sm">Page {data.page} of {data.pages}</span>
            <button type="button" disabled={data.page >= data.pages} onClick={() => setParams((p) => ({ ...p, page: data.page + 1 }))}
              className="rounded-lg border border-border p-2 disabled:opacity-40" aria-label="Next page">
              <ChevronRight className="h-4 w-4" />
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

function IconButton({ label, onClick, icon: Icon, busy, danger }) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={busy}
      title={label}
      aria-label={label}
      className={`grid h-8 w-8 place-items-center rounded-lg border border-border transition hover:bg-muted disabled:opacity-50 ${danger ? 'hover:text-destructive' : 'hover:text-primary'}`}
    >
      {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Icon className="h-4 w-4" />}
    </button>
  );
}
