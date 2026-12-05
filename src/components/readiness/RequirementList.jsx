import { useState } from 'react';
import { Lock, ShieldCheck } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { readinessApi } from '@/lib/readinessApi';
import { StatusBadge } from './ReadinessBits';

/**
 * The requirements of one or more categories, with sign-off for the items a
 * person must verify. Auto items show no sign-off button: they are decided
 * from data and checks alone. The server enforces who may sign what.
 */
export default function RequirementList({ report, categories, challengeId, onChanged, readOnly, hideNotApplicable }) {
  const [busy, setBusy] = useState('');
  const [error, setError] = useState('');
  const rows = (report?.requirements || []).filter((r) => (!categories || categories.includes(r.category))
    && !(hideNotApplicable && r.status === 'not_applicable'));
  if (!report) return null;

  const decide = async (r, decision) => {
    setError('');
    let note = '';
    let evidenceRef = '';
    if (decision === 'rejected') {
      note = window.prompt(`Why is "${r.title}" rejected?`) || '';
      if (!note) return;
    } else {
      evidenceRef = window.prompt(
        `Verify "${r.title}".\n\n${r.detail}\n\nEvidence reference (document, policy, permit or approval number)${r.statutory ? ' — required' : ''}:`,
      ) ?? null;
      if (evidenceRef === null) return;
    }
    setBusy(r.code);
    try {
      const rep = await readinessApi.verify(challengeId, r.code, decision, { note, evidenceRef });
      onChanged?.(rep);
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy('');
    }
  };

  return (
    <div className="space-y-1.5">
      {error && <p className="rounded-lg bg-red-500/10 p-2 text-xs text-red-700">{error}</p>}
      {rows.map((r) => {
        const signable = r.kind !== 'auto' && !['manually_verified', 'not_applicable'].includes(r.status);
        return (
          <div key={r.code} id={`req-${r.code}`} className={`rounded-lg border p-2.5 text-sm ${r.status === 'not_applicable' ? 'border-dashed border-border opacity-70' : 'border-border bg-background'}`}>
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div className="min-w-0 flex-1">
                <div className="flex flex-wrap items-center gap-1.5 font-semibold">
                  {r.title}
                  {r.critical && <span className="rounded bg-red-500/10 px-1 text-[10px] font-bold uppercase text-red-700">critical</span>}
                  {r.statutory && <span title="Statutory or safety control: cannot be overridden"><Lock className="h-3 w-3 text-muted-foreground" /></span>}
                  {r.restricted && <span title="Restricted: an administrator other than the host must sign off"><ShieldCheck className="h-3 w-3 text-muted-foreground" /></span>}
                </div>
                <p className="mt-0.5 text-xs text-muted-foreground">{r.detail}</p>
                {r.action && <p className="mt-0.5 text-xs"><b>Next:</b> {r.action}{r.due ? ` · due ${r.due}` : ''} · needed for {r.stage_label}</p>}
              </div>
              <div className="flex items-center gap-1.5">
                <StatusBadge status={r.status} label={r.status_label} />
                <span className="text-[10px] uppercase text-muted-foreground">{r.kind === 'auto' ? 'auto' : 'sign-off'}</span>
              </div>
            </div>
            {signable && !readOnly && challengeId && (
              <div className="mt-2 flex gap-1.5">
                <Button size="sm" variant="outline" disabled={!!busy} onClick={() => decide(r, 'verified')}>Verify</Button>
                <Button size="sm" variant="ghost" disabled={!!busy} onClick={() => decide(r, 'rejected')}>Reject</Button>
              </div>
            )}
          </div>
        );
      })}
    </div>
  );
}
