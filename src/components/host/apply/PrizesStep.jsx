/**
 * "What will the winners get?" — the standard 53 Challenges prize, or the
 * host's own prizes (place, value, money or item). Carried into the challenge
 * when an admin converts the request.
 */
import { Plus, Trash2, Trophy } from 'lucide-react';

const ROW = { label: '', amount: '', type: 'cash' };
const PLACES = ['1st Place', '2nd Place', '3rd Place', "People's Choice"];

export default function PrizesStep({ answers, set }) {
  const source = answers.prize_source || 'standard';
  const prizes = answers.prizes?.length ? answers.prizes : [{ ...ROW, label: '1st Place' }];
  const setRow = (i, k, v) => set('prizes', prizes.map((p, n) => (n === i ? { ...p, [k]: v } : p)));
  const input = 'w-full rounded-lg border border-input bg-background px-3 py-2 text-sm';

  return (
    <div className="space-y-4">
      <div className="grid gap-3 sm:grid-cols-2">
        {[
          ['standard', 'Use the standard prize', '53 Challenges pays the standard prize to the winner. Nothing to arrange.'],
          ['own', "We'll provide our own prizes", 'You fund the prizes and we show them on the challenge page.'],
        ].map(([v, title, note]) => (
          <button key={v} type="button" onClick={() => { set('prize_source', v); if (v === 'own' && !answers.prizes?.length) set('prizes', prizes); }}
            className={`rounded-xl border p-4 text-left transition ${source === v ? 'border-primary bg-primary/10 ring-2 ring-primary/30' : 'border-border hover:border-primary/50'}`}>
            <div className="flex items-center gap-2 font-semibold"><Trophy className="h-4 w-4 text-primary" /> {title}</div>
            <p className="mt-1 text-sm text-muted-foreground">{note}</p>
          </button>
        ))}
      </div>

      {source === 'own' && (
        <div className="space-y-2 rounded-xl border border-border p-4">
          {prizes.map((p, i) => (
            <div key={i} className="grid grid-cols-[1fr_7rem_7rem_auto] items-center gap-2">
              <input className={input} placeholder="e.g. 1st Place" value={p.label} maxLength={80}
                onChange={(e) => setRow(i, 'label', e.target.value)} aria-label="Prize" />
              <input className={input} type="number" min="0" step="1" placeholder="A$" value={p.amount}
                onChange={(e) => setRow(i, 'amount', e.target.value)} aria-label="Value in A$" />
              <select className={input} value={p.type} onChange={(e) => setRow(i, 'type', e.target.value)} aria-label="Money or item">
                <option value="cash">Money</option>
                <option value="non_cash">Item / voucher</option>
              </select>
              <button type="button" aria-label="Remove prize" disabled={prizes.length === 1}
                onClick={() => set('prizes', prizes.filter((_, n) => n !== i))}
                className="rounded-md p-2 text-muted-foreground hover:text-destructive disabled:opacity-30">
                <Trash2 className="h-4 w-4" />
              </button>
            </div>
          ))}
          {prizes.length < 6 && (
            <button type="button" onClick={() => set('prizes', [...prizes, { ...ROW, label: PLACES[prizes.length] || '' }])}
              className="inline-flex items-center gap-1 text-sm font-semibold text-primary hover:underline">
              <Plus className="h-4 w-4" /> Add prize
            </button>
          )}
          <p className="text-xs text-muted-foreground">Values in Australian dollars. Items and vouchers: give their retail value.</p>
        </div>
      )}
    </div>
  );
}
