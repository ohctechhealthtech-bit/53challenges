import { useState } from 'react';
import { Loader2, PlayCircle } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { money, readinessApi } from '@/lib/readinessApi';
import RowsEditor from './RowsEditor';
import RequirementList from './RequirementList';
import { Field, Panel, Stat } from './ReadinessBits';

// The readiness parts of the challenge wizard. Each section edits one part
// of the challenge's `readiness` settings block and shows the calculator
// results and requirement statuses the server worked out from it.

const num = (v, d = '') => (v === undefined || v === null ? d : v);
const calc = (report, k) => report?.calculators?.[k] || {};

function SaveFirst() {
  return <p className="rounded-lg bg-muted p-2 text-xs text-muted-foreground">Save the challenge first to use this.</p>;
}

// ─────────────────────────────── structure ────────────────────────────────

export function StructureReadiness({ r, setR, report, challengeId, onReport, disabled }) {
  return (
    <div className="space-y-4">
      <StructureFormat r={r} setR={setR} disabled={disabled} />
      <RequirementList report={report} categories={['structure']} challengeId={challengeId} onChanged={onReport} readOnly={disabled} />
    </div>
  );
}

export function ExpectedEntriesField({ r, setR, disabled }) {
  const s = r.structure || {};
  return (
    <Field label="Expected entries" hint="Drives the judge, staffing and finance calculators.">
      <input className="c53-input" type="number" min="0" disabled={disabled} value={num(s.expected_entries)} onChange={(e) => setR('structure', { ...s, expected_entries: Number(e.target.value) || 0 })} />
    </Field>
  );
}

export function StructureFormat({ r, setR, disabled, withEntries = true }) {
  const s = r.structure || {};
  const put = (k, v) => setR('structure', { ...s, [k]: v });
  return (
      <Panel title="Format">
        <div className="grid gap-3 sm:grid-cols-3">
          {withEntries && <ExpectedEntriesField r={r} setR={setR} disabled={disabled} />}
          <Field label="Delivery">
            <select className="c53-input" disabled={disabled} value={s.venue_type || 'virtual'} onChange={(e) => put('venue_type', e.target.value)}>
              <option value="virtual">Virtual (online only)</option>
              <option value="in_person">In person</option>
              <option value="hybrid">Hybrid</option>
            </select>
          </Field>
          {(s.venue_type === 'in_person' || s.venue_type === 'hybrid') && (
            <Field label="Venue">
              <input className="c53-input" disabled={disabled} value={s.venue?.name || ''} onChange={(e) => put('venue', { ...(s.venue || {}), name: e.target.value })} />
            </Field>
          )}
        </div>
        <label className="mt-3 flex items-start gap-2 text-sm">
          <input type="checkbox" className="mt-1" disabled={disabled} checked={!!s.chance_element} onChange={(e) => put('chance_element', e.target.checked)} />
          <span>Winners involve an element of chance (a draw). <span className="text-muted-foreground">Triggers trade promotion permit checks.</span></span>
        </label>
      </Panel>
  );
}

export function StructureRounds({ r, setR, disabled }) {
  const s = r.structure || {};
  const put = (k, v) => setR('structure', { ...s, [k]: v });
  return (
      <Panel title="Rounds" right={<span className="text-xs text-muted-foreground">One row = single round. Add rows for heats and finals.</span>}>
        <RowsEditor disabled={disabled} rows={s.rounds || []} onChange={(v) => put('rounds', v)} addLabel="Add round"
          empty="No rounds added: the challenge is judged in one round. Add rows only for heats and a final."
          blank={{ name: '', expected_entries: '', assessments_per_entry: 3, minutes_per_assessment: 5, judges: [] }}
          rowNote={(x) => {
            const h = (Number(x.expected_entries) || 0) * (Number(x.assessments_per_entry) || 0) * (Number(x.minutes_per_assessment) || 0) / 60;
            return h ? <span className="whitespace-nowrap font-semibold">{Math.ceil(h)} h</span> : <span className="text-muted-foreground">—</span>;
          }}
          noteLabel="Judging time"
          columns={[
            { key: 'name', label: 'Round name', placeholder: 'e.g. State heats' },
            { key: 'expected_entries', label: 'Entries', hint: 'expected in this round', type: 'number', placeholder: '100' },
            { key: 'assessments_per_entry', label: 'Judges', hint: 'scoring each entry', type: 'number', min: 1, max: 20 },
            { key: 'minutes_per_assessment', label: 'Minutes', hint: 'per entry, per judge', type: 'number', min: 1, max: 120 },
            { key: 'judges', label: 'Judges\' emails', hint: 'comma separated (optional)', type: 'list', placeholder: 'a@x.com, b@x.com' },
          ]} />
      </Panel>
  );
}

// ──────────────────────────────── judging ─────────────────────────────────

export function JudgingReadiness({ r, setR, report, challengeId, onReport, disabled }) {
  return (
    <div className="space-y-4">
      <WorkloadCalculator r={r} setR={setR} report={report} disabled={disabled} />
      <RequirementList report={report} categories={['judging']} challengeId={challengeId} onChanged={onReport} readOnly={disabled} />
    </div>
  );
}

// Minimum judges is worked out on the server from these inputs whether or not
// this panel is shown; the panel only lets an admin change them.
export function WorkloadCalculator({ r, setR, report, disabled, title = 'Workload calculator' }) {
  const j = r.judging || {};
  const putJ = (k, v) => setR('judging', { ...j, [k]: v });
  const w = calc(report, 'judge_workload');
  return (
      <Panel title={title}>
        <div className="grid gap-3 sm:grid-cols-4">
          <Field label="Assessments per entry"><input className="c53-input" type="number" min="1" disabled={disabled} value={num(j.assessments_per_entry, 3)} onChange={(e) => putJ('assessments_per_entry', Number(e.target.value) || 1)} /></Field>
          <Field label="Minutes per assessment"><input className="c53-input" type="number" min="1" disabled={disabled} value={num(j.minutes_per_assessment, 5)} onChange={(e) => putJ('minutes_per_assessment', Number(e.target.value) || 1)} /></Field>
          <Field label="Contingency %"><input className="c53-input" type="number" min="0" disabled={disabled} value={num(j.contingency_pct, 20)} onChange={(e) => putJ('contingency_pct', Number(e.target.value) || 0)} /></Field>
          <Field label="Hours per judge"><input className="c53-input" type="number" min="1" disabled={disabled} value={num(j.hours_per_judge, 30)} onChange={(e) => putJ('hours_per_judge', Number(e.target.value) || 1)} /></Field>
        </div>
        <div className="mt-3 grid grid-cols-3 gap-2">
          <Stat label="Assessments" value={w.assessments ?? '—'} />
          <Stat label="Judging hours" value={w.hours ?? '—'} />
          <Stat label="Minimum judges" value={w.min_judges ?? '—'} tone="text-primary" />
        </div>
        <p className="mt-2 text-xs text-muted-foreground">{w.entries ?? 0} entries × {w.assessments_per_entry} × {w.minutes_per_assessment} min ÷ 60 × (1 + {w.contingency_pct}%) ÷ {w.hours_per_judge} h, rounded up.</p>
      </Panel>
  );
}

// ──────────────────────────────── finance ─────────────────────────────────

export function FinanceReadiness({ r, setR, report, challengeId, onReport, disabled, entryFee }) {
  return (
    <div className="space-y-4">
      <FinancePrizes r={r} setR={setR} disabled={disabled} />
      <FinanceBudget r={r} setR={setR} disabled={disabled} />
      <FinanceProjection report={report} />
      <RequirementList report={report} categories={['finance']} challengeId={challengeId} onChanged={onReport} readOnly={disabled}
        hideNotApplicable={Number(entryFee) === 0} />
    </div>
  );
}

/** Paid entries and expenses: only needed for a budget projection. */
export function FinanceBudget({ r, setR, disabled }) {
  const f = r.finance || {};
  const put = (k, v) => setR('finance', { ...f, [k]: v });
  return (
      <Panel title="Budget" right={<span className="text-xs text-muted-foreground">All amounts in cents internally; no tax rate is assumed.</span>}>
        <Field label="Paying entries you expect (budget estimate only, not a limit; blank = expected entries)">
          <input className="c53-input sm:max-w-xs" type="number" min="0" disabled={disabled} value={num(f.paid_entries)} onChange={(e) => put('paid_entries', e.target.value === '' ? undefined : Number(e.target.value))} />
        </Field>
        <div className="mt-3">
            <span className="mb-1 block text-xs font-bold uppercase text-muted-foreground">Expenses</span>
            <RowsEditor disabled={disabled} rows={f.expenses || []} onChange={(v) => put('expenses', v)} addLabel="Add expense"
              empty="No costs added. Add anything you will pay for (judges' fees, printing, postage)."
              blank={{ label: '', amount_cents: 0 }}
              columns={[{ key: 'label', label: 'What it is for', placeholder: 'e.g. Trophy engraving' }, { key: 'amount_cents', label: 'Cost (A$)', type: 'money', width: '8rem' }]} />
        </div>
      </Panel>
  );
}

export function FinancePrizes({ r, setR, disabled }) {
  const f = r.finance || {};
  const put = (k, v) => setR('finance', { ...f, [k]: v });
  return (
      <Panel title="Prizes and sponsorship">
        <div className="space-y-3">
          <div>
            <span className="mb-1 block text-xs font-bold uppercase text-muted-foreground">Prizes</span>
            <RowsEditor disabled={disabled} rows={f.prizes || []} onChange={(v) => put('prizes', v)} addLabel="Add prize"
              intro="A prize is only advertised once whoever pays for it has confirmed in writing."
              empty="No prizes yet. A challenge can run without prizes."
              blank={{ label: '', amount_cents: 0, type: 'cash', funding_status: 'pending', funding_source: '' }}
              rowNote={(x) => (x.funding_status === 'confirmed'
                ? <span className="whitespace-nowrap font-semibold text-emerald-700">Can advertise</span>
                : <span className="whitespace-nowrap text-amber-700">Not yet</span>)}
              noteLabel="Advertise?"
              columns={[
                { key: 'label', label: 'Prize', placeholder: 'e.g. 1st place' },
                { key: 'amount_cents', label: 'Worth (A$)', type: 'money', width: '7rem' },
                { key: 'type', label: 'Money or item', type: 'select', options: [['cash', 'Money'], ['non_cash', 'Item / voucher']] },
                { key: 'funding_source', label: 'Paid for by', placeholder: 'e.g. 53 Challenges' },
                { key: 'funding_status', label: 'Payer agreed?', type: 'select', options: [['pending', 'Not yet'], ['confirmed', 'Yes, in writing']] },
              ]} />
          </div>
          <div>
            <span className="mb-1 block text-xs font-bold uppercase text-muted-foreground">Sponsorship</span>
            <RowsEditor disabled={disabled} rows={f.sponsorships || []} onChange={(v) => put('sponsorships', v)} addLabel="Add sponsor"
              intro="Only signed sponsorship counts as money in, or can be named publicly."
              empty="No sponsors. Optional."
              blank={{ name: '', amount_cents: 0, status: 'pending' }}
              columns={[
                { key: 'name', label: 'Sponsor', placeholder: 'Company name' },
                { key: 'amount_cents', label: 'Giving (A$)', type: 'money', width: '7rem' },
                { key: 'status', label: 'Signed?', type: 'select', options: [['pending', 'Not yet'], ['confirmed', 'Yes, signed']] },
              ]} />
          </div>
        </div>
      </Panel>
  );
}

export function FinanceProjection({ report }) {
  const c = calc(report, 'finance');
  return (
      <Panel title="Projection">
        <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          <Stat label="Net entry fees" value={money(c.net_fee_cents)} />
          <Stat label="Confirmed sponsorship" value={money(c.confirmed_sponsorship_cents)} />
          <Stat label="Total costs" value={money(c.total_cost_cents)} />
          <Stat label="Projected net" value={money(c.projected_net_cents)} tone={(c.projected_net_cents || 0) < 0 ? 'text-red-700' : 'text-emerald-700'} />
          <Stat label="Break-even entries" value={c.break_even_entries ?? 'n/a'} />
          <Stat label="Prize funding" value={`${money(c.confirmed_prize_funding_cents)} of ${money(c.prize_total_cents)}`} tone={c.prize_funding_covered ? 'text-emerald-700' : 'text-red-700'} />
          <Stat label="Pending sponsorship (not secured)" value={money(c.pending_sponsorship_cents)} />
          <Stat label="Tax on fees" value={c.tax_status === 'configured' ? money(c.tax_on_fees_cents) : 'not configured'} />
        </div>
      </Panel>
  );
}

// ───────────────────────────────── legal ──────────────────────────────────

export function LegalReadiness({ report, challengeId, onReport, disabled }) {
  return (
    <div className="space-y-4">
      <LegalPolicies challengeId={challengeId} onReport={onReport} disabled={disabled} />
      <RequirementList report={report} categories={['legal']} challengeId={challengeId} onChanged={onReport} readOnly={disabled} />
    </div>
  );
}

export function RiskRegister({ r, setR, disabled }) {
  const l = r.legal || {};
  return (
      <Panel title="Risk register" right={<span className="text-xs text-muted-foreground">Score = likelihood × impact (1–5 each); 15+ is critical.</span>}>
        <RowsEditor disabled={disabled} rows={l.risks || []} onChange={(v) => setR('legal', { ...l, risks: v })} addLabel="Add risk"
          intro="What could go wrong, how likely and how bad (1 = low, 5 = high), and what you will do about it."
          empty="No risks listed. Optional, but worth a minute: Suggest with AI can draft the usual ones."
          blank={{ title: '', likelihood: 1, impact: 1, mitigation: '', residual_likelihood: '', residual_impact: '', owner: '' }}
          rowNote={(x) => {
            const before = (Number(x.likelihood) || 0) * (Number(x.impact) || 0);
            const after = (Number(x.residual_likelihood) || 0) * (Number(x.residual_impact) || 0);
            const tone = (n) => (n >= 15 ? 'bg-red-500/15 text-red-700' : n >= 8 ? 'bg-amber-500/15 text-amber-700' : 'bg-emerald-500/15 text-emerald-700');
            return (
              <span className="flex items-center gap-1 whitespace-nowrap">
                <span className={`rounded px-1.5 py-0.5 font-bold ${tone(before)}`}>{before || '—'}</span>
                {after > 0 && <>→<span className={`rounded px-1.5 py-0.5 font-bold ${tone(after)}`}>{after}</span></>}
              </span>
            );
          }}
          noteLabel="Score"
          columns={[
            { key: 'title', label: 'What could go wrong', placeholder: 'e.g. Inappropriate image uploaded' },
            { key: 'likelihood', label: 'How likely', hint: '1–5', type: 'number', min: 1, max: 5, width: '4.5rem' },
            { key: 'impact', label: 'How bad', hint: '1–5', type: 'number', min: 1, max: 5, width: '4.5rem' },
            { key: 'mitigation', label: 'What we\'ll do', placeholder: 'e.g. Every entry moderated before it shows' },
            { key: 'residual_likelihood', label: 'Likely after', hint: '1–5', type: 'number', min: 1, max: 5, width: '4.5rem' },
            { key: 'residual_impact', label: 'Bad after', hint: '1–5', type: 'number', min: 1, max: 5, width: '4.5rem' },
            { key: 'owner', label: 'Who handles it', placeholder: 'e.g. Moderator' },
          ]} />
      </Panel>
  );
}

export function LegalPolicies({ challengeId, onReport, disabled }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const accept = async () => {
    setBusy(true);
    setError('');
    try { onReport?.(await readinessApi.acceptPolicy(challengeId, 'host_agreement')); } catch (e) { setError(e.message); } finally { setBusy(false); }
  };
  return (
      <Panel title="Policies, insurance and compliance">
        <p className="text-xs text-muted-foreground">
          Insurance, policies and the child-safety configuration are platform records this challenge inherits (Admin → Readiness → Platform register).
          Legal review, the promoter appointment and permits live in <a className="font-semibold text-primary hover:underline" href="/compliance-gate">Compliance</a>.
          Readiness never certifies compliance itself: these items are satisfied only by a person's recorded decision.
        </p>
        {challengeId && (
          <Button size="sm" variant="outline" className="mt-2" disabled={busy || disabled} onClick={accept}>Record host agreement acceptance</Button>
        )}
        {error && <p className="mt-2 text-xs text-red-700">{error}</p>}
      </Panel>
  );
}

// ─────────────────────────────── technical ────────────────────────────────

export function TechnicalReadiness({ report, challengeId, onReport, disabled, withList = true }) {
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const run = async () => {
    setBusy(true);
    setError('');
    try {
      const res = await readinessApi.runChecks(challengeId);
      setResult(res.checks);
      onReport?.(res.report);
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className="space-y-4">
      <Panel title="Readiness checks" right={challengeId && (
        <Button size="sm" disabled={busy || disabled} onClick={run}>
          {busy ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <PlayCircle className="h-3.5 w-3.5" />} Run Readiness Checks
        </Button>
      )}>
        <p className="text-xs text-muted-foreground">
          Real checks against the live system: database, storage, entry flow (dry run), payments (keys only — no charge), email (configuration only — nothing sent),
          video storage and the voting window. Results expire after 7 days or as soon as dates, fees, entry types or voting change.
        </p>
        {!challengeId && <SaveFirst />}
        {error && <p className="mt-2 text-xs text-red-700">{error}</p>}
        {result && (
          <ul className="mt-2 space-y-1 text-xs">
            {result.map((c) => (
              <li key={c.check} className={c.passed ? 'text-emerald-700' : 'text-red-700'}>{c.passed ? '✓' : '✗'} <b>{c.check.replace(/_/g, ' ')}</b>: {c.detail}</li>
            ))}
          </ul>
        )}
      </Panel>
      {withList && <RequirementList report={report} categories={['technical']} challengeId={challengeId} onChanged={onReport} readOnly={disabled} />}
    </div>
  );
}

// ─────────────────────────────── marketing ────────────────────────────────

export function MarketingReadiness({ r, report, challengeId, onReport, disabled }) {
  return (
    <div className="space-y-4">
      <ForecastPanel report={report} r={r} />
      <RequirementList report={report} categories={['marketing']} challengeId={challengeId} onChanged={onReport} readOnly={disabled} />
    </div>
  );
}

/** Read-only: the forecast uses the stored rates (8% and 60% unless set). */
export function ForecastPanel({ report, r }) {
  const fc = calc(report, 'forecast');
  const visit = num(r?.forecast?.visit_to_registration_pct, 8);
  const submit = num(r?.forecast?.registration_to_submission_pct, 60);
  return (
      <Panel title="Registration forecast" right={<span className="rounded bg-amber-500/15 px-2 py-0.5 text-[11px] font-bold text-amber-700">FORECAST</span>}>
        <p className="text-xs text-muted-foreground">Assumes {visit}% of visitors register and {submit}% of those submit. {fc.label}</p>
        <div className="mt-2 grid grid-cols-3 gap-2">
          <Stat label="Forecast visits" value={fc.forecast_visits ?? '—'} />
          <Stat label="Forecast registrations" value={fc.forecast_registrations ?? '—'} />
          <Stat label="Actual submissions" value={fc.actual_submissions ?? 0} />
        </div>
        {(fc.curve || []).length > 0 && (
          <div className="mt-3 flex h-20 items-end gap-0.5" aria-label="Forecast cumulative registrations by week">
            {fc.curve.map((p) => (
              <div key={p.date} title={`${p.date}: ${p.forecast_cumulative_registrations} (forecast)`} className="flex-1 rounded-t bg-amber-400/70"
                style={{ height: `${Math.max(4, (100 * p.forecast_cumulative_registrations) / Math.max(1, fc.forecast_registrations))}%` }} />
            ))}
          </div>
        )}
      </Panel>
  );
}

