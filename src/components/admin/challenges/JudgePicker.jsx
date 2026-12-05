import { useEffect, useMemo, useRef, useState } from 'react';
import { Check, Clock, Loader2, Mail, Users, Wand2 } from 'lucide-react';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import { challengeDisciplines, rankJudges } from '@/lib/judgeMatching';

const STATUS_TEXT = { pending: 'Invited', accepted: 'Accepted', declined: 'Declined', cancelled: 'Withdrawn' };
const norm = (v) => String(v || '').toLowerCase().trim().replace(/[\s-]+/g, '_');
const label = (d) => String(d || '').replace(/_/g, ' ');

/**
 * Picks judges for a challenge, up to the number it needs.
 *
 * Judges are chosen by the challenge's category: those whose expertise matches
 * it are listed first, best match first (expertise, availability over the
 * judging days, level, state, current workload — src/lib/judgeMatching), and
 * the best ones are ticked as soon as the picker opens ("Pick best" redoes
 * it). Everyone else is behind
 * "Show other judges", for the rare case a panel needs someone outside the
 * category. A judge who ACCEPTED is shown ticked and fixed. A judge who was
 * invited but hasn't answered can be unticked to replace them: their
 * invitation is withdrawn on save (they get an email saying so) and the
 * judge picked instead gets the usual invitation email. `selected` holds the
 * emails of judges to invite on save; `withdraw` the invitation ids to
 * withdraw (only when `onWithdrawChange` is given).
 *
 * challenge: { category, accepted_entry_types, state, stage, end_date, voting_end_date }
 *
 * hostJudges (a host request being converted): the judges the host named,
 * [{ name, email, status: joined | waiting | not_invited, emailed_at }]. Those
 * who joined from their email are listed first and start ticked; the rest
 * show as waiting (they can't be chosen until they join), with a resend
 * button when `onResendHost` is given.
 */
export default function JudgePicker({ challengeId, challenge, categories, required, selected, onChange, disabled, withdraw = [], onWithdrawChange, hostJudges = [], onResendHost }) {
  const [resending, setResending] = useState(false);
  const [resent, setResent] = useState('');
  const [judges, setJudges] = useState(null);
  const [invited, setInvited] = useState([]);
  const [error, setError] = useState('');
  const [showOthers, setShowOthers] = useState(false);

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

  const needs = useMemo(() => challengeDisciplines(challenge || {}, categories || []), [challenge?.category, (challenge?.accepted_entry_types || []).join(','), categories]);
  const categoryName = (categories || []).find((c) => norm(c.key || c.slug) === norm(challenge?.category))?.label
    || label(challenge?.category) || 'this challenge';

  // Matched = expertise in what the category itself needs. When the category
  // gives no clue (no keywords), everyone is treated as a match.
  const { matched, others } = useMemo(() => {
    const ranked = rankJudges((judges || []).map((j) => ({ ...j, email: String(j.email || '').toLowerCase() })), challenge || {}, { categories: categories || [] });
    const fits = (r) => {
      if (!needs.primary.length) return r.eligible;
      const own = new Set([...(r.judge.disciplines || []), ...(r.judge.categories || [])].map(norm));
      return needs.primary.some((d) => own.has(d));
    };
    return { matched: ranked.filter(fits), others: ranked.filter((r) => !fits(r)) };
  }, [judges, needs, challenge?.state, challenge?.stage, challenge?.end_date, challenge?.voting_end_date]);

  const invitedEmails = new Set(invited.map((a) => String(a.judge_email || '').toLowerCase()));
  const inviteOf = (email) => invited.find((a) => String(a.judge_email || '').toLowerCase() === email);
  const kept = invited.filter((a) => !withdraw.includes(a.id || a.assignment_id));
  const max = Math.max(0, Number(required) || 0);
  const taken = kept.length + selected.length;
  const toggle = (email) => {
    const inv = inviteOf(email);
    if (inv) {
      // Only an unanswered invitation can be withdrawn here.
      if (inv.status !== 'pending' || !onWithdrawChange) return;
      const id = inv.id || inv.assignment_id;
      if (withdraw.includes(id)) { if (taken < max) onWithdrawChange(withdraw.filter((x) => x !== id)); }
      else onWithdrawChange([...withdraw, id]);
      return;
    }
    if (selected.includes(email)) onChange(selected.filter((e) => e !== email));
    else if (taken < max) onChange([...selected, email]);
  };
  const bestPicks = () => {
    const room = max - kept.length;
    return matched.filter((r) => !invitedEmails.has(r.judge.email)).slice(0, Math.max(0, room)).map((r) => r.judge.email);
  };
  const pickBest = () => onChange(bestPicks());

  // Opening the picker chooses the best-matching judges straight away, from
  // the category, dates and number of judges already in the form. It picks
  // again when those change, unless the admin has changed the choice by hand.
  const auto = useRef({ key: '', picks: [] });
  const autoKey = `${challenge?.category || ''}|${max}|${challenge?.end_date || ''}|${challenge?.voting_end_date || ''}`;
  useEffect(() => {
    if (!judges || disabled || auto.current.key === autoKey) return;
    const untouched = selected.length === 0 || selected.join() === auto.current.picks.join();
    auto.current.key = autoKey;
    if (!untouched) return;
    const picks = bestPicks();
    auto.current.picks = picks;
    if (picks.join() !== selected.join()) onChange(picks);
  }, [judges, invited, autoKey, disabled]);

  const card = (r, outside = false) => {
    const j = r.judge;
    const email = j.email;
    const inv = inviteOf(email);
    const state = inv?.status;
    const leaving = !!inv && withdraw.includes(inv.id || inv.assignment_id);
    const already = !!inv && !leaving;
    // Accepted judges are fixed; an unanswered invitation can be replaced.
    const locked = !!inv && (state !== 'pending' || !onWithdrawChange);
    const on = already || selected.includes(email);
    const full = !on && taken >= max;
    const hits = (j.disciplines || []).filter((d) => needs.primary.includes(norm(d)));
    return (
      <button
        key={email}
        type="button"
        disabled={locked || full}
        onClick={() => toggle(email)}
        aria-pressed={on}
        title={[...r.reasons, ...r.warnings].join(' · ')}
        className={'flex items-start gap-2 rounded-lg border p-2 text-left text-sm transition disabled:cursor-not-allowed '
          + (on ? 'border-primary bg-primary/10' : 'border-border hover:border-primary/50')
          + (full ? ' opacity-50' : '')}
      >
        <span className={'mt-0.5 flex h-4 w-4 shrink-0 items-center justify-center rounded border '
          + (on ? 'border-primary bg-primary text-primary-foreground' : 'border-muted-foreground/50')}>
          {on && <Check className="h-3 w-3" />}
        </span>
        <span className="min-w-0 flex-1">
          <span className="flex items-center justify-between gap-2">
            <span className="truncate font-semibold">{j.name}</span>
            {!outside && <span className={`shrink-0 rounded-full px-1.5 text-[10px] font-bold ${r.score >= 75 ? 'bg-emerald-500/15 text-emerald-700' : r.score >= 55 ? 'bg-amber-500/15 text-amber-700' : 'bg-muted text-muted-foreground'}`}>{r.score}% match</span>}
          </span>
          <span className="block truncate text-xs text-muted-foreground">
            {String(j.level || 'state').replace(/^\w/, (c) => c.toUpperCase())}
            {j.state ? ` · ${j.state}` : ''}
            {' · '}
            {hits.length ? <span className="font-semibold text-emerald-700">{hits.map(label).join(', ')}</span> : (j.disciplines || []).slice(0, 2).map(label).join(', ') || 'no expertise listed'}
            {already ? ` · ${STATUS_TEXT[state] || 'Invited'}` : ''}
          </span>
          {already && state === 'pending' && onWithdrawChange && (
            <span className="block text-[11px] text-muted-foreground">Not answered yet — untick to replace</span>
          )}
          {leaving && <span className="block text-[11px] font-semibold text-red-600">Invitation withdrawn on save (they get an email)</span>}
          {r.warnings.length > 0 && !outside && <span className="block truncate text-[11px] text-amber-700">{r.warnings[0]}</span>}
        </span>
      </button>
    );
  };

  // The host's own judges get their own group at the top.
  const hostEmails = new Set(hostJudges.map((h) => String(h.email || '').toLowerCase()));
  const hostJoined = [...matched, ...others].filter((r) => hostEmails.has(r.judge.email));
  const hostWaiting = hostJudges.filter((h) => !hostJoined.some((r) => r.judge.email === String(h.email || '').toLowerCase()));
  const notHost = (r) => !hostEmails.has(r.judge.email);
  // Already-invited judges always show, even if they no longer match.
  const invitedOutside = others.filter((r) => invitedEmails.has(r.judge.email) && notHost(r));
  const restOthers = others.filter((r) => !invitedEmails.has(r.judge.email) && notHost(r));
  const resend = async () => {
    setResending(true);
    setResent('');
    try {
      const n = await onResendHost();
      setResent(n ? `Sent again to ${n} judge${n === 1 ? '' : 's'}.` : 'No email was sent.');
    } catch (e) {
      setResent(e.message || 'Could not send.');
    } finally {
      setResending(false);
    }
  };
  const hostGroup = hostJudges.length > 0 && (
    <div id="host-judges" className="mb-3 rounded-lg border border-primary/30 bg-primary/5 p-2">
      <p className="mb-1.5 text-xs font-bold text-foreground">The host's own judges</p>
      <div className="grid gap-1.5 sm:grid-cols-2">
        {hostJoined.map((r) => card(r, true))}
        {hostWaiting.map((h) => (
          <div key={h.email} className="flex items-start gap-2 rounded-lg border border-dashed border-border p-2 text-sm opacity-80">
            <Clock className="mt-0.5 h-4 w-4 shrink-0 text-amber-600" />
            <span className="min-w-0">
              <span className="block truncate font-semibold">{h.name || h.email}</span>
              <span className="block truncate text-xs text-muted-foreground">{h.email}</span>
              <span className="block text-[11px] text-amber-700">
                {h.status === 'not_invited' ? 'Not emailed yet' : `Emailed ${h.emailed_at ? new Date(h.emailed_at).toLocaleDateString() : ''}`}: hasn't joined as a judge yet, so can't be chosen.
              </span>
            </span>
          </div>
        ))}
      </div>
      {hostWaiting.length > 0 && onResendHost && (
        <div className="mt-1.5 flex flex-wrap items-center gap-2">
          <button type="button" onClick={resend} disabled={resending}
            className="inline-flex items-center gap-1 rounded-lg border border-border px-2 py-1 text-xs font-semibold hover:border-primary/50 disabled:opacity-50">
            {resending ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Mail className="h-3.5 w-3.5" />} Email the join link again
          </button>
          {resent && <span className="text-xs text-muted-foreground">{resent}</span>}
        </div>
      )}
      <p className="mt-1.5 text-[11px] text-muted-foreground">
        They were emailed a link to join when the host sent the request. Once they join, they appear here ready to choose.
      </p>
    </div>
  );

  return (
    <fieldset disabled={disabled} className="rounded-xl border border-border p-3">
      <legend className="px-1 text-xs font-bold uppercase tracking-wide text-muted-foreground">
        Judges <span className="normal-case">({taken} of {max} chosen)</span>
      </legend>
      {error && <p className="text-sm text-destructive">{error}</p>}
      {!judges && !error && (
        <p className="flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" /> Loading judges…</p>
      )}
      {judges && max > 0 && hostGroup}
      {judges && judges.length === 0 && (
        <p className="text-sm text-muted-foreground">There are no active judges on the register yet. Add them in Judge roster.</p>
      )}
      {max === 0 && judges?.length > 0 && (
        <p className="text-sm text-muted-foreground">Set "Judges required" above to choose judges.</p>
      )}
      {judges && judges.length > 0 && max > 0 && (
        <>
          <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
            <p className="text-xs text-muted-foreground">
              {needs.primary.length
                ? <>For <b className="text-foreground">{categoryName}</b>: judges with {needs.primary.map(label).join(' or ')} expertise, best match first. The best are ticked for you; change any.</>
                : <>Best match first (the category gives no expertise to match, so everyone is shown).</>}
            </p>
            {matched.length > 0 && taken < max && (
              <button type="button" onClick={pickBest}
                className="inline-flex items-center gap-1 rounded-lg border border-primary/40 bg-primary/10 px-2.5 py-1 text-xs font-semibold text-primary hover:bg-primary/20">
                <Wand2 className="h-3.5 w-3.5" /> Pick best {Math.min(max - kept.length, matched.filter((r) => !invitedEmails.has(r.judge.email)).length)}
              </button>
            )}
          </div>
          {matched.length === 0 && (
            <p className="mb-2 rounded-lg bg-amber-500/10 px-3 py-2 text-xs text-amber-800">
              No active judge has {needs.primary.map(label).join(' or ')} expertise. Add one in Judge roster, or choose from the other judges below.
            </p>
          )}
          <div className="grid max-h-64 gap-1.5 overflow-y-auto sm:grid-cols-2">
            {matched.filter(notHost).map((r) => card(r))}
            {invitedOutside.map((r) => card(r, true))}
          </div>
          {restOthers.length > 0 && (
            <div className="mt-2">
              <button type="button" onClick={() => setShowOthers((v) => !v)} className="text-xs font-semibold text-primary hover:underline">
                {showOthers ? 'Hide' : 'Show'} {restOthers.length} judge{restOthers.length === 1 ? '' : 's'} outside {categoryName}
              </button>
              {showOthers && (
                <div className="mt-1.5 grid max-h-48 gap-1.5 overflow-y-auto opacity-80 sm:grid-cols-2">
                  {restOthers.map((r) => card(r, true))}
                </div>
              )}
            </div>
          )}
        </>
      )}
      <p className="mt-2 flex items-center gap-1.5 text-xs text-muted-foreground">
        <Users className="h-3.5 w-3.5" /> Chosen judges are invited by email when you save; they accept from their judge workspace. Once a judge accepts, they stay on the panel.
      </p>
    </fieldset>
  );
}

/**
 * Withdraws the replaced invitations (each judge is emailed), then invites the
 * chosen judges; returns the messages of any that failed.
 */
export async function inviteJudges(challengeId, emails, withdrawIds = []) {
  const failed = [];
  for (const assignmentId of withdrawIds) {
    try {
      await adminChallengeApi.unassignJudge({ assignmentId, reason: 'Replaced by an admin before accepting.' });
    } catch (e) {
      failed.push(`Withdrawing an invitation: ${e.message}`);
    }
  }
  for (const judgeEmail of emails) {
    try {
      await adminChallengeApi.assignJudge({ challengeId, judgeEmail });
    } catch (e) {
      failed.push(`${judgeEmail}: ${e.message}`);
    }
  }
  return failed;
}
