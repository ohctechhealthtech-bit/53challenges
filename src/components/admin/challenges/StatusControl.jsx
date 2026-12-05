import { useEffect, useState } from 'react';
import { AlertTriangle, CalendarClock, CheckCircle2, Circle, Loader2, PauseCircle, PlayCircle, Archive } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import { statusLabel } from '@/components/admin/challenges/challengeMeta';

// Challenge status in the admin dialog, by lifecycle mode (server:
// ChallengeCatalog status_auto, StatusAutomationService, LifecycleMonitor):
//   automatic       the server moves it on from its dates; readiness's critical
//                   requirements must pass first.
//   approval_gated  as automatic, and it also waits for every human sign-off
//                   for the next stage. Host-run challenges always work this way.
//   manual          an administrator sets the status; readiness, voting
//                   integrity, scoring and result approval rules still apply.
// The admin sees where it is, what happens next and what it waits for; the
// only hand actions on an automatic challenge are the exceptions (hold in
// Draft, release, archive), each with a reason. Pausing is Public availability.

const MODES = [
  { value: 'automatic', label: 'Automatic', help: 'Moves on from its dates once readiness passes.' },
  { value: 'approval_gated', label: 'Approval-gated automatic', help: 'As automatic, and also waits for every human sign-off for the next stage.' },
  { value: 'manual', label: 'Manual', help: 'An administrator sets the status. Safety, integrity and approval rules still apply.' },
];
const NEXT_TEXT = {
  active: 'Opens for entries',
  voting: 'Entries close and voting continues',
  judging: 'Voting closes and the judges score the entries',
  completed: 'Results are published and the challenge finishes',
};
const EVENT_TEXT = {
  advanced: 'Moved automatically',
  held_in_draft: 'Held in Draft',
  resumed: 'Released',
  archived: 'Archived',
  automatic_on: 'Switched to automatic management',
  automatic_off: 'Switched to manual',
  mode_changed: 'Lifecycle mode changed',
  admin_stage_change: 'Moved by an admin',
};

const when = (iso, tz) => (iso ? new Date(iso).toLocaleString('en-AU', {
  weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit',
  ...(tz ? { timeZone: tz, timeZoneName: 'short' } : {}),
}) : '');

export default function StatusControl({ full, values, set, editing, readOnly, reference, onUpdated, manualOnly }) {
  const [busy, setBusy] = useState('');
  const [error, setError] = useState('');
  const [report, setReport] = useState(null);
  const [preview, setPreview] = useState(null);
  const sched = full?.status_schedule || {};
  const host = !!sched.host;
  const savedMode = host ? 'approval_gated' : (sched.mode || 'manual');
  const mode = manualOnly ? 'manual' : (host ? 'approval_gated' : values.status_mode);
  const tz = full?.time_zone || values.time_zone || '';
  const id = full?.id;

  // What it is waiting for, from the server's lifecycle monitor.
  useEffect(() => {
    if (!editing || !id || manualOnly) return undefined;
    let cancelled = false;
    adminChallengeApi.lifecycleReport({ challengeId: id })
      .then((r) => { if (!cancelled) setReport(r); })
      .catch(() => { if (!cancelled) setReport(null); });
    return () => { cancelled = true; };
  }, [editing, id, manualOnly, full?.status, full?.updated_date]);

  // Changing the mode of a saved challenge: what that would find and do.
  useEffect(() => {
    if (!editing || !id || host || manualOnly || mode === savedMode) { setPreview(null); return undefined; }
    let cancelled = false;
    setPreview({ loading: true });
    adminChallengeApi.lifecyclePreview({ challengeId: id, mode })
      .then((p) => { if (!cancelled) setPreview(p); })
      .catch((e) => { if (!cancelled) setPreview({ error: e.message }); });
    return () => { cancelled = true; };
  }, [editing, id, host, manualOnly, mode, savedMode]);

  // Exceptions act at once, apart from Save, so they are never mixed into an
  // unrelated edit.
  const act = async (key, params, ask) => {
    let status_reason;
    if (ask) {
      status_reason = (window.prompt(ask) || '').trim();
      if (!status_reason) return;
      if (status_reason.length < 5) { setError('Please give a reason of at least 5 characters; it is kept in the status history.'); return; }
    }
    setBusy(key);
    setError('');
    try {
      const d = await adminChallengeApi.updateChallenge({ id, ...params, ...(status_reason ? { status_reason } : {}) });
      onUpdated?.(d?.challenge || d);
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy('');
    }
  };

  if (manualOnly) {
    return (
      <div className="sm:col-span-2">
        <label htmlFor="ch-status" className="mb-1 block text-sm font-semibold">Status</label>
        <select id="ch-status" className="c53-input" disabled={readOnly} value={values.status} onChange={(e) => set('status', e.target.value)}>
          {(reference?.statuses || ['draft']).map((s) => <option key={s} value={s}>{statusLabel(s)}</option>)}
        </select>
      </div>
    );
  }

  const leavingAuto = editing && savedMode !== 'manual' && mode === 'manual' && !host;
  const showLive = editing && mode === savedMode && mode !== 'manual';
  const held = sched.held;
  const hold = sched.hold;
  const history = (sched.history || []).slice(0, 6);

  return (
    <div className="space-y-3 sm:col-span-2">
      <fieldset>
        <legend className="mb-1 text-sm font-semibold">Lifecycle management</legend>
        {host ? (
          <p className="text-sm">Approval-gated automatic <span className="text-xs text-muted-foreground">(host-run: it moves on only when its approval gates and readiness pass)</span></p>
        ) : (
          <div className="grid gap-1.5 sm:grid-cols-3">
            {MODES.map((m) => (
              <label key={m.value} className={`flex cursor-pointer items-start gap-2 rounded-lg border p-2 text-sm ${mode === m.value ? 'border-primary bg-primary/5' : 'border-border'}`}>
                <input type="radio" name="status_mode" className="mt-0.5" disabled={readOnly} checked={mode === m.value} onChange={() => set('status_mode', m.value)} />
                <span><span className="font-semibold">{m.label}</span><span className="block text-xs text-muted-foreground">{m.help}</span></span>
              </label>
            ))}
          </div>
        )}
      </fieldset>

      {!editing && mode !== 'manual' && (
        <p className="text-xs text-muted-foreground">It is created as a Draft and opens by itself at the start date once {mode === 'approval_gated' ? 'readiness and every sign-off pass' : 'readiness passes'}.</p>
      )}

      {mode === 'manual' && (
        <div>
          <label htmlFor="ch-status" className="mb-1 block text-sm font-semibold">Status (set by hand)</label>
          <select id="ch-status" className="c53-input" disabled={readOnly} value={values.status} onChange={(e) => set('status', e.target.value)}>
            {(reference?.statuses || ['draft']).map((s) => <option key={s} value={s}>{statusLabel(s)}</option>)}
          </select>
        </div>
      )}

      {leavingAuto && (
        <div>
          <label htmlFor="ch-status_reason" className="mb-1 block text-sm font-semibold">Why switch to manual? <span className="font-normal text-muted-foreground">(required, kept in the history)</span></label>
          <textarea id="ch-status_reason" className="c53-input" rows={2} maxLength={500} value={values.status_reason} onChange={(e) => set('status_reason', e.target.value)}
            placeholder="e.g. Venue change: new dates not confirmed yet" />
        </div>
      )}

      {preview && (
        <div className="rounded-xl border border-primary/30 bg-primary/5 p-3 text-sm">
          <p className="font-semibold">If you save this change</p>
          {preview.loading && <p className="text-muted-foreground"><Loader2 className="mr-1 inline h-3.5 w-3.5 animate-spin" />Checking…</p>}
          {preview.error && <p className="text-destructive">{preview.error}</p>}
          {preview.effect && <p className="mt-1">{preview.effect}</p>}
          {preview.by_dates && <p className="text-xs text-muted-foreground">Status now {statusLabel(preview.status)}; its dates say {statusLabel(preview.by_dates)}.</p>}
          {(preview.schedule_problems || []).length > 0 && (
            <ul className="ml-5 mt-1 list-disc text-xs text-amber-700 dark:text-amber-300">{preview.schedule_problems.map((x) => <li key={x}>{x}</li>)}</ul>
          )}
          {(preview.outstanding || []).length > 0 && (
            <>
              <p className="mt-1 text-xs font-semibold">Outstanding before it can move on:</p>
              <ul className="ml-5 list-disc text-xs">{preview.outstanding.map((x) => <li key={x}>{x}</li>)}</ul>
            </>
          )}
          {(preview.unchanged || []).length > 0 && (
            <ul className="ml-5 mt-1 list-disc text-xs text-muted-foreground">{preview.unchanged.map((x) => <li key={x}>{x}</li>)}</ul>
          )}
        </div>
      )}

      {editing && (
        <div className="rounded-xl border border-border bg-muted/30 p-3">
          <p className="text-sm">
            Status now: <span className="font-bold">{statusLabel(full?.status)}</span>
            {report?.public_label && <span className="text-muted-foreground"> · visitors see “{report.public_label}”</span>}
          </p>
          {showLive && (hold ? (
            <p className="mt-1 flex items-start gap-1.5 text-sm text-amber-700 dark:text-amber-300">
              <PauseCircle className="mt-0.5 h-4 w-4 shrink-0" />
              <span>Held in Draft by {hold.by}{hold.at && <> on {when(hold.at, tz)}</>}: “{hold.reason}”. It will not open until released.</span>
            </p>
          ) : held ? null : sched.next_status ? (
            <p className="mt-1 flex items-start gap-1.5 text-sm">
              <CalendarClock className="mt-0.5 h-4 w-4 shrink-0 text-primary" />
              <span>Next: <span className="font-semibold">{NEXT_TEXT[sched.next_status] || statusLabel(sched.next_status)}</span> on {when(sched.next_at, tz)}.</span>
            </p>
          ) : null)}
          {held && !hold && (
            <div className="mt-2 rounded-lg bg-destructive/10 p-2 text-sm text-destructive">
              <p className="flex items-center gap-1.5 font-semibold"><AlertTriangle className="h-4 w-4" /> Due to move to {statusLabel(held.to)}, but it is waiting for:</p>
              <ul className="ml-6 mt-1 list-disc text-xs">{(held.blockers || []).slice(0, 8).map((b) => <li key={b}>{b}</li>)}</ul>
              <p className="mt-1 text-xs">It moves within a minute of these being resolved. Nothing is approved automatically.</p>
            </div>
          )}

          {report && (report.conditions || []).length > 0 && (
            <ul className="mt-2 space-y-0.5 text-xs">
              {report.conditions.map((c) => (
                <li key={c.key} className="flex items-start gap-1.5">
                  {c.met ? <CheckCircle2 className="mt-0.5 h-3.5 w-3.5 shrink-0 text-emerald-600" /> : <Circle className="mt-0.5 h-3.5 w-3.5 shrink-0 text-amber-600" />}
                  <span>{c.met ? c.label : (c.waiting || c.label)}</span>
                </li>
              ))}
            </ul>
          )}
          {report?.next_action && <p className="mt-2 text-sm"><span className="font-semibold">Next action:</span> {report.next_action}</p>}

          {error && <p role="alert" className="mt-2 text-sm text-destructive">{error}</p>}
          {showLive && !readOnly && !host && (
            <div className="mt-3 flex flex-wrap gap-2">
              {hold ? (
                <Button type="button" size="sm" disabled={!!busy} onClick={() => act('release', { status_auto: { mode: savedMode }, status_auto_resume: true })}>
                  {busy === 'release' ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <PlayCircle className="h-3.5 w-3.5" />} Release the hold
                </Button>
              ) : full?.status !== 'archived' && (
                <Button type="button" size="sm" variant="outline" disabled={!!busy}
                  onClick={() => act('hold', { status: 'draft' }, full?.status === 'draft'
                    ? 'Keep this challenge in Draft past its start date (pauses automatic progression). Why?'
                    : `Take this ${statusLabel(full?.status)} challenge back to Draft (private) and stop it moving on. Why?`)}>
                  {busy === 'hold' ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <PauseCircle className="h-3.5 w-3.5" />} Hold in Draft…
                </Button>
              )}
              {full?.status !== 'archived' && (
                <Button type="button" size="sm" variant="outline" disabled={!!busy}
                  onClick={() => act('archive', { status: 'archived' }, 'Archive this challenge (hidden everywhere, never moved again). Why?')}>
                  {busy === 'archive' ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Archive className="h-3.5 w-3.5" />} Archive…
                </Button>
              )}
            </div>
          )}
          {history.length > 0 && (
            <ul className="mt-3 space-y-0.5 border-t border-border pt-2 text-xs text-muted-foreground">
              {history.map((h) => (
                <li key={`${h.at}-${h.event}`}>
                  {when(h.at, tz)}: {EVENT_TEXT[h.event] || h.event}
                  {h.from && h.to && <> ({statusLabel(h.from)} → {statusLabel(h.to)})</>}
                  {h.by && h.by !== 'system' && <> by {h.by}</>}
                  {h.reason && h.event !== 'advanced' && <>: {h.reason}</>}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </div>
  );
}
