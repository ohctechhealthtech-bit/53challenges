import { useState } from 'react';
import { ChevronDown, ChevronRight } from 'lucide-react';
import { COLOUR_CLASSES, STATUS_COLOUR } from '@/lib/readinessApi';

/** A folded section: closed unless asked, so optional detail stays out of the way. */
export function Collapse({ title, hint, defaultOpen = false, children }) {
  const [open, setOpen] = useState(defaultOpen);
  return (
    <section className="rounded-xl border border-dashed border-border">
      <button type="button" onClick={() => setOpen((v) => !v)} aria-expanded={open}
        className="flex w-full items-center justify-between gap-2 px-4 py-3 text-left">
        <span className="flex items-center gap-2 text-sm font-semibold">
          {open ? <ChevronDown className="h-4 w-4" /> : <ChevronRight className="h-4 w-4" />} {title}
        </span>
        {hint && <span className="text-xs text-muted-foreground">{hint}</span>}
      </button>
      {open && <div className="space-y-4 border-t border-border p-4">{children}</div>}
    </section>
  );
}

export function StatusBadge({ status, label }) {
  const colour = STATUS_COLOUR[status] || 'grey';
  return (
    <span className={`inline-flex shrink-0 items-center rounded-full border px-2 py-0.5 text-[11px] font-bold ${COLOUR_CLASSES[colour]}`}>
      {label || status}
    </span>
  );
}

export function Pct({ value, size = 'lg' }) {
  const v = Number(value || 0);
  const colour = v >= 90 ? 'text-emerald-600' : v >= 60 ? 'text-amber-600' : 'text-red-600';
  return <span className={`font-heading font-extrabold ${size === 'lg' ? 'text-3xl' : 'text-lg'} ${colour}`}>{v}%</span>;
}

export function Bar({ value }) {
  const v = Math.max(0, Math.min(100, Number(value || 0)));
  const colour = v >= 90 ? 'bg-emerald-500' : v >= 60 ? 'bg-amber-500' : 'bg-red-500';
  return (
    <div className="h-1.5 w-full overflow-hidden rounded-full bg-muted">
      <div className={`h-full ${colour}`} style={{ width: `${v}%` }} />
    </div>
  );
}

export function Field({ label, hint, children }) {
  return (
    <label className="block">
      <span className="mb-1 block text-xs font-bold uppercase tracking-wide text-muted-foreground">{label}</span>
      {children}
      {hint && <span className="mt-1 block text-xs text-muted-foreground">{hint}</span>}
    </label>
  );
}

export function Panel({ title, children, right }) {
  return (
    <section className="rounded-xl border border-border bg-card p-4">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-heading text-sm font-bold">{title}</h3>
        {right}
      </div>
      {children}
    </section>
  );
}

export function Stat({ label, value, tone }) {
  return (
    <div className="rounded-lg border border-border bg-background px-3 py-2">
      <div className="text-[11px] font-bold uppercase tracking-wide text-muted-foreground">{label}</div>
      <div className={`font-heading text-base font-bold ${tone || ''}`}>{value}</div>
    </div>
  );
}
