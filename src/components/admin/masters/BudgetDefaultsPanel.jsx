import { useEffect, useState } from 'react';
import { Loader2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import { STANDARD_BUDGET, defaultPrizes } from '@/lib/challengeDefaults';

const toForm = (d) => ({
  budget: String(((d?.prize_budget_cents ?? STANDARD_BUDGET.prize_budget_cents) / 100)),
  first: String(d?.split_first ?? 100),
  second: String(d?.split_second ?? 0),
  third: String(d?.split_third ?? 0),
  funded_by: d?.funded_by || STANDARD_BUDGET.funded_by,
});

/**
 * The standard prize budget every new challenge starts with, split between
 * 1st, 2nd and 3rd place. The challenge form fills its prizes from this;
 * each challenge can still change them.
 */
export default function BudgetDefaultsPanel({ defaults, onReload }) {
  const [f, setF] = useState(() => toForm(defaults));
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState('');
  useEffect(() => { setF(toForm(defaults)); }, [defaults]);

  const asDefaults = {
    prize_budget_cents: Math.round((Number(f.budget) || 0) * 100),
    split_first: Number(f.first) || 0,
    split_second: Number(f.second) || 0,
    split_third: Number(f.third) || 0,
    funded_by: f.funded_by,
  };
  const total = asDefaults.split_first + asDefaults.split_second + asDefaults.split_third;
  const preview = defaultPrizes(asDefaults);

  const save = async () => {
    setBusy(true);
    setMsg('');
    try {
      await adminChallengeApi.mastersDefaultsUpdate({ defaults: asDefaults });
      setMsg('Saved. New challenges start with these prizes.');
      onReload();
    } catch (e) { setMsg(e.message); } finally { setBusy(false); }
  };

  const input = 'mt-1 w-full rounded-lg border border-input bg-white/5 px-3 py-2 text-sm';
  return (
    <section className="mt-6 rounded-2xl border border-border bg-card p-5">
      <h3 className="font-heading text-lg font-bold">Challenge budget</h3>
      <p className="text-sm text-muted-foreground">
        The prize money every new challenge starts with. Each challenge can still change its own prizes.
      </p>
      <div className="mt-4 grid gap-3 sm:grid-cols-5">
        <label className="text-xs font-semibold sm:col-span-1">Prize budget (A$)
          <input id="budget-total" type="number" min="0" step="1" value={f.budget} onChange={(e) => setF({ ...f, budget: e.target.value })} className={input} />
        </label>
        <label className="text-xs font-semibold">1st place %
          <input id="budget-first" type="number" min="0" max="100" value={f.first} onChange={(e) => setF({ ...f, first: e.target.value })} className={input} />
        </label>
        <label className="text-xs font-semibold">2nd place %
          <input id="budget-second" type="number" min="0" max="100" value={f.second} onChange={(e) => setF({ ...f, second: e.target.value })} className={input} />
        </label>
        <label className="text-xs font-semibold">3rd place %
          <input id="budget-third" type="number" min="0" max="100" value={f.third} onChange={(e) => setF({ ...f, third: e.target.value })} className={input} />
        </label>
        <label className="text-xs font-semibold">Paid for by
          <input id="budget-funded" value={f.funded_by} onChange={(e) => setF({ ...f, funded_by: e.target.value })} className={input} />
        </label>
      </div>
      <p className="mt-3 text-sm">
        {total !== 100
          ? <span className="text-destructive">The shares add up to {total}%; they must add up to 100%.</span>
          : preview.length
            ? <>New challenges get: {preview.map((p) => `${p.label} $${(p.amount_cents / 100).toFixed(2)}`).join(', ')}, paid for by {asDefaults.funded_by || '53 Challenges'}.</>
            : 'New challenges start with no prizes.'}
      </p>
      <div className="mt-3 flex items-center gap-3">
        <Button size="sm" disabled={busy || total !== 100} onClick={save}>
          {busy && <Loader2 className="h-4 w-4 animate-spin" />} Save budget
        </Button>
        {msg && <span className="text-sm">{msg}</span>}
      </div>
    </section>
  );
}
