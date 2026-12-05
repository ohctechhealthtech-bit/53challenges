import { useState } from 'react';
import { CheckCircle2, Circle, Loader2, PenLine } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { readinessApi } from '@/lib/readinessApi';

const DONE = ['auto_verified', 'manually_verified'];

/**
 * The readiness items as one short tick list instead of long cards.
 *
 * Sign-off items get a tick box: tick what you have checked, then confirm
 * them all with one click (or, for a new challenge, they are confirmed when
 * it is created). A tick is a consent by the person ticking: no reference or
 * licence number is asked for. Anything the server refuses comes back with
 * the reason beside the item. Items the system checks itself have no box,
 * only a "Fix" link.
 *
 * ticks: { [code]: '' } held by the form, so they survive tab changes.
 */
export default function SignOffChecklist({
  report, categories, ticks, onTicks, failures = {}, onFailures, challengeId, onReport, onJump, readOnly,
  hideNotApplicable, title = 'Checklist',
}) {
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState('');
  if (!report) return <p className="text-sm text-muted-foreground">Working out what's needed…</p>;

  const rows = (report.requirements || []).filter((r) => (!categories || categories.includes(r.category))
    && !(hideNotApplicable && r.status === 'not_applicable') && r.status !== 'not_applicable');
  const signable = rows.filter((r) => r.kind !== 'auto');
  const autos = rows.filter((r) => r.kind === 'auto' && !DONE.includes(r.status));
  const required = rows.filter((r) => r.critical);
  const requiredDone = required.filter((r) => DONE.includes(r.status)).length;
  const open = (r) => !DONE.includes(r.status);
  const tickedCodes = Object.keys(ticks || {}).filter((c) => signable.some((r) => r.code === c && open(r)));

  const toggle = (r, on) => {
    const next = { ...(ticks || {}) };
    if (on) next[r.code] = next[r.code] || ''; else delete next[r.code];
    onTicks(next);
  };
  const tickAll = (critical) => {
    const next = { ...(ticks || {}) };
    signable.filter((r) => open(r) && r.critical === critical).forEach((r) => { next[r.code] = next[r.code] || ''; });
    onTicks(next);
  };

  const confirm = async () => {
    setBusy(true);
    setNote('');
    try {
      const res = await readinessApi.verifyMany(challengeId, tickedCodes.map((code) => ({ code, evidence_ref: ticks[code] || '' })));
      onReport?.(res.report);
      const failed = Object.fromEntries((res.failed || []).map((f) => [f.code, f.error]));
      onFailures?.(failed);
      // Confirmed ticks are done; refused ones stay ticked to fix and retry.
      onTicks(Object.fromEntries(Object.entries(ticks).filter(([c]) => failed[c])));
      setNote(`${res.confirmed} confirmed${res.failed?.length ? `, ${res.failed.length} need attention` : ''}.`);
    } catch (e) {
      setNote(e.message);
    } finally {
      setBusy(false);
    }
  };

  const Row = (r) => {
    const done = DONE.includes(r.status);
    const ticked = r.code in (ticks || {});
    return (
      <li key={r.code} id={`req-${r.code}`} className="flex flex-wrap items-start gap-x-3 gap-y-1 px-3 py-2">
        <label className="flex min-w-0 flex-1 cursor-pointer items-start gap-2.5">
          {done
            ? <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-emerald-600" aria-label="Done" />
            : <input type="checkbox" className="mt-0.5 h-4 w-4 shrink-0" disabled={readOnly} checked={ticked} onChange={(e) => toggle(r, e.target.checked)} />}
          <span className="min-w-0">
            <span className={`text-sm font-medium ${done ? 'text-muted-foreground' : ''}`}>{r.title}</span>
            {!done && (r.action || r.detail) && <span className="block truncate text-xs text-muted-foreground" title={r.detail}>{r.action || r.detail}</span>}
            {done && <span className="block text-xs text-emerald-700">{r.status === 'manually_verified' ? 'Confirmed' : 'Checked automatically'}</span>}
          </span>
        </label>
        {failures[r.code] && <p className="w-full pl-6 text-xs text-red-700">{failures[r.code]}</p>}
      </li>
    );
  };

  const reqSign = signable.filter((r) => r.critical);
  const recSign = signable.filter((r) => !r.critical);
  const openReq = reqSign.filter(open).length;
  const openRec = recSign.filter(open).length;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h3 className="font-heading text-base font-bold">{title}</h3>
          <p className="text-xs text-muted-foreground">{requiredDone} of {required.length} required done · tick what you have checked</p>
        </div>
        {!readOnly && (
          <div className="flex flex-wrap items-center gap-2">
            {openReq > 0 && <Button type="button" size="sm" variant="outline" onClick={() => tickAll(true)}>Tick all required</Button>}
            {challengeId && (
              <Button type="button" size="sm" disabled={busy || tickedCodes.length === 0} onClick={confirm}>
                {busy && <Loader2 className="h-3.5 w-3.5 animate-spin" />} Confirm {tickedCodes.length || ''} ticked
              </Button>
            )}
          </div>
        )}
      </div>
      {!challengeId && tickedCodes.length > 0 && (
        <p className="rounded-lg bg-primary/10 px-3 py-2 text-xs text-primary">{tickedCodes.length} ticked: confirmed automatically when you create the challenge.</p>
      )}
      {note && <p className="text-xs font-semibold">{note}</p>}

      {reqSign.length > 0 && (
        <ul className="divide-y divide-border rounded-xl border border-border bg-card">
          <li className="bg-muted/50 px-3 py-1.5 text-[11px] font-bold uppercase tracking-wide text-muted-foreground">Required · {openReq} to tick</li>
          {reqSign.map(Row)}
        </ul>
      )}
      {recSign.length > 0 && (
        <ul className="divide-y divide-border rounded-xl border border-dashed border-border">
          <li className="flex items-center justify-between px-3 py-1.5 text-[11px] font-bold uppercase tracking-wide text-muted-foreground">
            <span>Recommended · won't block launch · {openRec} open</span>
            {openRec > 0 && !readOnly && <button type="button" className="normal-case text-primary hover:underline" onClick={() => tickAll(false)}>Tick all</button>}
          </li>
          {recSign.map(Row)}
        </ul>
      )}
      {autos.length > 0 && (
        <ul className="divide-y divide-border rounded-xl border border-border">
          <li className="bg-muted/50 px-3 py-1.5 text-[11px] font-bold uppercase tracking-wide text-muted-foreground">Fix in the form · checked automatically</li>
          {autos.map((r) => (
            <li key={r.code} id={`req-${r.code}`} className="flex items-center gap-2.5 px-3 py-2">
              <Circle className={`h-4 w-4 shrink-0 ${r.critical ? 'text-red-500' : 'text-amber-500'}`} />
              <span className="min-w-0 flex-1">
                <span className="text-sm font-medium">{r.title}</span>
                {(r.action || r.detail) && <span className="block truncate text-xs text-muted-foreground" title={r.detail}>{r.action || r.detail}</span>}
              </span>
              {onJump && (
                <button type="button" onClick={() => onJump(r.category)} className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-border px-2 py-1 text-xs font-semibold hover:bg-muted">
                  <PenLine className="h-3 w-3" /> Fix
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
      {rows.length > 0 && !signable.some(open) && autos.length === 0 && (
        <p className="flex items-center gap-2 text-sm font-semibold text-emerald-700"><CheckCircle2 className="h-4 w-4" /> All done here.</p>
      )}
    </div>
  );
}
