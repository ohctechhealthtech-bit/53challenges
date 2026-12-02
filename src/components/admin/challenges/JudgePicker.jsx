import { useEffect, useState } from 'react';
import { Check, Loader2, Users } from 'lucide-react';
import { adminChallengeApi } from '@/lib/adminChallengeApi';

const STATUS_TEXT = { pending: 'Invited', accepted: 'Accepted', declined: 'Declined', cancelled: 'Withdrawn' };

/**
 * Picks judges for a challenge, up to the number it needs.
 *
 * Shows active judges from the register. Judges already invited (or who
 * accepted) are shown ticked and fixed — withdrawing one is done on the Judge
 * panel tab. `selected` holds the emails of judges to invite on save.
 */
export default function JudgePicker({ challengeId, required, selected, onChange, disabled }) {
  const [judges, setJudges] = useState(null);
  const [invited, setInvited] = useState([]);
  const [error, setError] = useState('');

  useEffect(() => {
    let alive = true;
    (async () => {
      try {
        const [list, panel] = await Promise.all([
          adminChallengeApi.listJudges({ status: 'active' }),
          challengeId ? adminChallengeApi.judgeAssignments({ challengeId }).catch(() => null) : null,
        ]);
        if (!alive) return;
        setJudges(list?.judges || []);
        setInvited((panel?.assignments || []).filter((a) => ['pending', 'accepted'].includes(a.status)));
      } catch (e) {
        if (alive) setError(e.message);
      }
    })();
    return () => { alive = false; };
  }, [challengeId]);

  const invitedEmails = new Set(invited.map((a) => String(a.judge_email || '').toLowerCase()));
  const max = Math.max(0, Number(required) || 0);
  const taken = invited.length + selected.length;
  const toggle = (email) => {
    if (selected.includes(email)) onChange(selected.filter((e) => e !== email));
    else if (taken < max) onChange([...selected, email]);
  };

  return (
    <fieldset disabled={disabled} className="rounded-xl border border-border p-3">
      <legend className="px-1 text-xs font-bold uppercase tracking-wide text-muted-foreground">
        Judges <span className="normal-case">({taken} of {max} chosen)</span>
      </legend>
      {error && <p className="text-sm text-destructive">{error}</p>}
      {!judges && !error && (
        <p className="flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" /> Loading judges…</p>
      )}
      {judges && judges.length === 0 && (
        <p className="text-sm text-muted-foreground">There are no active judges on the register yet. Add them in Judge roster.</p>
      )}
      {max === 0 && judges?.length > 0 && (
        <p className="text-sm text-muted-foreground">Set "Judges required" above to choose judges.</p>
      )}
      {judges && judges.length > 0 && max > 0 && (
        <div className="grid max-h-56 gap-1.5 overflow-y-auto sm:grid-cols-2">
          {judges.map((j) => {
            const email = String(j.email || '').toLowerCase();
            const already = invitedEmails.has(email);
            const on = already || selected.includes(email);
            const full = !on && taken >= max;
            const state = invited.find((a) => String(a.judge_email || '').toLowerCase() === email)?.status;
            return (
              <button
                key={j.id}
                type="button"
                disabled={already || full}
                onClick={() => toggle(email)}
                aria-pressed={on}
                className={'flex items-start gap-2 rounded-lg border p-2 text-left text-sm transition disabled:cursor-not-allowed '
                  + (on ? 'border-primary bg-primary/10' : 'border-border hover:border-primary/50')
                  + (full ? ' opacity-50' : '')}
              >
                <span className={'mt-0.5 flex h-4 w-4 shrink-0 items-center justify-center rounded border '
                  + (on ? 'border-primary bg-primary text-primary-foreground' : 'border-muted-foreground/50')}>
                  {on && <Check className="h-3 w-3" />}
                </span>
                <span className="min-w-0">
                  <span className="block truncate font-semibold">{j.name}</span>
                  <span className="block truncate text-xs text-muted-foreground">
                    {String(j.level || '').replace(/^\w/, (c) => c.toUpperCase())}
                    {(j.disciplines || []).length ? ` · ${(j.disciplines || []).slice(0, 2).join(', ').replace(/_/g, ' ')}` : ''}
                    {already ? ` · ${STATUS_TEXT[state] || 'Invited'}` : ''}
                  </span>
                </span>
              </button>
            );
          })}
        </div>
      )}
      <p className="mt-2 flex items-center gap-1.5 text-xs text-muted-foreground">
        <Users className="h-3.5 w-3.5" /> Chosen judges are invited when you save; they accept from their judge workspace.
      </p>
    </fieldset>
  );
}

/** Invites the chosen judges to a challenge; returns the messages of any that failed. */
export async function inviteJudges(challengeId, emails) {
  const failed = [];
  for (const judgeEmail of emails) {
    try {
      await adminChallengeApi.assignJudge({ challengeId, judgeEmail });
    } catch (e) {
      failed.push(`${judgeEmail}: ${e.message}`);
    }
  }
  return failed;
}
