import { useState } from 'react';
import { Loader2, Sparkles, Undo2 } from 'lucide-react';
import { base44 } from '@/api/base44Client';

/**
 * "Suggest with AI" for the Judges & Rules, Prizes & Fees, Launch checklist
 * and Planning tabs (Essentials has its own button).
 *
 * It only fills fields that are empty or still on the standard starting value,
 * shows what it filled, and can be undone in one click. It never touches a
 * decision that must be a person's: no sign-off is ticked, no prize, sponsor
 * or funding is marked confirmed, no judge or approver is named, no sponsor is added, the entry fee
 * is only changed when the admin presses "Use $X" (a break-even fee for a
 * paid challenge that loses money), and anything locked after launch is left
 * alone. Every suggestion lands in
 * the form for the admin to read before saving.
 */

const clamp = (n, lo, hi) => Math.max(lo, Math.min(hi, Math.round(Number(n) || 0)));
const blank = (v) => v === undefined || v === null || v === '';
const cents = (dollars) => clamp(Number(dollars) * 100, 0, 100000000);
const str = (v, max = 200) => String(v ?? '').trim().slice(0, max);

const TABS = {
  rules: {
    label: 'judging set-up',
    schema: {
      expected_entries: { type: 'integer' },
      judges_required: { type: 'integer' },
      judge_weight_percent: { type: 'integer' },
      finalists_count: { type: 'integer' },
      assessments_per_entry: { type: 'integer' },
      minutes_per_assessment: { type: 'integer' },
    },
    rules: `- expected_entries: a realistic number of entries for this theme, category and state (an online Australian community challenge).
- judges_required: usually 1; 2 or 3 only for large challenges.
- judge_weight_percent: share of the final score from judges, 50-90 (the public vote gets the rest). 70 is usual.
- finalists_count: 5 to 15.
- assessments_per_entry: judges scoring each entry, usually equal to judges_required. minutes_per_assessment: 2-10 depending on the entry type (longer for video and writing).`,
    apply: (res, v, locked) => {
      const patch = {};
      const r = v.readiness || {};
      const s = { ...(r.structure || {}) };
      const j = { ...(r.judging || {}) };
      const filled = [];
      if (blank(s.expected_entries) && res.expected_entries > 0) { s.expected_entries = clamp(res.expected_entries, 1, 100000); filled.push('expected entries'); }
      if (!locked && Number(v.judges_required) === 1 && res.judges_required) { patch.judges_required = clamp(res.judges_required, 1, 9); filled.push('judges required'); }
      if (!locked && Number(v.judge_weight) === 70 && Number(v.public_weight) === 30 && res.judge_weight_percent) {
        const w = clamp(res.judge_weight_percent, 50, 90);
        patch.judge_weight = w; patch.public_weight = 100 - w; filled.push('judge / public weights');
      }
      if (Number(v.finalists_count) === 10 && res.finalists_count) { patch.finalists_count = clamp(res.finalists_count, 1, 50); filled.push('finalists'); }
      if (blank(j.assessments_per_entry) && res.assessments_per_entry) { j.assessments_per_entry = clamp(res.assessments_per_entry, 1, 20); filled.push('judges per entry'); }
      if (blank(j.minutes_per_assessment) && res.minutes_per_assessment) { j.minutes_per_assessment = clamp(res.minutes_per_assessment, 1, 120); filled.push('minutes per entry'); }
      patch.readiness = { ...r, structure: s, judging: j };
      return { patch, filled };
    },
  },
  prizes: {
    label: 'prizes and costs',
    schema: {
      prizes: { type: 'array', items: { type: 'object', properties: { label: { type: 'string' }, value_dollars: { type: 'number' }, kind: { type: 'string', enum: ['cash', 'non_cash'] } } } },
      expenses: { type: 'array', items: { type: 'object', properties: { label: { type: 'string' }, cost_dollars: { type: 'number' } } } },
    },
    rules: `- prizes: 1 to 4 modest, suitable prizes (e.g. 1st, 2nd, People's Choice) in AUD for a community challenge of this size; kind cash or non_cash.
- expenses: 2 to 5 realistic running costs in AUD (e.g. judges' honoraria, trophies or certificates, postage, promotion).
- Never name a sponsor or say anything is confirmed.`,
    // Prizes and costs already filled: nothing to ask the AI, only the budget check.
    needsLlm: (v) => !((v.readiness?.finance?.prizes || []).length && (v.readiness?.finance?.expenses || []).length),
    apply: (res, v) => {
      const r = v.readiness || {};
      const f = { ...(r.finance || {}) };
      const filled = [];
      if (!(f.prizes || []).length && (res.prizes || []).length) {
        f.prizes = res.prizes.slice(0, 6).filter((p) => str(p.label)).map((p) => ({
          label: str(p.label, 80), amount_cents: cents(p.value_dollars), type: p.kind === 'non_cash' ? 'non_cash' : 'cash',
          funding_status: 'pending', funding_source: '',
        }));
        filled.push('prizes (funding left as "Not yet")');
      }
      if (!(f.expenses || []).length && (res.expenses || []).length) {
        f.expenses = res.expenses.slice(0, 8).filter((x) => str(x.label)).map((x) => ({ label: str(x.label, 80), amount_cents: cents(x.cost_dollars) }));
        filled.push('expected costs');
      }
      return { patch: { readiness: { ...r, finance: f } }, filled };
    },
  },
  check: {
    label: 'safety notes for entrants',
    schema: { safety_notes: { type: 'string' } },
    rules: `- safety_notes: 2 to 4 short, friendly lines for the people entering THIS challenge (shown on the entry form), e.g. keeping faces, names and locations of children out of entries, asking before including other people, staying safe while making the entry (roads, water, tools, animals) if the theme involves it. Plain sentences, one per line, no headings, under 400 characters.`,
    apply: (res, v) => {
      const text = str(res.safety_notes, 1000);
      if (str(v.safety_notes) || !text) return { patch: {}, filled: [] };
      return { patch: { safety_notes: text }, filled: ['safety notes'] };
    },
  },
};

/**
 * The entry fee that covers the costs, from the live projection: costs less
 * confirmed sponsorship, spread over the paid entries, plus the payment
 * processing (fixed + %), rounded up to the next 50c. Sponsors are never
 * suggested. null when there is nothing to fix (or a free challenge, which
 * 53 Challenges covers).
 */
export function breakEvenFee(values, report) {
  const f = report?.calculators?.finance;
  const fee = Number(values.entry_fee) || 0;
  if (!f || fee <= 0 || !(f.projected_net_cents < 0) || !(f.paid_entries > 0)) return null;
  const shortfall = (f.total_cost_cents || 0) - (f.confirmed_sponsorship_cents || 0);
  if (shortfall <= 0) return null;
  const perEntry = Math.ceil(shortfall / f.paid_entries);
  const bps = Number(f.fee_bps) || 0;
  const cents = Math.ceil((perEntry + (Number(f.fee_fixed_cents) || 0)) / (1 - bps / 10000));
  return { dollars: Math.ceil(cents / 50) / 2, entries: f.paid_entries, shortfall };
}

export default function TabAiSuggest({ tab, values, setValues, locked, disabled, report }) {
  const cfg = TABS[tab];
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState('');
  const [undo, setUndo] = useState(null);
  const [feeTip, setFeeTip] = useState(null);
  if (!cfg) return null;

  const run = async () => {
    setBusy(true);
    setNote('');
    setFeeTip(null);
    try {
      // Prizes & Fees: the budget is checked every time.
      const budgetNote = () => {
        if (tab !== 'prizes') return '';
        if (!(Number(values.entry_fee) > 0)) return ' Free to enter: 53 Challenges covers the costs, so the budget is fine.';
        const tip = breakEvenFee(values, report);
        setFeeTip(tip);
        return tip ? '' : ' The budget breaks even.';
      };
      if (cfg.needsLlm && !cfg.needsLlm(values)) {
        setNote(`Prizes and costs are already filled.${budgetNote()}`);
        return;
      }
      const context = {
        title: str(values.title || values.theme), theme: str(values.theme), description: str(values.description, 500),
        category: values.category, state: values.state || 'Nationwide', start: values.start_date, deadline: values.end_date,
        voting_closes: values.voting_end_date, age_divisions: values.age_divisions, entry_types: values.accepted_entry_types,
        entry_fee_aud: Number(values.entry_fee) || 0, expected_entries: values.readiness?.structure?.expected_entries,
      };
      const res = await base44.integrations.Core.InvokeLLM({
        prompt: `You help an admin set up a challenge on "53 Challenges", an Australian online creative-challenge platform where children, teens and adults enter and the public votes.

The challenge (context only, do not change it):
${JSON.stringify(context, null, 2)}

Today is ${new Date().toISOString().slice(0, 10)}. Suggest the ${cfg.label}:
${cfg.rules}
Keep every text short and plain. Return only the requested fields.`,
        response_json_schema: { type: 'object', properties: cfg.schema },
      });
      const { patch, filled } = cfg.apply(res || {}, values, locked);
      if (!filled.length) { setNote(`Nothing to fill: everything here is already set.${budgetNote()}`); return; }
      setUndo(values);
      setValues((p) => ({ ...p, ...patch }));
      setNote(`Filled: ${filled.join(', ')}. Check before saving.${tab === 'prizes' ? ' Press again to check the budget.' : ''}`);
    } catch (e) {
      setNote(e.message || 'Could not get suggestions.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="flex flex-wrap items-center gap-2 rounded-xl border border-primary/20 bg-primary/5 px-3 py-2">
      <button type="button" onClick={run} disabled={busy || disabled}
        className="inline-flex items-center gap-1.5 rounded-lg border border-primary/40 bg-primary/10 px-3 py-1.5 text-sm font-semibold text-primary hover:bg-primary/20 disabled:opacity-50">
        {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Sparkles className="h-4 w-4" />}
        {busy ? 'Thinking…' : `Suggest ${cfg.label} with AI`}
      </button>
      {!note && <span className="text-xs text-muted-foreground">Fills only what is empty or still standard. Nothing is confirmed for you.</span>}
      {note && <span className="text-xs">{note}</span>}
      {feeTip && (
        <span className="flex w-full flex-wrap items-center gap-2 text-xs">
          <span>
            Budget: this loses money. An entry fee of <b>${feeTip.dollars.toFixed(2)}</b> covers the
            {' '}{`$${(feeTip.shortfall / 100).toFixed(2)}`} of costs at {feeTip.entries} paid entries (after card fees).
          </span>
          <button type="button" className="rounded-md border border-primary/40 bg-primary/10 px-2 py-0.5 font-semibold text-primary hover:bg-primary/20"
            onClick={() => { setUndo(values); setValues((p) => ({ ...p, entry_fee: feeTip.dollars })); setFeeTip(null); setNote(`Entry fee set to $${feeTip.dollars.toFixed(2)}. Check before saving.`); }}>
            Use ${feeTip.dollars.toFixed(2)}
          </button>
        </span>
      )}
      {undo && !busy && (
        <button type="button" onClick={() => { setValues(undo); setUndo(null); setNote('Undone.'); }}
          className="inline-flex items-center gap-1 text-xs font-semibold text-primary hover:underline">
          <Undo2 className="h-3.5 w-3.5" /> Undo
        </button>
      )}
    </div>
  );
}
