import { CheckCircle2, AlertTriangle, Lock, Scale, Users, Info } from 'lucide-react';
import { num } from './scoringMeta';

// Mirrors JudgingStore.VARIANCE_ALERT on the server: judges whose totals for
// one entry are more than this many points apart get the entry flagged.
export const DISAGREE_POINTS = 20;

function Tile({ label, value, sub, tone = 'default', children }) {
  const tones = {
    default: 'border-border bg-card',
    good: 'border-success/30 bg-success/5',
    warn: 'border-gold/40 bg-gold/5',
    bad: 'border-destructive/30 bg-destructive/5',
  };
  return (
    <div className={`rounded-xl border px-4 py-3 ${tones[tone]}`}>
      <div className="text-xs font-semibold text-muted-foreground">{label}</div>
      <div className="mt-1 font-heading text-2xl font-extrabold">{value}</div>
      {sub && <div className="mt-0.5 text-xs text-muted-foreground">{sub}</div>}
      {children}
    </div>
  );
}

/** At-a-glance: how far judging has got, how scores combine, and what needs a decision. */
export default function ScoringSummary({ board }) {
  if (!board) return null;
  const s = board.summary || {};
  const w = board.weighting || {};
  const panel = board.panel || {};
  const total = s.scorable_entries ?? 0;
  const done = s.fully_scored_entries ?? 0;
  const pct = total ? Math.round((done / total) * 100) : 0;
  const disagree = s.needs_score_review ?? 0;
  const ties = s.ties_pending ?? 0;
  const jw = Number(w.judge_weight ?? 70);
  const pw = Number(w.public_weight ?? 30);

  return (
    <section className="mt-5 space-y-3">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <Tile
          label="Judging progress"
          value={`${done} of ${total}`}
          sub={total ? 'entries scored by every judge' : 'no entries to score yet'}
          tone={total && done === total ? 'good' : 'default'}
        >
          <div className="mt-2 h-1.5 w-full overflow-hidden rounded-full bg-muted" aria-hidden="true">
            <div className="h-full rounded-full bg-primary" style={{ width: `${pct}%` }} />
          </div>
        </Tile>
        <Tile
          label="Judging panel"
          value={`${panel.accepted_judges ?? 0} of ${panel.judges_required ?? 0}`}
          sub={panel.panel_complete ? 'judges on board — panel complete' : 'judges accepted so far'}
          tone={panel.panel_complete ? 'good' : 'warn'}
        />
        <Tile
          label="Judges disagree"
          value={disagree}
          sub={disagree ? `entries where judges are over ${DISAGREE_POINTS} points apart — worth a look` : 'judges broadly agree on every entry'}
          tone={disagree ? 'warn' : 'good'}
        />
        <Tile
          label="Ties to settle"
          value={ties}
          sub={ties ? 'winning places with equal scores' : 'no ties on a winning place'}
          tone={ties ? 'bad' : 'good'}
        />
      </div>

      <div className="flex flex-wrap items-start gap-3 rounded-xl border border-border bg-muted/40 px-4 py-3 text-sm">
        <Scale className="mt-0.5 h-4 w-4 shrink-0 text-primary" aria-hidden="true" />
        <p className="min-w-0 flex-1">
          <span className="font-semibold">How the final score works: </span>
          {num(jw, 0)}% from the judges&apos; average score, plus {num(pw, 0)}% from the public vote.
          The public part compares each entry&apos;s votes with the most-voted entry (the leader gets the full 100).
          {w.weights_locked && <span className="text-muted-foreground"> These weights are fixed for this challenge.</span>}
        </p>
      </div>

      <div className="flex flex-wrap gap-2 text-sm">
        {board.scores_locked ? (
          <span className="inline-flex items-center gap-1.5 rounded-full bg-destructive/10 px-3 py-1 font-semibold text-destructive">
            <Lock className="h-3.5 w-3.5" aria-hidden="true" />
            Scores are locked{board.scores_lock_reason ? ` — ${board.scores_lock_reason.replace(/\.$/, '').toLowerCase()}` : ''}. No changes can be made.
          </span>
        ) : (
          <span className="inline-flex items-center gap-1.5 rounded-full bg-success/10 px-3 py-1 font-semibold text-success">
            <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> Scoring is open
          </span>
        )}
        {!panel.panel_complete && (
          <span className="inline-flex items-center gap-1.5 rounded-full bg-gold/15 px-3 py-1 font-semibold text-gold">
            <Users className="h-3.5 w-3.5" aria-hidden="true" /> Waiting for more judges to accept
          </span>
        )}
        {board.has_unmigrated_legacy && (
          <span className="inline-flex items-center gap-1.5 rounded-full bg-gold/15 px-3 py-1 font-semibold text-gold">
            <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" /> Older scores still need migrating
          </span>
        )}
        {!!disagree && (
          <span className="inline-flex items-center gap-1.5 rounded-full bg-muted px-3 py-1 text-muted-foreground">
            <Info className="h-3.5 w-3.5" aria-hidden="true" /> A disagreement isn&apos;t an error — it only flags entries to double-check.
          </span>
        )}
      </div>
    </section>
  );
}
