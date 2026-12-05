import { AlertTriangle, Crown, Pencil, Scale, Trophy } from 'lucide-react';
import { CRITERIA, CRITERION_MAX, num } from './scoringMeta';
import { DISAGREE_POINTS } from './ScoringSummary';

/** Each judge's marks for one entry, as a small grid: judges down, criteria across. */
function JudgeGrid({ scores, outstanding }) {
  if (!scores?.length) {
    return (
      <p className="rounded-lg bg-muted/50 px-3 py-2 text-xs text-muted-foreground">
        No judge has scored this entry yet{outstanding ? ` — waiting on ${outstanding}` : ''}.
      </p>
    );
  }
  const totals = scores.map((s) => Number(s.total) || 0);
  const hi = Math.max(...totals);
  const lo = Math.min(...totals);
  const spread = scores.length > 1 ? hi - lo : 0;

  return (
    <div className="overflow-x-auto rounded-lg border border-border">
      <table className="w-full text-xs">
        <thead className="bg-muted/50 text-muted-foreground">
          <tr>
            <th className="px-3 py-1.5 text-left font-semibold">Judge</th>
            {CRITERIA.map((c) => (
              <th key={c.key} className="px-2 py-1.5 text-center font-semibold" title={`Out of ${CRITERION_MAX}`}>
                {c.label}
              </th>
            ))}
            <th className="px-3 py-1.5 text-right font-semibold">Total /100</th>
          </tr>
        </thead>
        <tbody>
          {scores.map((s) => {
            const t = Number(s.total) || 0;
            const flag = spread > DISAGREE_POINTS && (t === hi || t === lo);
            return (
              <tr key={s.id || s.judge_email} className="border-t border-border">
                <td className="px-3 py-1.5 font-semibold">
                  {s.judge_name || s.judge_email}
                  {!s.submitted && <span className="ml-1.5 font-normal text-gold">(draft)</span>}
                  {s.is_migrated && <span className="ml-1.5 font-normal text-muted-foreground">(migrated)</span>}
                </td>
                {CRITERIA.map((c) => (
                  <td key={c.key} className="px-2 py-1.5 text-center tabular-nums">{num(s.criteria?.[c.key])}</td>
                ))}
                <td className={`px-3 py-1.5 text-right font-bold tabular-nums ${flag ? 'text-gold' : ''}`}>{num(t)}</td>
              </tr>
            );
          })}
        </tbody>
      </table>
      {(outstanding > 0 || spread > DISAGREE_POINTS) && (
        <div className="space-y-0.5 border-t border-border bg-muted/30 px-3 py-1.5 text-[11px] text-muted-foreground">
          {outstanding > 0 && <p>Still waiting on {outstanding} judge{outstanding === 1 ? '' : 's'}.</p>}
          {spread > DISAGREE_POINTS && (
            <p className="text-gold">
              Judges are {num(spread)} points apart on this entry (flag starts above {DISAGREE_POINTS}).
            </p>
          )}
        </div>
      )}
    </div>
  );
}

/** How the final score was built: judges' part + public part, as numbers and a bar. */
function ScoreBreakdown({ row, weighting }) {
  const jw = Number(weighting?.judge_weight ?? 70);
  const pw = Number(weighting?.public_weight ?? 30);
  const sum = jw + pw || 100;
  const judge = row.judge_score_normalised;
  const pub = Number(row.public_vote_normalised) || 0;
  const hasJudge = judge != null && judge !== '';
  const combined = Number(row.combined_score) || 0;
  // Server rule (JudgingRound.combined): with no judge score the public part
  // stands alone, and with no votes anywhere the judges' average stands alone.
  const judgePart = hasJudge ? (Number(judge) * jw) / sum : 0;
  const publicPart = hasJudge ? combined - judgePart : combined;
  const weightsApply = hasJudge && Math.abs(judgePart + (pub * pw) / sum - combined) < 0.15;

  return (
    <div>
      <div className="flex items-baseline gap-1">
        <span className="font-heading text-2xl font-extrabold">{num(combined)}</span>
        <span className="text-xs text-muted-foreground">/ 100 final score</span>
      </div>
      <div className="mt-1.5 flex h-2 w-full overflow-hidden rounded-full bg-muted" aria-hidden="true">
        <div className="h-full bg-primary" style={{ width: `${Math.max(0, Math.min(100, judgePart))}%` }} />
        <div className="h-full bg-gold" style={{ width: `${Math.max(0, Math.min(100, publicPart))}%` }} />
      </div>
      <dl className="mt-2 space-y-1 text-xs">
        <div className="flex justify-between gap-3">
          <dt className="flex items-center gap-1.5"><span className="h-2 w-2 rounded-full bg-primary" />Judges</dt>
          <dd className="text-right tabular-nums">
            {hasJudge ? <>avg {num(judge)} × {num((jw / sum) * 100, 0)}% = <b>{num(judgePart)}</b></> : 'not scored yet'}
          </dd>
        </div>
        <div className="flex justify-between gap-3">
          <dt className="flex items-center gap-1.5"><span className="h-2 w-2 rounded-full bg-gold" />Public vote</dt>
          <dd className="text-right tabular-nums">
            {row.votes ?? 0} vote{row.votes === 1 ? '' : 's'} → {num(pub, 0)}
            {weightsApply && <> × {num((pw / sum) * 100, 0)}% = <b>{num(publicPart)}</b></>}
          </dd>
        </div>
      </dl>
      {!weightsApply && hasJudge && (
        <p className="mt-1 text-[11px] text-muted-foreground">No public votes yet, so the judges&apos; average is the final score.</p>
      )}
    </div>
  );
}

export default function ScoringTable({ rows, locked, weighting, onEdit, onResolveTie }) {
  if (!rows.length) {
    return <p className="mt-4 text-sm text-muted-foreground">No scorable submissions on this challenge yet.</p>;
  }

  return (
    <ol className="mt-4 space-y-3">
      {rows.map((r, i) => {
        const rank = r.rank ?? i + 1;
        const submitted = r.judges_submitted ?? 0;
        const needed = submitted + (r.judges_outstanding ?? 0);
        return (
          <li key={r.entry_id} className="rounded-xl border border-border bg-card p-4">
            <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.6fr)_minmax(220px,0.9fr)]">
              {/* Who and where it stands */}
              <div className="flex min-w-0 gap-3">
                <span
                  className={`grid h-10 w-10 shrink-0 place-items-center rounded-full font-heading text-base font-extrabold ${rank === 1 ? 'bg-gold text-white' : 'bg-muted text-foreground'}`}
                  title={`Ranked ${rank}`}
                >
                  {rank === 1 ? <Trophy className="h-5 w-5" aria-label="Ranked 1" /> : rank}
                </span>
                <div className="min-w-0">
                  <p className="font-semibold leading-snug">{r.title || 'Untitled'}</p>
                  <p className="text-xs text-muted-foreground">
                    {r.creator_name || '—'}{r.state ? ` · ${r.state}` : ''}{r.division_name ? ` · ${r.division_name}` : ''}
                  </p>
                  <p className={`mt-1.5 text-xs font-semibold ${needed && submitted >= needed ? 'text-success' : 'text-gold'}`}>
                    {needed ? `${submitted} of ${needed} judges have scored` : `${submitted} judge${submitted === 1 ? '' : 's'} scored`}
                  </p>
                  <div className="mt-1.5 flex flex-wrap gap-1.5">
                    {r.is_finalist && <span className="rounded-full bg-primary/15 px-2 py-0.5 text-[11px] font-bold text-primary">Finalist</span>}
                    {r.chief_judge_pick && (
                      <span className="inline-flex items-center gap-1 rounded-full bg-gold/15 px-2 py-0.5 text-[11px] font-bold text-gold">
                        <Crown className="h-3 w-3" aria-hidden="true" /> Chief judge pick
                      </span>
                    )}
                    {r.tie_break_pending && (
                      <span className="inline-flex items-center gap-1 rounded-full bg-destructive/15 px-2 py-0.5 text-[11px] font-bold text-destructive">
                        <Scale className="h-3 w-3" aria-hidden="true" /> Tied for a winning place
                      </span>
                    )}
                    {r.requires_admin_score_review && (
                      <span className="inline-flex items-center gap-1 rounded-full bg-gold/15 px-2 py-0.5 text-[11px] font-bold text-gold">
                        <AlertTriangle className="h-3 w-3" aria-hidden="true" /> Judges disagree
                      </span>
                    )}
                  </div>
                </div>
              </div>

              {/* Each judge's marks */}
              <JudgeGrid scores={r.judge_scores} outstanding={r.judges_outstanding} />

              {/* Final score and actions */}
              <div className="flex flex-col gap-3">
                <ScoreBreakdown row={r} weighting={weighting} />
                <div className="flex flex-wrap gap-2">
                  <button
                    onClick={() => onEdit(r)}
                    disabled={locked}
                    title={locked ? 'Scores are locked because results are locked' : 'Correct a judge’s score'}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-border px-3 py-1.5 text-xs font-semibold hover:bg-muted disabled:cursor-not-allowed disabled:opacity-40"
                  >
                    <Pencil className="h-3.5 w-3.5" aria-hidden="true" /> Edit score
                  </button>
                  {r.tie_break_pending && (
                    <button
                      onClick={() => onResolveTie(r)}
                      className="inline-flex items-center gap-1.5 rounded-lg border border-destructive/40 px-3 py-1.5 text-xs font-semibold text-destructive hover:bg-destructive/10"
                    >
                      <Scale className="h-3.5 w-3.5" aria-hidden="true" /> Resolve tie
                    </button>
                  )}
                </div>
              </div>
            </div>
          </li>
        );
      })}
    </ol>
  );
}
