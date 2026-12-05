import { Plus, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { money, toCents } from '@/lib/readinessApi';

/**
 * A small table editor for a list of objects. Column types: text, number,
 * money (shown in dollars, stored as integer cents), select, checkbox, date,
 * list (comma separated).
 *
 * To keep each table readable: `intro` says in one line what the table is
 * for, a column's `hint` sits under its heading, `empty` is shown while there
 * are no rows, and `rowNote(row)` adds a worked-out last column (a score, a
 * total) so nobody has to calculate it in their head.
 */
export default function RowsEditor({
  rows = [], columns, onChange, addLabel = 'Add', blank = {}, disabled, intro, empty, rowNote, noteLabel,
}) {
  const set = (i, key, v) => onChange(rows.map((r, j) => (j === i ? { ...r, [key]: v } : r)));
  return (
    <div className="space-y-2">
      {intro && <p className="text-xs text-muted-foreground">{intro}</p>}
      {rows.length > 0 ? (
        <div className="overflow-x-auto rounded-lg border border-border">
          <table className="w-full text-xs">
            <thead className="bg-muted/50">
              <tr className="text-left align-bottom text-muted-foreground">
                {columns.map((c) => (
                  <th key={c.key} className="px-2 py-1.5 font-bold" style={c.width ? { width: c.width } : undefined}>
                    {c.label}
                    {c.hint && <span className="block text-[10px] font-normal normal-case">{c.hint}</span>}
                  </th>
                ))}
                {rowNote && <th className="px-2 py-1.5 font-bold">{noteLabel || ''}</th>}
                <th className="w-8" />
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {rows.map((r, i) => (
                <tr key={i}>
                  {columns.map((c) => (
                    <td key={c.key} className="px-1.5 py-1 align-top">
                      <Cell col={c} value={r[c.key]} disabled={disabled} onChange={(v) => set(i, c.key, v)} />
                    </td>
                  ))}
                  {rowNote && <td className="px-2 py-1 align-middle">{rowNote(r)}</td>}
                  <td className="px-1 align-middle">
                    <button type="button" disabled={disabled} aria-label="Remove row" title="Remove row" onClick={() => onChange(rows.filter((_, j) => j !== i))}
                      className="rounded p-1 text-muted-foreground hover:bg-muted hover:text-red-600">
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        empty && <p className="rounded-lg border border-dashed border-border px-3 py-2 text-xs text-muted-foreground">{empty}</p>
      )}
      <Button type="button" size="sm" variant="outline" disabled={disabled} onClick={() => onChange([...rows, { ...blank }])}>
        <Plus className="h-3.5 w-3.5" /> {addLabel}
      </Button>
    </div>
  );
}

function Cell({ col, value, onChange, disabled }) {
  const cls = 'c53-input !py-1 !text-xs';
  if (col.type === 'checkbox') {
    return <input type="checkbox" className="mt-1.5 h-4 w-4" disabled={disabled} checked={!!value} onChange={(e) => onChange(e.target.checked)} aria-label={col.label} />;
  }
  if (col.type === 'select') {
    return (
      <select className={cls} disabled={disabled} value={value ?? ''} onChange={(e) => onChange(e.target.value)} aria-label={col.label}>
        {col.options.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
      </select>
    );
  }
  if (col.type === 'money') {
    return (
      <input key={value ?? ''} className={cls} inputMode="decimal" disabled={disabled} placeholder="0.00" aria-label={col.label}
        defaultValue={value ? (Number(value) / 100).toFixed(2) : ''}
        onBlur={(e) => onChange(toCents(e.target.value))} title={money(value)} />
    );
  }
  if (col.type === 'number') {
    return (
      <input className={cls} type="number" min={col.min ?? 0} max={col.max} disabled={disabled} placeholder={col.placeholder} aria-label={col.label}
        value={value ?? ''} onChange={(e) => {
          if (e.target.value === '') { onChange(''); return; }
          let n = Number(e.target.value);
          if (col.max != null) n = Math.min(col.max, n);
          if (col.min != null) n = Math.max(col.min, n);
          onChange(n);
        }} />
    );
  }
  if (col.type === 'list') {
    return (
      <input key={(value || []).join(',')} className={cls} disabled={disabled} placeholder={col.placeholder} aria-label={col.label}
        defaultValue={(value || []).join(', ')}
        onBlur={(e) => onChange(e.target.value.split(',').map((s) => s.trim()).filter(Boolean))} />
    );
  }
  if (col.type === 'date') {
    return <input className={cls} type="date" disabled={disabled} value={value || ''} onChange={(e) => onChange(e.target.value)} aria-label={col.label} />;
  }
  return <input className={cls} disabled={disabled} value={value ?? ''} placeholder={col.placeholder} onChange={(e) => onChange(e.target.value)} aria-label={col.label} />;
}
