import { useCallback, useEffect, useState } from 'react';
import { AlertTriangle, CheckCircle2, ChevronDown, Gavel, Loader2, Lock, Trophy } from 'lucide-react';
import SectionToolbar from '@/components/admin/SectionToolbar';
import { Button } from '@/components/ui/button';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import VotingClosePanel from '@/components/admin/results/VotingClosePanel';

// The result lifecycle (server: ResultsService).
const STAGES = [
  ['draft', 'Draft'],
  ['calculating', 'Calculating'],
  ['provisional', 'Provisional'],
  ['tie_break_pending', 'Tie break pending'],
  ['awaiting_approval', 'Awaiting approval'],
  ['finalized', 'Finalized'],
  ['published', 'Published'],
];
const STATE_TEXT = {
  single: '', broken: 'Tie broken', tied: 'Tied (no prize place)', joint: 'Joint', tie_break_pending: 'Tie break pending',
};
const METHOD_TEXT = {
  additional_judging: 'Extra judging round', additional_voting: 'Tie-break public vote',
  joint_winners: 'Joint winners', manual_review: 'Manual decision (two administrators)',
};
const AWARD_STATUS = { decided: 'Decided', tie_break_pending: 'Tie break pending', no_result: 'No result (nothing scored)' };
const fmt = (v) => (v ? new Date(v).toLocaleString('en-AU', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : '—');
const ordinal = (n) => `${n}${['th', 'st', 'nd', 'rd'][(n % 100 >> 3) ^ 1 && n % 10] || 'th'}`;

export default function ResultsTab({ challengeId }) {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState('');
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    if (!challengeId) { setData(null); return; }
    setLoading(true);
    setError('');
    try {
      setData(await adminChallengeApi.results({ challengeId }));
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  }, [challengeId]);
  useEffect(() => { load(); }, [load]);

  // Every action returns the fresh view.
  const run = async (key, fn, params = {}) => {
    setBusy(key);
    setError('');
    try {
      setData(await fn({ challengeId, ...params }));
    } catch (e) {
      setError(e.message);
      if (/changed these results|already recorded/i.test(e.message)) load();
    } finally {
      setBusy('');
    }
  };
  const ask = (q, min = 20) => {
    const v = window.prompt(q);
    if (v == null) return null;
    if (v.trim().length < min) { setError(`Give a reason of at least ${min} characters.`); return null; }
    return v.trim();
  };

  if (!challengeId) {
    return (
      <>
        <SectionToolbar section="results" title="Results" description="Choose a challenge above to calculate, approve and publish its results." />
        <p className="mt-6 text-sm text-muted-foreground">Choose a challenge above to see its results.</p>
      </>
    );
  }

  const can = data?.can || {};
  const stageIndex = STAGES.findIndex(([k]) => k === data?.status);

  return (
    <>
      <SectionToolbar
        section="results"
        title="Results"
        description="Calculated on the server from the published rules. Two administrators approve before anything is published; ties are settled only as the rules say."
        challengeId={challengeId}
      />
      {error && <p className="mt-4 rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p>}
      <div className="mt-4"><VotingClosePanel challengeId={challengeId} onChanged={load} /></div>
      {loading && !data && <p className="mt-6 text-sm text-muted-foreground">Loading results…</p>}
      {data && (
        <div className="mt-4 space-y-5">
          {/* Lifecycle */}
          <ol className="flex flex-wrap gap-1.5 text-xs">
            {STAGES.map(([k, label], i) => (
              <li key={k} className={'rounded-full px-3 py-1 font-semibold '
                + (k === data.status ? 'bg-primary text-primary-foreground'
                  : i < stageIndex ? 'bg-primary/15 text-primary' : 'bg-muted text-muted-foreground')}>
                {label}
              </li>
            ))}
          </ol>
          <p className="text-sm text-muted-foreground">
            {data.challenge?.title} · result version {data.result_version} · rules version {data.rules_version || '—'}
            {data.calculated_at && <> · calculated {fmt(data.calculated_at)}</>}
            {data.submitted_by && <> · {data.submitted_by === 'system' ? 'sent for approval automatically — any admin can approve' : <>submitted by {data.submitted_by}</>}</>}
            {data.approved_by && <> · approved by {data.approved_by}</>}
            {data.published_at && <> · published {fmt(data.published_at)}</>}
          </p>

          <div className="flex flex-wrap gap-2">
            <Button variant="outline" disabled={!can.calculate || !!busy} onClick={() => run('calc', adminChallengeApi.resultsCalculate)}>
              {busy === 'calc' && <Loader2 className="h-4 w-4 animate-spin" />} {data.status === 'draft' ? 'Calculate results' : 'Recalculate'}
            </Button>
            <Button disabled={!can.submit || !!busy} onClick={() => run('submit', adminChallengeApi.resultsSubmit)}>
              Send for approval
            </Button>
            <Button disabled={!can.approve || !!busy} onClick={() => run('approve', adminChallengeApi.resultsApprove)}
              title={data.status === 'awaiting_approval' && !can.approve ? 'A different administrator must approve' : ''}>
              <CheckCircle2 className="h-4 w-4" /> Approve
            </Button>
            {can.reject && (
              <Button variant="outline" disabled={!!busy} onClick={() => {
                const reason = ask('Why are these results being sent back?');
                if (reason) run('reject', adminChallengeApi.resultsReject, { reason });
              }}>Send back</Button>
            )}
            <Button disabled={!can.publish || !!busy} onClick={() => {
              if (window.confirm('Publish these results? Winners become public and the results lock.')) run('publish', adminChallengeApi.resultsPublish);
            }}><Trophy className="h-4 w-4" /> Publish</Button>
            {can.correct && (
              <Button variant="outline" disabled={!!busy} onClick={() => {
                const reason = ask('Correction: what is wrong with the approved results, and why must they change? (recorded in the audit trail)');
                if (reason) run('correct', adminChallengeApi.resultsCorrect, { reason });
              }}>Start a correction</Button>
            )}
          </div>
          {data.status === 'awaiting_approval' && !can.approve && (
            <p className="text-sm text-muted-foreground">Waiting for a different administrator to approve.</p>
          )}

          {Array.isArray(data.blockers) && data.blockers.length > 0 && (
            <div className="rounded-xl border border-amber-500/40 bg-amber-500/10 p-3 text-sm">
              <p className="flex items-center gap-1.5 font-semibold text-amber-700"><AlertTriangle className="h-4 w-4" /> Not ready for approval</p>
              <ul className="mt-1 list-disc pl-5">{data.blockers.map((b) => <li key={b}>{b}</li>)}</ul>
            </div>
          )}

          {data.status === 'draft' && <p className="text-sm text-muted-foreground">No results calculated yet.</p>}

          {(data.awards || []).map((a) => (
            <AwardCard key={a.key} award={a} data={data} busy={busy} run={run} setError={setError} />
          ))}

          {(data.winners || []).length > 0 && (
            <section className="rounded-2xl border border-border bg-card p-4">
              <h3 className="flex items-center gap-2 font-heading text-base font-bold"><Lock className="h-4 w-4" /> Recorded winners (version {data.result_version})</h3>
              <ul className="mt-2 space-y-1 text-sm">
                {data.winners.map((w) => (
                  <li key={`${w.award_key}-${w.place}-${w.joint_index}`}>
                    <span className="font-semibold">{(data.awards.find((x) => x.key === w.award_key) || {}).label || w.award_key}</span>
                    {' · '}{ordinal(w.place)}{w.joint_index > 0 || data.winners.some((x) => x !== w && x.award_key === w.award_key && x.place === w.place) ? ' (joint)' : ''}
                    {' · '}{w.title} <span className="text-muted-foreground">by {w.entrant_name} · {w.score}</span>
                  </li>
                ))}
              </ul>
            </section>
          )}

          <details className="rounded-2xl border border-border bg-card p-4">
            <summary className="cursor-pointer font-heading text-base font-bold">Published rules (version {data.rules_version || '—'})</summary>
            <ul className="mt-2 list-disc pl-5 text-sm">{(data.rules_text || []).map((t) => <li key={t}>{t}</li>)}</ul>
          </details>

          <details className="rounded-2xl border border-border bg-card p-4">
            <summary className="flex cursor-pointer items-center gap-2 font-heading text-base font-bold">
              <ChevronDown className="h-4 w-4" /> Audit trail ({(data.audit || []).length})
            </summary>
            <ul className="mt-2 space-y-1.5 text-sm">
              {(data.audit || []).map((r, i) => (
                <li key={i} className="border-t border-border pt-1.5">
                  <span className="font-semibold">{r.action.replace(/_/g, ' ')}</span> · {r.actor} · {fmt(r.at)} · v{r.version}
                  {r.reason && <div className="text-muted-foreground">Reason: {r.reason}</div>}
                  {r.detail?.note && <div className="text-muted-foreground">{r.detail.note}</div>}
                </li>
              ))}
            </ul>
          </details>
        </div>
      )}
    </>
  );
}

function AwardCard({ award: a, data, busy, run, setError }) {
  const titleOf = (id) => (a.rows.find((r) => r.entry_id === id) || {}).title || id;
  const pending = (a.ties || []).filter((t) => t.state === 'tie_break_pending');
  return (
    <section className="rounded-2xl border border-border bg-card p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-heading text-base font-bold">
          {a.label} <span className="text-sm font-normal text-muted-foreground">· {a.places} place{a.places > 1 ? 's' : ''} · {a.basis}{a.division ? ` · ${a.division}` : ''}</span>
        </h3>
        <span className={'rounded-full px-2.5 py-0.5 text-xs font-bold '
          + (a.status === 'decided' ? 'bg-emerald-500/15 text-emerald-700' : a.status === 'tie_break_pending' ? 'bg-amber-500/20 text-amber-700' : 'bg-muted text-muted-foreground')}>
          {AWARD_STATUS[a.status] || a.status}
        </span>
      </div>

      {pending.map((t) => (
        <TiePanel key={t.place} award={a} tie={t} data={data} busy={busy} run={run} setError={setError} titleOf={titleOf} />
      ))}

      {(a.ties || []).filter((t) => t.state !== 'tie_break_pending' && (t.steps || []).length > 0).map((t) => (
        <p key={`s${t.place}`} className="mt-2 text-xs text-muted-foreground">
          Tie at {ordinal(t.place)} ({t.entry_ids.map(titleOf).join(', ')}) settled by {t.steps.map((s) => s.method.replace(/_/g, ' ')).join(', then ')}.
        </p>
      ))}

      <div className="mt-3 overflow-x-auto">
        <table className="w-full text-sm">
          <thead className="text-left text-xs uppercase tracking-wide text-muted-foreground">
            <tr><th className="py-1.5 pr-3">Rank</th><th className="pr-3">Entry</th><th className="pr-3">Score</th><th className="pr-3">Judges</th><th className="pr-3">Votes</th><th>State</th></tr>
          </thead>
          <tbody>
            {a.rows.map((r) => (
              <tr key={r.entry_id} className={'border-t border-border ' + (r.winner ? 'bg-emerald-500/5' : r.state === 'tie_break_pending' ? 'bg-amber-500/10' : '')}>
                <td className="py-1.5 pr-3 font-bold">{r.rank}</td>
                <td className="pr-3">{r.title}<span className="block text-xs text-muted-foreground">{r.entrant_name}{r.division ? ` · ${r.division}` : ''}</span></td>
                <td className="pr-3">{r.score}</td>
                <td className="pr-3">{r.judge_average ?? '—'}</td>
                <td className="pr-3">{r.votes}</td>
                <td>
                  {r.winner && <span className="mr-1 rounded bg-emerald-500/15 px-1.5 py-0.5 text-[11px] font-bold text-emerald-700">Winner{r.state === 'joint' ? ' (joint)' : ''}</span>}
                  <span className="text-xs text-muted-foreground">{STATE_TEXT[r.state] || ''}</span>
                </td>
              </tr>
            ))}
            {a.rows.length === 0 && <tr><td colSpan={6} className="py-4 text-center text-muted-foreground">Nothing scored yet.</td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}

/** One unresolved tie: only the ways the published rules allow. */
function TiePanel({ award, tie, data, busy, run, setError, titleOf }) {
  const method = data.tie_methods?.unresolved;
  const mine = (data.resolutions || []).filter((r) => r.award_key === award.key && r.place === tie.place);
  const open = mine.find((r) => r.status === 'open');
  const proposed = mine.find((r) => r.status === 'proposed');
  const roundFailed = mine.some((r) => r.method !== 'manual_review' && r.status === 'completed');
  const manualAllowed = method === 'manual_review' || roundFailed;
  const [hours, setHours] = useState(48);
  const [winner, setWinner] = useState('');
  const [reason, setReason] = useState('');
  const [evidence, setEvidence] = useState('');

  return (
    <div className="mt-3 rounded-xl border border-amber-500/40 bg-amber-500/10 p-3 text-sm">
      <p className="flex items-center gap-1.5 font-semibold text-amber-800">
        <Gavel className="h-4 w-4" /> Tie break pending for {ordinal(tie.place)} place: {tie.entry_ids.map(titleOf).join(' · ')}
      </p>
      {(tie.steps || []).length > 0 && (
        <p className="mt-1 text-xs text-muted-foreground">Still equal after: {tie.steps.map((s) => s.method.replace(/_/g, ' ')).join(', then ')}.</p>
      )}
      <p className="mt-1 text-xs">Published rule: {METHOD_TEXT[method] || method}. No winner is shown and no prize is paid until this is settled.</p>

      {open && (
        <p className="mt-2 text-xs">
          {METHOD_TEXT[open.method]} open{open.round_ends_at ? `, closes ${fmt(open.round_ends_at)}` : ' (judges score the tied entries in their workspace)'}.
          {open.tie_votes && <> Votes so far: {Object.entries(open.tie_votes).map(([id, n]) => `${titleOf(id)} ${n}`).join(', ') || 'none'}.</>}
          {' '}Recalculate once it has finished.
        </p>
      )}

      {!open && method === 'additional_judging' && !roundFailed && (
        <Button size="sm" className="mt-2" disabled={!!busy} onClick={() => run('open', adminChallengeApi.tiesOpen,
          { award_key: award.key, place: tie.place, method: 'additional_judging' })}>Open tie-break judging</Button>
      )}
      {!open && method === 'additional_voting' && !roundFailed && (
        <div className="mt-2 flex flex-wrap items-center gap-2">
          <label className="text-xs">Vote runs for
            <input type="number" min="2" max="336" className="c53-input ml-1 inline w-20" value={hours} onChange={(e) => setHours(e.target.value)} /> hours
          </label>
          <Button size="sm" disabled={!!busy} onClick={() => run('open', adminChallengeApi.tiesOpen,
            { award_key: award.key, place: tie.place, method: 'additional_voting', hours })}>Open tie-break vote</Button>
        </div>
      )}

      {proposed && (
        <div className="mt-2 rounded-lg border border-border bg-background p-2 text-xs">
          <p><span className="font-semibold">{proposed.proposed_by}</span> proposes {titleOf(proposed.winner_entry_id)} ranks first.</p>
          <p className="text-muted-foreground">Reason: {proposed.reason}</p>
          <p className="text-muted-foreground">Evidence: {proposed.evidence}</p>
          {proposed.can_decide ? (
            <div className="mt-1.5 flex gap-2">
              <Button size="sm" disabled={!!busy} onClick={() => run('decide', adminChallengeApi.tiesDecide, { resolution_id: proposed.id, decision: 'approve' })}>Approve decision</Button>
              <Button size="sm" variant="outline" disabled={!!busy} onClick={() => {
                const r = window.prompt('Why is this proposal rejected? (at least 20 characters)');
                if (r && r.trim().length >= 20) run('decide', adminChallengeApi.tiesDecide, { resolution_id: proposed.id, decision: 'reject', reason: r.trim() });
                else if (r != null) setError('Give a reason of at least 20 characters.');
              }}>Reject</Button>
            </div>
          ) : <p className="mt-1 italic">Waiting for a different administrator to approve.</p>}
        </div>
      )}

      {!proposed && manualAllowed && !open && (
        <div className="mt-2 grid gap-2">
          <select className="c53-input" value={winner} onChange={(e) => setWinner(e.target.value)}>
            <option value="">Entry that ranks first…</option>
            {tie.entry_ids.map((id) => <option key={id} value={id}>{titleOf(id)}</option>)}
          </select>
          <textarea className="c53-input" rows={2} placeholder="Reason, citing the published rules (at least 20 characters)" value={reason} onChange={(e) => setReason(e.target.value)} />
          <textarea className="c53-input" rows={2} placeholder="Supporting evidence: documents, links, review minutes" value={evidence} onChange={(e) => setEvidence(e.target.value)} />
          <Button size="sm" disabled={!!busy || !winner || reason.trim().length < 20 || evidence.trim().length < 10}
            onClick={() => run('propose', adminChallengeApi.tiesPropose, { award_key: award.key, place: tie.place, winner_entry_id: winner, reason, evidence })}>
            Propose decision for approval
          </Button>
        </div>
      )}
    </div>
  );
}
