import { useEffect, useState } from 'react';
import { Loader2, RefreshCw } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { readinessApi } from '@/lib/readinessApi';
import { Bar, Panel, Pct, StatusBadge } from './ReadinessBits';
import PlatformRegister from './PlatformRegister';

const VIEWS = [['challenges', 'Upcoming challenges'], ['shared', 'Shared problems'], ['tasks', 'Tasks & notices'],
  ['platform', 'Platform register'], ['settings', 'Weights & runs']];

/**
 * Admin → Readiness: every upcoming or live challenge's readiness, the
 * problems several of them share, open tasks and critical notices, the
 * platform-level register they inherit, and the category weights.
 */
export default function ReadinessDashboardTab({ onOpenChallenge }) {
  const [view, setView] = useState('challenges');
  const [filters, setFilters] = useState({ status: '', attribute: '', blocked_only: false, opens_within_days: '', search: '' });
  const [data, setData] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const load = async () => {
    setBusy(true);
    setError('');
    try {
      setData(await readinessApi.dashboard({ ...filters, opens_within_days: Number(filters.opens_within_days) || 0 }));
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };
  useEffect(() => { load(); }, [filters.status, filters.attribute, filters.blocked_only, filters.opens_within_days]);

  const rows = data?.challenges || [];
  return (
    <div className="mt-4 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 className="font-heading text-lg font-bold">Pre-competition readiness</h2>
          <p className="text-xs text-muted-foreground">Rules {data?.rules_version || ''} · statuses decided on the server · forecasts are labelled as forecasts.</p>
        </div>
        <Button variant="outline" size="sm" onClick={load} disabled={busy}>{busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <RefreshCw className="h-4 w-4" />} Refresh</Button>
      </div>
      <div className="flex flex-wrap gap-1 rounded-xl border border-border bg-card p-1">
        {VIEWS.map(([k, l]) => (
          <button key={k} type="button" onClick={() => setView(k)}
            className={`rounded-lg px-3 py-1.5 text-sm font-semibold ${view === k ? 'bg-primary text-primary-foreground' : 'text-muted-foreground hover:bg-muted'}`}>
            {l}{k === 'shared' && data?.shared_problems?.length ? ` (${data.shared_problems.length})` : ''}
          </button>
        ))}
      </div>
      {error && <p className="rounded-lg bg-red-500/10 p-2 text-sm text-red-700">{error}</p>}

      {view === 'challenges' && (
        <>
          <div className="grid gap-2 sm:grid-cols-5">
            <input className="c53-input" placeholder="Search title" value={filters.search} onChange={(e) => setFilters({ ...filters, search: e.target.value })} onKeyDown={(e) => e.key === 'Enter' && load()} />
            <select className="c53-input" value={filters.status} onChange={(e) => setFilters({ ...filters, status: e.target.value })}>
              <option value="">Any status</option><option value="draft">Draft</option><option value="active">Active</option><option value="voting">Voting</option>
            </select>
            <select className="c53-input" value={filters.attribute} onChange={(e) => setFilters({ ...filters, attribute: e.target.value })}>
              <option value="">Any type</option><option value="minors">Minors allowed</option><option value="paid">Paid entry</option>
              <option value="video">Video</option><option value="public_voting">Public voting</option><option value="cash_prizes">Cash prizes</option>
              <option value="multi_round">Multi-round</option>
            </select>
            <select className="c53-input" value={filters.opens_within_days} onChange={(e) => setFilters({ ...filters, opens_within_days: e.target.value })}>
              <option value="">Any opening date</option><option value="7">Opens within 7 days</option><option value="30">Within 30 days</option><option value="60">Within 60 days</option>
            </select>
            <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={filters.blocked_only} onChange={(e) => setFilters({ ...filters, blocked_only: e.target.checked })} /> Blocked only</label>
          </div>
          <div className="space-y-2">
            {rows.map((r) => (
              <div key={r.id} className="rounded-xl border border-border bg-card p-3">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="min-w-0 flex-1">
                    <button type="button" className="font-heading text-base font-bold hover:underline" onClick={() => onOpenChallenge?.(r.id)}>{r.title}</button>
                    <div className="text-xs text-muted-foreground">
                      {r.status} · now {r.current_stage_label} · may move to <b className={r.can_advance ? 'text-emerald-700' : 'text-red-700'}>{r.permitted_stage_label}</b>
                      {r.days_to_open != null && <> · opens {r.days_to_open >= 0 ? `in ${r.days_to_open} days` : `${-r.days_to_open} days ago`}</>}
                      {r.grandfathered && <span className="ml-1 rounded bg-amber-500/15 px-1 text-amber-700">grandfathered</span>}
                    </div>
                    <div className="mt-1 flex flex-wrap gap-1">
                      {Object.entries(r.attributes || {}).filter(([, v]) => v === true).map(([k]) => (
                        <span key={k} className="rounded bg-muted px-1.5 text-[11px]">{k.replace(/_/g, ' ')}</span>
                      ))}
                    </div>
                  </div>
                  <div className="w-40 text-right">
                    <Pct value={r.overall_percent} size="sm" />
                    <Bar value={r.overall_percent} />
                    <div className="mt-1 text-xs"><span className="text-red-700">{r.blocker_count} blockers</span> · <span className="text-amber-700">{r.warning_count} warnings</span></div>
                  </div>
                </div>
                {r.blockers.length > 0 && (
                  <div className="mt-2 flex flex-wrap gap-1">
                    {r.blockers.slice(0, 8).map((b) => <span key={b.code} className="rounded border border-red-500/30 bg-red-500/5 px-1.5 py-0.5 text-[11px] text-red-700">{b.title}</span>)}
                  </div>
                )}
                <div className="mt-2 grid grid-cols-4 gap-1 sm:grid-cols-8">
                  {(r.categories || []).map((c) => (
                    <div key={c.key} title={`${c.label}: ${c.percent ?? 'n/a'}%`} className="text-[10px] text-muted-foreground">
                      <div className="truncate">{c.label}</div>
                      {c.percent == null ? <div className="h-1.5 rounded bg-muted" /> : <Bar value={c.percent} />}
                    </div>
                  ))}
                </div>
              </div>
            ))}
            {data && rows.length === 0 && <p className="text-sm text-muted-foreground">No upcoming challenges match.</p>}
          </div>
        </>
      )}

      {view === 'shared' && (
        <Panel title="Problems shared by several challenges" right={<span className="text-xs text-muted-foreground">Fix once at platform level where possible.</span>}>
          {(data?.shared_problems || []).length === 0 && <p className="text-sm text-muted-foreground">No blocker affects more than one challenge.</p>}
          <ul className="space-y-2">
            {(data?.shared_problems || []).map((g) => (
              <li key={g.code} className="rounded-lg border border-border p-2 text-sm">
                <b>{g.title}</b> <span className="text-xs text-muted-foreground">({g.category}) · {g.count} challenges</span>
                <div className="mt-1 text-xs text-muted-foreground">{g.challenges.map((c) => c.title).join(', ')}</div>
              </li>
            ))}
          </ul>
        </Panel>
      )}

      {view === 'tasks' && <TasksView />}
      {view === 'platform' && <PlatformRegister />}
      {view === 'settings' && <SettingsView onDone={load} />}
    </div>
  );
}

function TasksView() {
  const [tasks, setTasks] = useState(null);
  const [notes, setNotes] = useState([]);
  const [showClosed, setShowClosed] = useState(false);
  const load = async () => {
    const [t, n] = await Promise.all([readinessApi.tasks(''), readinessApi.notifications()]);
    setTasks(t.tasks || []);
    setNotes(n.notifications || []);
  };
  useEffect(() => { load().catch(() => setTasks([])); }, []);
  const list = (tasks || []).filter((t) => showClosed || t.status === 'open')
    .sort((a, b) => (b.critical - a.critical) || String(a.due || '9').localeCompare(String(b.due || '9')));
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <Panel title={`Tasks (${(tasks || []).filter((t) => t.status === 'open').length} open)`} right={
        <label className="text-xs"><input type="checkbox" checked={showClosed} onChange={(e) => setShowClosed(e.target.checked)} /> show closed</label>
      }>
        <p className="mb-2 text-xs text-muted-foreground">Generated from unmet requirements, de-duplicated, and closed automatically once resolved.</p>
        <ul className="max-h-[60vh] space-y-1 overflow-y-auto">
          {list.map((t) => (
            <li key={t.id} className={`rounded-lg border p-2 text-xs ${t.status === 'closed' ? 'border-dashed opacity-60' : 'border-border'}`}>
              <div className="flex justify-between gap-2"><b>{t.title}</b>{t.critical && <span className="text-red-700">critical</span>}</div>
              <div className="text-muted-foreground">{t.challenge_title || 'Platform'} · {t.action} {t.due ? `· due ${t.due}` : ''} · {t.owner}</div>
              {t.status === 'closed' && <div className="text-emerald-700">Closed: {t.closed_reason}</div>}
            </li>
          ))}
        </ul>
      </Panel>
      <Panel title="Critical notices">
        <ul className="max-h-[60vh] space-y-1 overflow-y-auto">
          {notes.sort((a, b) => String(b.created_at).localeCompare(String(a.created_at))).map((n) => (
            <li key={n.id} className={`rounded-lg border p-2 text-xs ${n.read ? 'opacity-60' : ''} ${n.severity === 'critical_live' ? 'border-red-500/40 bg-red-500/5' : 'border-border'}`}>
              <div className="flex justify-between gap-2"><b>{n.title}</b>
                {!n.read && <button type="button" className="text-primary hover:underline" onClick={async () => { await readinessApi.notificationRead(n.id); load(); }}>Mark read</button>}
              </div>
              <div className="text-muted-foreground">{n.challenge_title} {n.body}</div>
            </li>
          ))}
          {notes.length === 0 && <li className="text-xs text-muted-foreground">No notices.</li>}
        </ul>
      </Panel>
    </div>
  );
}

function SettingsView({ onDone }) {
  const [w, setW] = useState(null);
  const [labels, setLabels] = useState({});
  const [msg, setMsg] = useState('');
  const [busy, setBusy] = useState('');
  useEffect(() => { readinessApi.weights().then((d) => { setW(d.weights); setLabels(d.labels); }).catch((e) => setMsg(e.message)); }, []);
  const total = Object.values(w || {}).reduce((t, v) => t + Number(v || 0), 0);
  const act = async (k, fn) => {
    setBusy(k);
    setMsg('');
    try { const r = await fn(); setMsg(typeof r === 'string' ? r : JSON.stringify(r, null, 1).slice(0, 1500)); onDone?.(); } catch (e) { setMsg(e.message); } finally { setBusy(''); }
  };
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <Panel title="Category weights" right={<span className={`text-xs font-bold ${total === 100 ? 'text-emerald-700' : 'text-red-700'}`}>Total {total}%</span>}>
        {w && Object.keys(w).map((k) => (
          <label key={k} className="mb-1.5 flex items-center justify-between gap-2 text-sm">
            <span>{labels[k] || k}</span>
            <input className="c53-input w-20" type="number" min="0" max="100" value={w[k]} onChange={(e) => setW({ ...w, [k]: Number(e.target.value) })} />
          </label>
        ))}
        <p className="mb-2 text-xs text-muted-foreground">N/A items are excluded. Blockers are warnings only; the status follows the dates and what an admin sets.</p>
        <Button size="sm" disabled={total !== 100 || !!busy} onClick={() => act('w', async () => { const d = await readinessApi.saveWeights(w); setW(d.weights); return 'Weights saved; upcoming challenges re-evaluated.'; })}>Save weights</Button>
      </Panel>
      <Panel title="Runs">
        <p className="mb-2 text-xs text-muted-foreground">The daily evaluation runs automatically at 06:15 (Sydney). Migration grandfathers live competitions without changing them.</p>
        <div className="flex flex-wrap gap-2">
          <Button size="sm" variant="outline" disabled={!!busy} onClick={() => act('d', readinessApi.dailyRun)}>Run daily evaluation now</Button>
          <Button size="sm" variant="outline" disabled={!!busy} onClick={() => act('m', readinessApi.migrate)}>Run migration (existing challenges)</Button>
        </div>
        {msg && <pre className="mt-2 max-h-64 overflow-auto whitespace-pre-wrap rounded bg-muted p-2 text-[11px]">{msg}</pre>}
      </Panel>
    </div>
  );
}

export { StatusBadge };
