import { useEffect, useMemo, useState } from 'react';
import { Sparkles, UserPlus } from 'lucide-react';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import { rankJudges, challengeDisciplines, judgingWindow } from '@/lib/judgeMatching';
import { formatDate } from './judgeMeta';

const SHOW = 6;

// Suggests judges for one challenge from its details and the judges'
// application details (expertise, availability, state, level, workload).
// "Auto-fill panel" invites the best eligible matches until the panel has
// as many live invitations as the challenge requires.
export default function AutoMatchJudges({ challenge, assignments = [], judgesRequired = 0, actingEmail, onInvited }) {
  const [roster, setRoster] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState('');
  const [showAll, setShowAll] = useState(false);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      setLoading(true);
      try {
        const data = await adminChallengeApi.listJudges({ status: 'active' });
        if (!cancelled) setRoster(data.judges || []);
      } catch (e) {
        if (!cancelled) setError(e.message);
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => { cancelled = true; };
  }, []);

  // Anyone with a live or past invitation to this challenge is left out:
  // live ones are already on the panel, and declined ones said no.
  const exclude = useMemo(
    () => new Set(assignments.filter((a) => a.status !== 'cancelled').map((a) => a.judge_email)),
    [assignments],
  );
  const live = assignments.filter((a) => ['pending', 'accepted'].includes(a.status)).length;
  const openSeats = Math.max(0, (judgesRequired || 0) - live);

  const ranked = useMemo(
    () => (challenge ? rankJudges(roster, challenge, { exclude }) : []),
    [roster, challenge, exclude],
  );
  const eligible = ranked.filter((r) => r.eligible);
  const needs = challenge ? challengeDisciplines(challenge) : { primary: [], secondary: [] };
  const window = challenge ? judgingWindow(challenge) : null;

  const invite = async (emails) => {
    setError('');
    const failed = [];
    for (const email of emails) {
      setBusy(email);
      try {
        await adminChallengeApi.assignJudge({ challengeId: challenge.id, judgeEmail: email, actingEmail });
      } catch (e) {
        failed.push(`${email}: ${e.message}`);
      }
    }
    setBusy('');
    if (failed.length) setError(failed.join(' · '));
    onInvited?.();
  };

  if (!challenge) return null;
  const rows = showAll ? ranked : ranked.slice(0, SHOW);

  return (
    <div className="mt-5 rounded-xl border border-primary/30 bg-primary/5 p-4">
      <div className="flex flex-wrap items-center gap-3">
        <h4 className="inline-flex items-center gap-1.5 font-heading text-sm font-bold">
          <Sparkles className="h-4 w-4 text-primary" /> Auto-match judges
        </h4>
        <span className="text-xs text-muted-foreground">
          Needs {[...needs.primary, ...needs.secondary].map((d) => d.replace(/_/g, ' ')).join(', ') || 'any expertise'}
          {window && ` · judging ${formatDate(window.start)} – ${formatDate(window.end)}`}
          {challenge.state && ` · ${challenge.state}`}
          {challenge.stage && ` · ${String(challenge.stage).replace(/_/g, ' ')} stage`}
        </span>
        <button
          onClick={() => invite(eligible.slice(0, openSeats).map((r) => r.judge.email))}
          disabled={!!busy || loading || openSeats === 0 || eligible.length === 0}
          className="ml-auto inline-flex items-center gap-1.5 rounded-lg bg-primary px-3 py-2 text-xs font-semibold text-primary-foreground disabled:opacity-50"
          title={openSeats === 0 ? 'The panel already has enough invitations' : undefined}
        >
          <UserPlus className="h-4 w-4" />
          {busy ? 'Inviting…' : openSeats === 0 ? 'Panel is full' : `Auto-fill ${Math.min(openSeats, eligible.length)} of ${openSeats} open seat${openSeats === 1 ? '' : 's'}`}
        </button>
      </div>

      {error && <p className="mt-2 text-sm text-destructive">{error}</p>}

      {loading ? (
        <p className="mt-3 text-sm text-muted-foreground">Matching the roster…</p>
      ) : ranked.length === 0 ? (
        <p className="mt-3 text-sm text-muted-foreground">Every active judge is already invited to this challenge.</p>
      ) : (
        <ul className="mt-3 space-y-2">
          {rows.map(({ judge, score, eligible: ok, reasons, warnings }) => (
            <li key={judge.id} className={`flex flex-wrap items-start gap-3 rounded-lg border border-border bg-card px-3 py-2.5 ${ok ? '' : 'opacity-60'}`}>
              <span className={`mt-0.5 w-12 shrink-0 rounded-md py-1 text-center text-xs font-bold ${score >= 75 ? 'bg-success/15 text-success' : score >= 50 ? 'bg-primary/15 text-primary' : 'bg-muted text-muted-foreground'}`}>
                {score}%
              </span>
              <div className="min-w-0 flex-1">
                <div className="text-sm font-semibold">{judge.name || judge.email}</div>
                <div className="mt-1 flex flex-wrap gap-1">
                  {reasons.map((r) => <span key={r} className="rounded-full bg-success/10 px-2 py-0.5 text-[11px] text-success">{r}</span>)}
                  {warnings.map((w) => <span key={w} className="rounded-full bg-destructive/10 px-2 py-0.5 text-[11px] text-destructive">{w}</span>)}
                </div>
              </div>
              <button
                onClick={() => invite([judge.email])}
                disabled={!!busy}
                className="rounded-lg border border-border px-3 py-1.5 text-xs font-semibold hover:bg-muted disabled:opacity-50"
              >
                {busy === judge.email ? 'Inviting…' : 'Invite'}
              </button>
            </li>
          ))}
        </ul>
      )}
      {ranked.length > SHOW && (
        <button onClick={() => setShowAll((v) => !v)} className="mt-2 text-xs font-semibold text-primary">
          {showAll ? 'Show fewer' : `Show all ${ranked.length}`}
        </button>
      )}
    </div>
  );
}
