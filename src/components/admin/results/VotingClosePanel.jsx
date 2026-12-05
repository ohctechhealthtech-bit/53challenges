import { useCallback, useEffect, useState } from 'react';
import { AlertTriangle, CheckCircle2, ChevronDown, Clock, Loader2, Lock, ShieldAlert } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { adminChallengeApi } from '@/lib/adminChallengeApi';

// What happened when voting closed: the frozen vote, the finalists the server
// chose from it, and anything waiting on an admin (server: AutomationAdminActions).
// Admins never pick finalists here. They can only re-check after reviewing
// flagged votes, or settle a tie the rules could not by letting every tied
// entry through.

// Shown in the challenge's own zone when it has one, with the zone named.
const fmt = (v, tz) => (v ? new Date(v).toLocaleString('en-AU', {
  day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit',
  ...(tz ? { timeZone: tz, timeZoneName: 'short' } : {}),
}) : '—');
const TIE_TEXT = {
  earliest_submission: 'earliest submission goes through',
  include_all_tied: 'every tied entry goes through',
  review: 'held for an admin review',
};
const STATUS = {
  confirmed: { text: 'Finalists confirmed', tone: 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-300', Icon: CheckCircle2 },
  review_required: { text: 'A tie needs a decision', tone: 'bg-amber-500/10 text-amber-700 dark:text-amber-300', Icon: AlertTriangle },
  integrity_review: { text: 'Held: flagged votes could change the list', tone: 'bg-destructive/10 text-destructive', Icon: ShieldAlert },
};
const OUTCOME = { finalist: 'Finalist', not_selected: '', ineligible: 'Not eligible', tied: 'Tied at the cut-off' };
const JOB_TEXT = { voting_close: 'Close voting and freeze the vote', finalist_selection: 'Choose the finalists' };
const JOB_STATUS = { done: 'Done', running: 'Running', failed: 'Failed, will retry', gave_up: 'Stopped after repeated failures' };

export default function VotingClosePanel({ challengeId, onChanged }) {
  const [data, setData] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState('');
  const [showAll, setShowAll] = useState(false);

  const load = useCallback(async () => {
    setError('');
    try {
      setData(await adminChallengeApi.automation({ challengeId }));
    } catch (e) {
      setError(e.message);
    }
  }, [challengeId]);
  useEffect(() => { setData(null); load(); }, [load]);

  const run = async (key, fn, ask, min) => {
    let reason;
    if (ask) {
      reason = (window.prompt(ask) || '').trim();
      if (!reason) return;
      if (reason.length < min) { setError(`Please give a reason of at least ${min} characters; it is kept in the audit log.`); return; }
    }
    setBusy(key);
    setError('');
    try {
      setData(await fn({ challengeId, ...(reason ? { reason } : {}) }));
      onChanged?.();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy('');
    }
  };

  if (!data && !error) {
    return <p className="text-sm text-muted-foreground"><Loader2 className="mr-1 inline h-3.5 w-3.5 animate-spin" />Loading voting close…</p>;
  }

  const cfg = data?.finalists_config || {};
  const snap = data?.snapshot;
  const sel = data?.selection;
  const st = sel ? STATUS[sel.status] : null;
  const stuck = (data?.jobs || []).filter((j) => j.status === 'gave_up' || j.status === 'failed');
  const ranking = sel?.ranking || [];
  const shown = showAll ? ranking : ranking.filter((r) => r.outcome !== 'not_selected').slice(0, 60);

  return (
    <section className="rounded-2xl border border-border bg-card p-4" aria-labelledby="voting-close-title">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h3 id="voting-close-title" className="font-heading text-lg font-bold">Voting close &amp; finalists</h3>
          {data && (
            <p className="text-xs text-muted-foreground">
              {data.enabled
                ? <>Automatic. Top {cfg.count ?? 10} by valid votes{cfg.per_division ? ' in each age division' : ''}; a tie for the last place: {TIE_TEXT[cfg.tie_break] || cfg.tie_break}.</>
                : <>Automatic voting close is off for this challenge, so finalists are confirmed the old way.</>}
              {data.voting_end_date && <> Voting closes {fmt(data.voting_end_date, data.time_zone)}.</>}
            </p>
          )}
        </div>
        {st && (
          <span className={`inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-bold ${st.tone}`}>
            <st.Icon className="h-3.5 w-3.5" /> {st.text}
          </span>
        )}
      </div>

      {error && <p role="alert" className="mt-3 rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p>}

      {data && data.enabled && !snap && (
        <p className="mt-3 flex items-center gap-1.5 text-sm text-muted-foreground"><Clock className="h-4 w-4" /> Voting is still open. Within a minute of the closing time the vote is checked, frozen and the finalists chosen.</p>
      )}

      {snap && (
        <dl className="mt-3 grid gap-2 text-sm sm:grid-cols-4">
          <div><dt className="text-xs text-muted-foreground">Vote frozen</dt><dd className="font-semibold"><Lock className="mr-1 inline h-3.5 w-3.5" />{fmt(snap.frozen_at, data.time_zone)}</dd></div>
          <div><dt className="text-xs text-muted-foreground">Valid votes</dt><dd className="font-semibold">{snap.total_valid}</dd></div>
          <div><dt className="text-xs text-muted-foreground">Excluded</dt><dd className="font-semibold">{snap.total_excluded}</dd></div>
          <div><dt className="text-xs text-muted-foreground">Flagged, awaiting review</dt><dd className={`font-semibold ${snap.awaiting_review ? 'text-amber-600 dark:text-amber-300' : ''}`}>{snap.awaiting_review}</dd></div>
        </dl>
      )}

      {sel?.reason && <p className="mt-3 text-sm">{sel.reason}</p>}
      {sel?.status === 'integrity_review' && (
        <p className="mt-2 text-sm text-muted-foreground">
          Review the flagged votes on the <a className="font-semibold text-primary hover:underline" href="/vote-fraud">vote fraud dashboard</a> (confirm or restore each one), then re-check.
        </p>
      )}

      {data && (
        <div className="mt-3 flex flex-wrap gap-2">
          {sel && sel.status !== 'confirmed' && (
            <Button size="sm" variant="outline" disabled={!!busy}
              onClick={() => run('recheck', adminChallengeApi.automationRecheck, 'Re-check after reviewing votes: what was reviewed? (kept in the audit log)', 10)}>
              {busy === 'recheck' && <Loader2 className="h-3.5 w-3.5 animate-spin" />} Re-check votes and finalists
            </Button>
          )}
          {sel?.status === 'review_required' && (
            <Button size="sm" disabled={!!busy}
              onClick={() => run('tied', adminChallengeApi.automationIncludeTied, 'Every entry tied at the cut-off becomes a finalist. Why? (kept in the audit log)', 10)}>
              {busy === 'tied' && <Loader2 className="h-3.5 w-3.5 animate-spin" />} Let every tied entry through
            </Button>
          )}
          {stuck.length > 0 && (
            <Button size="sm" variant="outline" disabled={!!busy} onClick={() => run('retry', adminChallengeApi.automationRetry)}>
              {busy === 'retry' && <Loader2 className="h-3.5 w-3.5 animate-spin" />} Try the stopped steps again
            </Button>
          )}
        </div>
      )}

      {ranking.length > 0 && (
        <div className="mt-4 overflow-x-auto">
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-xs text-muted-foreground">
                <th className="py-1 pr-2">Rank</th><th className="py-1 pr-2">Entry</th>
                {cfg.per_division && <th className="py-1 pr-2">Division</th>}
                <th className="py-1 pr-2 text-right">Valid votes</th><th className="py-1">Outcome</th>
              </tr>
            </thead>
            <tbody>
              {shown.map((r) => (
                <tr key={r.entry_id} className="border-t border-border">
                  <td className="py-1.5 pr-2">{r.rank || '—'}</td>
                  <td className="py-1.5 pr-2"><span className="font-semibold">{r.title}</span>{r.entrant_name && <span className="text-muted-foreground"> · {r.entrant_name}</span>}</td>
                  {cfg.per_division && <td className="py-1.5 pr-2">{r.division || '—'}</td>}
                  <td className="py-1.5 pr-2 text-right tabular-nums">{r.votes}</td>
                  <td className="py-1.5">
                    <span className={r.outcome === 'finalist' ? 'font-semibold text-emerald-600 dark:text-emerald-300' : 'text-muted-foreground'}>{OUTCOME[r.outcome] ?? r.outcome}</span>
                    {r.note && <span className="block text-xs text-muted-foreground">{r.note}</span>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {ranking.length > shown.length || showAll ? (
            <button type="button" className="mt-2 inline-flex items-center gap-1 text-xs font-semibold text-primary" onClick={() => setShowAll((v) => !v)}>
              <ChevronDown className={`h-3.5 w-3.5 ${showAll ? 'rotate-180' : ''}`} /> {showAll ? 'Show finalists only' : `Show all ${ranking.length} entries`}
            </button>
          ) : null}
        </div>
      )}

      {(data?.jobs || []).length > 0 && (
        <ul className="mt-4 space-y-1 text-xs text-muted-foreground">
          {data.jobs.map((j) => (
            <li key={j.job}>
              {JOB_TEXT[j.job] || j.job}: <span className={j.status === 'gave_up' || j.status === 'failed' ? 'font-semibold text-destructive' : ''}>{JOB_STATUS[j.status] || j.status}</span>
              {j.attempts > 1 && <> · {j.attempts} attempts</>}
              {j.finished_at && <> · {fmt(j.finished_at, data.time_zone)}</>}
              {j.status === 'failed' && j.next_attempt_at && <> · next try {fmt(j.next_attempt_at, data.time_zone)}</>}
              {j.last_error && j.status !== 'done' && <span className="block">{j.last_error}</span>}
            </li>
          ))}
        </ul>
      )}
      {sel && (
        <p className="mt-2 text-xs text-muted-foreground">
          Selection version {sel.version}{sel.confirmed_at && <> · confirmed {fmt(sel.confirmed_at, data.time_zone)} by {sel.confirmed_by || 'the system'}</>}
          {snap?.hash && <> · vote fingerprint {String(snap.hash).slice(0, 12)}</>}
        </p>
      )}
    </section>
  );
}
