import { AlertTriangle, CheckCircle2, Clock, Loader2, ShieldAlert } from 'lucide-react';
import { Bar, Pct, StatusBadge } from './ReadinessBits';

/**
 * The sticky readiness summary beside the wizard: overall %, verified and
 * pending counts, blockers, warnings, deadlines, next actions and the stage
 * the challenge may move to. Everything shown comes from the server's
 * evaluation; nothing is computed here.
 */
export default function ReadinessSummary({ report, loading, error, onJump, compact, notStarted }) {
  if (notStarted) {
    return (
      <aside className="space-y-3 rounded-xl border border-border bg-card p-4 text-sm" aria-label="Readiness summary">
        <div>
          <div className="text-[11px] font-bold uppercase tracking-wide text-muted-foreground">Readiness</div>
          <Pct value={0} />
        </div>
        <Bar value={0} />
        <p className="text-xs text-muted-foreground">
          Start with Essentials: title, theme, description and dates. Readiness is worked out as you fill the form in.
        </p>
      </aside>
    );
  }
  if (error) return <div className="rounded-xl border border-red-500/30 bg-red-500/5 p-3 text-xs text-red-700">{error}</div>;
  if (!report) {
    return (
      <div className="flex items-center gap-2 rounded-xl border border-border bg-card p-3 text-xs text-muted-foreground">
        <Loader2 className="h-3.5 w-3.5 animate-spin" /> Assessing readiness…
      </div>
    );
  }
  const blockers = report.blockers || [];
  const warnings = report.warnings || [];
  const upcoming = (report.deadlines || []).filter((d) => d.days_remaining >= 0).slice(0, 3);
  return (
    <aside className="space-y-3 rounded-xl border border-border bg-card p-4 text-sm" aria-label="Readiness summary">
      <div className="flex items-start justify-between gap-2">
        <div>
          <div className="text-[11px] font-bold uppercase tracking-wide text-muted-foreground">Readiness</div>
          <Pct value={report.overall_percent} />
        </div>
        {loading && <Loader2 className="h-4 w-4 animate-spin text-muted-foreground" />}
      </div>
      <Bar value={report.overall_percent} />
      <div className="grid grid-cols-3 gap-1.5 text-center text-xs">
        <div className="rounded-lg bg-emerald-500/10 py-1.5"><b className="block text-base text-emerald-700">{report.verified}</b>verified</div>
        <div className="rounded-lg bg-amber-500/10 py-1.5"><b className="block text-base text-amber-700">{report.pending_review}</b>pending</div>
        <div className="rounded-lg bg-red-500/10 py-1.5"><b className="block text-base text-red-700">{report.blocker_count}</b>blockers</div>
      </div>
      <div className="rounded-lg border border-border bg-background p-2 text-xs">
        <div>Now: <b>{report.current_stage_label}</b></div>
        <div>Ready for: <b className={report.can_advance ? 'text-emerald-700' : 'text-red-700'}>{report.permitted_stage_label}</b></div>
        {report.grandfathered && <div className="mt-1 text-amber-700">Grandfathered: already live before readiness; gates are advisory.</div>}
        {blockers.length > 0 && <div className="mt-1 text-muted-foreground">Only a suggestion: blockers are warnings. The real status is set in the Status box and moved on by the dates.</div>}
      </div>

      {!compact && blockers.length > 0 && (
        <div>
          <div className="mb-1 flex items-center gap-1 text-xs font-bold text-red-700"><ShieldAlert className="h-3.5 w-3.5" /> Blockers</div>
          <ul className="space-y-1">
            {blockers.map((b) => (
              <li key={b.code}>
                <button type="button" onClick={() => onJump?.(b.category)} className="group w-full rounded-md p-1 text-left text-xs hover:bg-muted/60">
                  <span className="flex items-start justify-between gap-2">
                    <span className="font-semibold group-hover:underline">{b.title} <span className="font-normal text-muted-foreground">· {b.stage_label}</span></span>
                    <StatusBadge status={b.status} label={b.status_label} />
                  </span>
                  {b.detail && <span className="mt-0.5 block text-[11px] text-muted-foreground">{b.detail}</span>}
                  {b.action && <span className="mt-0.5 block text-[11px] text-primary">How to fix: {b.action}</span>}
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}

      {!compact && (report.next_actions || []).length > 0 && (
        <div>
          <div className="mb-1 flex items-center gap-1 text-xs font-bold"><CheckCircle2 className="h-3.5 w-3.5" /> Next actions</div>
          <ol className="list-decimal space-y-0.5 pl-4 text-xs">
            {report.next_actions.map((a) => (
              <li key={a.code}>{a.action || a.title}{a.due && <span className="text-muted-foreground"> · due {a.due}</span>}</li>
            ))}
          </ol>
        </div>
      )}

      {!compact && upcoming.length > 0 && (
        <div>
          <div className="mb-1 flex items-center gap-1 text-xs font-bold"><Clock className="h-3.5 w-3.5" /> Deadlines</div>
          <ul className="space-y-0.5 text-xs">
            {upcoming.map((d) => <li key={d.stage}>{d.label}: {d.date} <span className="text-muted-foreground">({d.days_remaining} days)</span></li>)}
          </ul>
        </div>
      )}

      {!compact && warnings.length > 0 && (
        <div className="flex items-center gap-1 text-xs text-amber-700"><AlertTriangle className="h-3.5 w-3.5" /> {warnings.length} warning{warnings.length === 1 ? '' : 's'} (non-blocking)</div>
      )}
    </aside>
  );
}
