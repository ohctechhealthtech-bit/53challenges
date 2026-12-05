import { useEffect, useState } from 'react';
import { Globe, Lock } from 'lucide-react';
import { hiddenApi } from '@/lib/viralApi';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import { readinessApi } from '@/lib/readinessApi';
import { toZonedDT, zonedDtToIso } from '@/components/admin/challenges/challengeMeta';

// Pre-launch stages live under status Draft (readiness_stage); the rest are statuses.
const PRE = ['draft', 'coming_soon', 'eoi', 'registration_open'];

export const STATUS_OPTIONS = [
  { value: 'draft', label: 'Draft', note: 'Private: only admins can see it.', pub: false },
  { value: 'coming_soon', label: 'Coming Soon', note: 'Public teaser page. No entries yet.', pub: true },
  { value: 'eoi', label: 'Expressions of Interest', note: 'Public: people can say they are interested.', pub: true },
  { value: 'registration_open', label: 'Registration Open', note: 'Public: people can sign up before entries open.', pub: true },
  { value: 'active', label: 'Open for entries', note: 'Public: people can enter now.', pub: true },
  { value: 'voting', label: 'Voting', note: 'Public: entries are closed and the public votes.', pub: true },
  { value: 'judging', label: 'Judging', note: 'Public: voting is closed and the judges score the entries.', pub: true },
  { value: 'completed', label: 'Finished', note: 'Public: winners announced. Set automatically when the results are published.', pub: true },
];

const ORDER = ['draft', 'active', 'voting', 'judging', 'completed'];

/** The status the dates call for now (server: StatusSchedule.byDates). */
export function statusByDates(values, now = Date.now()) {
  const t = (v) => (v ? new Date(zonedDtToIso(v, values.time_zone)).getTime() : NaN);
  const start = t(values.start_date);
  const end = t(values.end_date);
  const vEnd = t(values.voting_end_date);
  if (Number.isNaN(start)) return null;
  if (now < start) return 'draft';
  if (Number.isNaN(end) || now < end) return 'active';
  if (Number.isNaN(vEnd) || now < vEnd) return 'voting';
  // Finished comes with the published results, not a date.
  return 'judging';
}

/** Where a saved challenge is now, as one of the options. */
export function currentStatus(c) {
  if (!c) return 'draft';
  const s = c.status || 'draft';
  if (s !== 'draft') return s;
  return PRE.includes(c.readiness_stage) ? c.readiness_stage : 'draft';
}

/**
 * Applies the chosen status after the challenge is saved. Readiness only
 * warns; the dates keep moving it forward automatically from here.
 */
export async function applyStatus(challengeId, from, to) {
  if (!challengeId || !to || to === from) return;
  const explicit = (status) => adminChallengeApi.updateChallenge({
    id: challengeId,
    challenge: { status, status_explicit: true, status_reason: 'Set in the challenge form' },
  });
  if (PRE.includes(to)) {
    if (!PRE.includes(from)) await explicit('draft');
    await readinessApi.setStage(challengeId, to);
  } else {
    await explicit(to);
  }
}

/** The highlighted "Status" box on the last step. */
export default function StatusPicker({ value, current, onChange, report, challengeId, disabled, values, setDate, hostRun }) {
  // Hidden on this site (53 Second Viral tab): the public page shows "On hold"
  // and takes no entries or votes, whatever the status says.
  const [hidden, setHidden] = useState(null);
  const [unhiding, setUnhiding] = useState(false);
  useEffect(() => {
    if (!challengeId) return undefined;
    let alive = true;
    hiddenApi.list()
      .then((list) => { if (alive) setHidden(list.find((h) => (h.challengeId || h.challenge_id) === challengeId) || null); })
      .catch(() => {});
    return () => { alive = false; };
  }, [challengeId]);
  const unhide = async () => {
    setUnhiding(true);
    try { await hiddenApi.restore(challengeId); setHidden(null); } catch (e) { window.alert(e.message); } finally { setUnhiding(false); }
  };
  const chosen = STATUS_OPTIONS.find((o) => o.value === value) || STATUS_OPTIONS[0];
  const suggested = report?.permitted_stage;
  // The dates move the status forward every minute, so a status earlier than
  // the dates allow would not stick: say so, with the one-click fix.
  const dated = values ? statusByDates(values) : null;
  const asStatus = PRE.includes(value) ? 'draft' : value;
  // Status left as it is: saving new dates moves it to what they call for
  // (server: ChallengeCatalog.followEditedDates), back or forward.
  const MOVABLE = ['draft', 'active', 'voting'];
  const follows = value === current && dated && MOVABLE.includes(asStatus) && MOVABLE.includes(dated) && dated !== asStatus;
  const behind = !follows && dated && ORDER.indexOf(asStatus) >= 0 && ORDER.indexOf(asStatus) < ORDER.indexOf(dated);
  const plus7 = () => toZonedDT(new Date(Date.now() + 7 * 86400000).toISOString(), values.time_zone);
  return (
    <section id="status-picker" className="rounded-2xl border-2 border-primary bg-primary/10 p-4 shadow-sm">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 font-heading text-base font-bold">
          {chosen.pub ? <Globe className="h-4 w-4 text-primary" /> : <Lock className="h-4 w-4" />} Status
        </h3>
        <span className="text-xs text-muted-foreground">
          Now: <b className="text-foreground">{(STATUS_OPTIONS.find((o) => o.value === current) || STATUS_OPTIONS[0]).label}</b>
        </span>
      </div>
      <select id="ch-go_status" className="c53-input mt-2 text-base font-semibold" disabled={disabled}
        value={value} onChange={(e) => onChange(e.target.value)}>
        {STATUS_OPTIONS.map((o) => (
          <option key={o.value} value={o.value}>
            {o.label}{o.pub ? ' (public)' : ' (private)'}{o.value === suggested && o.value !== current ? ' (ready)' : ''}
          </option>
        ))}
      </select>
      <p className="mt-2 text-sm">{chosen.note}</p>
      {hidden && (
        <div id="status-hidden-warning" className="mt-2 rounded-lg border border-red-500/50 bg-red-500/15 p-2 text-sm text-red-700">
          <b>Hidden on this site.</b> The public page shows "On hold" and takes no entries or votes, whatever the status.
          {hidden.reason ? <> Reason given: {hidden.reason}.</> : null}
          <button type="button" disabled={unhiding} onClick={unhide}
            className="ml-2 rounded-md border border-red-600/50 bg-red-500/20 px-2 py-0.5 font-semibold hover:bg-red-500/30 disabled:opacity-50">
            {unhiding ? 'Showing…' : 'Show it again'}
          </button>
        </div>
      )}
      {!hidden && hostRun && (
        <div className="mt-2 rounded-lg border border-amber-500/50 bg-amber-500/15 p-2 text-sm text-amber-700">
          Made from a host's request: it opens to the public once the host signs it off from their host dashboard.
        </div>
      )}
      {follows && (
        <div id="status-follows-dates" className="mt-2 rounded-lg border border-sky-500/50 bg-sky-500/10 p-2 text-sm text-sky-700">
          With these dates it becomes <b>{(STATUS_OPTIONS.find((o) => o.value === dated) || {}).label}</b> when you save.
        </div>
      )}
      {behind && (
        <div id="status-dates-warning" className="mt-2 rounded-lg border border-amber-500/50 bg-amber-500/15 p-2 text-sm text-amber-700">
          {asStatus === 'active' || (asStatus === 'draft' && dated !== 'active')
            ? <>The submission deadline has passed, so the dates would move it straight back to <b>{dated === 'voting' ? 'Voting' : 'Finished'}</b> and entries stay closed. Move the deadline later to accept entries.</>
            : asStatus === 'voting'
              ? <>"Voting closes" has passed, so the dates would move it straight back to <b>Finished</b>. Move "Voting closes" later.</>
              : <>The start date has passed, so the dates would move it straight to <b>Open for entries</b>. Move the start date later to keep it {chosen.label}.</>}
          {setDate && (asStatus === 'active') && (
            <button type="button" className="ml-2 rounded-md border border-amber-600/50 bg-amber-500/20 px-2 py-0.5 font-semibold hover:bg-amber-500/30"
              onClick={() => setDate('end_date', plus7())}>
              Accept entries for 7 more days
            </button>
          )}
          {setDate && asStatus === 'voting' && (
            <button type="button" className="ml-2 rounded-md border border-amber-600/50 bg-amber-500/20 px-2 py-0.5 font-semibold hover:bg-amber-500/30"
              onClick={() => setDate('voting_end_date', plus7())}>
              Keep voting open 7 more days
            </button>
          )}
        </div>
      )}
      <p className="mt-1 text-xs text-muted-foreground">
        Saved when you press Save. Readiness warnings never stop you; after this the dates move it on automatically.
        {challengeId && chosen.pub && <> <a href={`/challenges/${challengeId}`} target="_blank" rel="noopener noreferrer" className="font-semibold text-primary hover:underline">See the public page ↗</a></>}
      </p>
    </section>
  );
}
