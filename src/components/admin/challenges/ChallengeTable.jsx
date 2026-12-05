import { UserPlus, Pencil, Star } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { fmtDate, fmtFee, statusLabel, titleCase } from './challengeMeta';

// Pre-launch stages are public pages while the status is still Draft.
const PRELAUNCH_LABELS = { coming_soon: 'Coming Soon', eoi: 'Expressions of Interest', registration_open: 'Registration Open' };

// Rows that share a title and start date: almost always a double-submit, and
// public pages and queues would show two copies.
function duplicateKeys(challenges) {
  const seen = new Map();
  for (const c of challenges) {
    if (c.status === 'archived') continue; // archiving the spare copy clears the flag
    const key = `${String(c.title || c.theme || '').trim().toLowerCase()}|${String(c.start_date || '').slice(0, 10)}`;
    seen.set(key, (seen.get(key) || 0) + 1);
  }
  return seen;
}

// Status says one thing and the dates another (e.g. Finished while voting runs).
function statusConflict(c) {
  const now = Date.now();
  const votingEnds = c.voting_end_date ? new Date(c.voting_end_date).getTime() : null;
  const entriesEnd = c.end_date ? new Date(c.end_date).getTime() : null;
  if (['judging', 'completed'].includes(c.status) && votingEnds && votingEnds > now) {
    return `Marked ${c.status === 'judging' ? 'Judging' : 'Finished'}, but voting is set to close ${fmtDate(c.voting_end_date)}`;
  }
  if (['open', 'active'].includes(c.status) && entriesEnd && votingEnds && votingEnds < now) {
    return 'Marked open, but its voting already closed';
  }
  return '';
}

/** Still short of the judges it needs (not counting archived or deleted challenges). */
export function needsJudges(c) {
  if (['archived', 'deleted'].includes(String(c.status || '').toLowerCase())) return false;
  const needed = c.judges_needed ?? Math.max(0, (Number(c.judges_required) || 0) - (c.judges_invited ?? c.judges_accepted ?? 0));
  return needed > 0;
}

export default function ChallengeTable({ challenges, onEdit, onToggleFeatured, onAddJudges }) {
  const dupes = duplicateKeys(challenges);
  return (
    <div className="mt-4 overflow-x-auto rounded-2xl border border-border">
      <table className="w-full text-sm">
        <thead className="bg-muted/60 text-left text-xs uppercase tracking-wide text-muted-foreground">
          <tr>
            <th className="px-4 py-3">Challenge</th>
            <th className="px-4 py-3">Category</th>
            <th className="px-4 py-3">Season</th>
            <th className="px-4 py-3">Stage</th>
            <th className="px-4 py-3">Status</th>
            <th className="px-4 py-3">Entries</th>
            <th className="px-4 py-3">Judges</th>
            <th className="px-4 py-3">Fee</th>
            <th className="px-4 py-3">Dates</th>
            <th className="px-4 py-3">Featured</th>
            <th className="px-4 py-3" />
          </tr>
        </thead>
        <tbody>
          {challenges.map((c) => (
            <tr
              key={c.id}
              className={'border-t border-border align-top ' + (needsJudges(c) ? 'bg-amber-500/10 shadow-[inset_4px_0_0_0_rgb(245,158,11)]' : '')}
            >
              <td className="px-4 py-3">
                <div className="font-semibold">{c.title}</div>
                {c.theme && c.theme !== c.title && <div className="text-xs text-muted-foreground">{c.theme}</div>}
                {c.status !== 'archived' && (dupes.get(`${String(c.title || c.theme || '').trim().toLowerCase()}|${String(c.start_date || '').slice(0, 10)}`) || 0) > 1 && (
                  <div className="mt-1 inline-flex rounded-full bg-amber-500/15 px-2 py-0.5 text-[11px] font-semibold text-amber-400" title="Another challenge has the same title and start date. Archive the one you don't need.">
                    Possible duplicate
                  </div>
                )}
              </td>
              <td className="px-4 py-3 text-muted-foreground">{titleCase(c.category)}</td>
              <td className="px-4 py-3 text-muted-foreground">
                {c.season || '—'}{c.state ? ` · ${c.state}` : ''}
              </td>
              <td className="px-4 py-3">
                <div>{titleCase(c.round_stage)}</div>
                <div className="text-xs text-muted-foreground">{titleCase(c.stage)}</div>
              </td>
              <td className="px-4 py-3">
                {c.status === 'draft' && PRELAUNCH_LABELS[c.readiness_stage]
                  ? <>{PRELAUNCH_LABELS[c.readiness_stage]}<div className="text-xs text-muted-foreground">public, before entries</div></>
                  : statusLabel(c.status)}
                {statusConflict(c) && (
                  <div className="mt-1 max-w-[180px] text-[11px] font-semibold text-amber-400">{statusConflict(c)}</div>
                )}
              </td>
              <td className="px-4 py-3">
                {c.submission_count ?? 0}
                {c.pending_count > 0 && <span className="ml-1 text-xs text-muted-foreground">({c.pending_count} pending)</span>}
              </td>
              <td className="px-4 py-3">
                <div title="Accepted / required">{c.judges_accepted ?? c.judge_count ?? 0}/{c.judges_required ?? 0}</div>
                {(c.judges_invited ?? 0) > (c.judges_accepted ?? 0) && (
                  <div className="text-xs text-muted-foreground">{(c.judges_invited ?? 0) - (c.judges_accepted ?? 0)} invited</div>
                )}
                {needsJudges(c) && (
                  <div className="mt-1 text-[11px] font-semibold text-amber-600">
                    Needs {c.judges_needed ?? 1} more
                  </div>
                )}
              </td>
              <td className="px-4 py-3 text-muted-foreground">{fmtFee(c.entry_fee)}</td>
              <td className="px-4 py-3 text-muted-foreground">
                <div>{fmtDate(c.start_date)} → {fmtDate(c.end_date)}</div>
                {c.voting_end_date && <div className="text-xs">Voting ends {fmtDate(c.voting_end_date)}</div>}
              </td>
              <td className="px-4 py-3">
                {/* Featured is a flag on the challenge itself, read by the
                    home page's Featured grid, which had no way to set it. */}
                <button
                  type="button"
                  onClick={() => onToggleFeatured?.(c)}
                  aria-pressed={!!c.is_featured}
                  aria-label={c.is_featured ? 'Remove from featured' : 'Feature this challenge'}
                  title={c.is_featured ? 'Featured on the home page. Click to remove.' : 'Feature on the home page'}
                  className={'inline-flex h-8 w-8 items-center justify-center rounded-full transition ' + (c.is_featured
                    ? 'bg-amber-400/20 text-amber-400 hover:bg-amber-400/30'
                    : 'text-muted-foreground hover:bg-muted hover:text-amber-400')}
                >
                  <Star className={'h-4 w-4 ' + (c.is_featured ? 'fill-current' : '')} />
                </button>
              </td>
              <td className="px-4 py-3 text-right">
                <div className="flex flex-col items-end gap-1.5">
                  <Button variant="outline" size="sm" onClick={() => onEdit(c)}>
                    <Pencil className="h-3.5 w-3.5" /> Edit
                  </Button>
                  {needsJudges(c) && onAddJudges && (
                    <Button size="sm" className="bg-amber-500 text-white hover:bg-amber-600" onClick={() => onAddJudges(c)}>
                      <UserPlus className="h-3.5 w-3.5" /> Add judges
                    </Button>
                  )}
                </div>
              </td>
            </tr>
          ))}
          {challenges.length === 0 && (
            <tr><td colSpan={11} className="px-4 py-10 text-center text-muted-foreground">No challenges match these filters.</td></tr>
          )}
        </tbody>
      </table>
    </div>
  );
}