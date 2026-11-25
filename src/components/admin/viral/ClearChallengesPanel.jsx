import { useCallback, useEffect, useState } from 'react';
import { AlertTriangle, EyeOff, Loader2, RotateCcw, Trash2 } from 'lucide-react';
import { adminChallengeApi, adminChallengeCall } from '@/lib/adminChallengeApi';
import { clearRequestCache } from '@/lib/requestCache';
import { hiddenApi } from '@/lib/viralApi';

const CONFIRM = 'DELETE ALL';

/**
 * Removes every existing challenge from the parent platform, where the
 * site's challenges live. Uses the platform's delete action when it offers
 * one; otherwise sets each challenge to "deleted" (or "archived" if the
 * platform refuses that), which hides it everywhere on this site.
 *
 * When the platform refuses (a challenge in an archived season is
 * permanently read-only there), the challenge is hidden on this site
 * instead: our server leaves it out of every public page and refuses entries
 * and votes for it. Hidden ones are listed below with a Restore button.
 *
 * Challenges linked to a 53 Second Viral challenge are never touched.
 * Entries, votes and records in this site's own database are removed by
 * migration/ddl/006-clear-all-challenges.sql.
 */
export default function ClearChallengesPanel({ keepIds = [] }) {
  const [rows, setRows] = useState(null);
  const [canDelete, setCanDelete] = useState(false);
  const [typed, setTyped] = useState('');
  const [busy, setBusy] = useState(false);
  const [log, setLog] = useState([]);
  const [error, setError] = useState('');
  const [hidden, setHidden] = useState([]);

  const keep = new Set(keepIds.filter(Boolean));

  const loadHidden = useCallback(async () => {
    try { setHidden(await hiddenApi.list()); } catch { /* table not created yet */ }
  }, []);
  useEffect(() => { loadHidden(); }, [loadHidden]);
  const hiddenIds = new Set(hidden.map((h) => h.challengeId || h.challenge_id));

  const scan = async () => {
    setBusy(true); setError(''); setLog([]);
    try {
      const [data, actions] = await Promise.all([
        adminChallengeApi.listChallenges({ sort: '-created_date' }),
        adminChallengeApi.metaActions().catch(() => null),
      ]);
      const list = (data.challenges || []).filter((c) => !keep.has(c.id) && !hiddenIds.has(c.id)
        && !['deleted', 'archived'].includes(String(c.status || '').toLowerCase()));
      const names = JSON.stringify(actions || '');
      setCanDelete(/challenges\.delete/.test(names));
      setRows(list);
    } catch (e) {
      setError(e.message);
    }
    setBusy(false);
  };

  const run = async () => {
    if (typed !== CONFIRM || !rows?.length) return;
    setBusy(true); setError('');
    const out = [];
    for (const c of rows) {
      let result = 'failed';
      try {
        if (canDelete) {
          const r = await adminChallengeCall('challenges.delete', { id: c.id });
          if (r?.ok) result = 'deleted';
        }
        if (result === 'failed') {
          const r = await adminChallengeCall('challenges.update', { id: c.id, challenge: { status: 'deleted' } });
          if (r?.ok) result = 'hidden (status deleted)';
          else {
            const r2 = await adminChallengeCall('challenges.update', { id: c.id, challenge: { status: 'archived', is_featured: false } });
            if (r2?.ok) result = 'hidden (archived)';
            else {
              // The platform will not change it: hide it on this site instead.
              const why = r2?.error?.message || r?.error?.message || 'refused by the platform';
              try {
                await hiddenApi.hide(c.id, c.title || c.theme || '', why);
                result = 'hidden on this site (the platform keeps it read-only)';
              } catch (he) {
                result = `failed: ${why}; could not hide it either (${he.message})`;
              }
            }
          }
        }
      } catch (e) {
        result = `failed: ${e.message}`;
      }
      out.push({ id: c.id, title: c.title || c.theme || c.id, result });
      setLog([...out]);
    }
    clearRequestCache('challenges:');
    clearRequestCache('native:');
    loadHidden();
    setRows(null);
    setTyped('');
    setBusy(false);
  };

  const failed = log.filter((l) => l.result.startsWith('failed')).length;

  return (
    <div className="rounded-2xl border border-destructive/40 bg-destructive/5 p-5">
      <h3 className="flex items-center gap-2 font-heading text-lg font-bold text-destructive"><AlertTriangle className="h-5 w-5" /> Clear all existing challenges</h3>
      <p className="mt-1 text-sm text-muted-foreground">
        Removes every challenge on the platform except the 53 Second Viral ones. This cannot be undone from here.
        Afterwards run <code>006-clear-all-challenges.sql</code> (after a database backup) to delete their entries, votes and records on this server.
      </p>

      {!rows && (
        <button type="button" onClick={scan} disabled={busy} className="mt-4 inline-flex items-center gap-2 rounded-xl border border-border bg-background px-4 py-2 text-sm font-semibold disabled:opacity-50">
          {busy && <Loader2 className="h-4 w-4 animate-spin" />} Find challenges to remove
        </button>
      )}

      {rows && (
        <div className="mt-4">
          <p className="text-sm font-semibold">{rows.length} challenge{rows.length === 1 ? '' : 's'} will be {canDelete ? 'deleted' : 'hidden (set to deleted/archived; the platform has no delete action)'}:</p>
          <ul className="mt-2 max-h-48 overflow-auto rounded-lg border border-border bg-background p-2 text-xs">
            {rows.map((c) => <li key={c.id} className="truncate py-0.5">{c.title || c.theme} <span className="text-muted-foreground">· {c.status}</span></li>)}
          </ul>
          {rows.length > 0 && (
            <div className="mt-3 flex flex-wrap items-center gap-2">
              <label className="text-sm" htmlFor="clear-confirm">Type <strong>{CONFIRM}</strong> to confirm</label>
              <input id="clear-confirm" className="c53-input w-40" value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" />
              <button type="button" onClick={run} disabled={busy || typed !== CONFIRM} className="inline-flex items-center gap-2 rounded-xl bg-destructive px-4 py-2 text-sm font-bold text-destructive-foreground disabled:opacity-50">
                {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Trash2 className="h-4 w-4" />} Remove {rows.length}
              </button>
              <button type="button" onClick={() => { setRows(null); setTyped(''); }} disabled={busy} className="text-sm text-muted-foreground underline">Cancel</button>
            </div>
          )}
        </div>
      )}

      {log.length > 0 && (
        <div className="mt-4 text-xs">
          <p className="font-semibold">{log.length - failed} done{failed ? `, ${failed} failed` : ''}</p>
          <ul className="mt-1 max-h-40 overflow-auto">
            {log.map((l) => <li key={l.id} className={l.result.startsWith('failed') ? 'text-destructive' : ''}>{l.title}: {l.result}</li>)}
          </ul>
        </div>
      )}
      {error && <p className="mt-3 text-sm text-destructive" role="alert">{error}</p>}

      {hidden.length > 0 && (
        <div className="mt-5 border-t border-border pt-4">
          <p className="flex items-center gap-2 text-sm font-semibold"><EyeOff className="h-4 w-4" /> Hidden on this site ({hidden.length})</p>
          <p className="text-xs text-muted-foreground">Not shown anywhere publicly, and closed to entries and votes. Admins still see them in All challenges.</p>
          <ul className="mt-2 divide-y divide-border rounded-lg border border-border bg-background text-sm">
            {hidden.map((h) => {
              const id = h.challengeId || h.challenge_id;
              return (
                <li key={id} className="flex items-center justify-between gap-3 px-3 py-2">
                  <span className="min-w-0"><span className="block truncate font-medium">{h.title || id}</span><span className="block truncate text-xs text-muted-foreground">{h.reason}</span></span>
                  <button type="button" onClick={async () => { try { await hiddenApi.restore(id); clearRequestCache('challenges:'); clearRequestCache('native:'); loadHidden(); } catch (e) { setError(e.message); } }} className="inline-flex shrink-0 items-center gap-1 rounded-md border border-border px-2 py-1 text-xs font-semibold">
                    <RotateCcw className="h-3 w-3" /> Restore
                  </button>
                </li>
              );
            })}
          </ul>
        </div>
      )}
    </div>
  );
}
