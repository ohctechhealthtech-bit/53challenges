// Shared labels + helpers for the All challenges admin section.

export const SORTS = [
  { value: '-created_date', label: 'Newest first' },
  { value: 'created_date', label: 'Oldest first' },
  { value: 'end_date', label: 'Closing soonest' },
  { value: '-submission_count', label: 'Most entries' },
  { value: 'title', label: 'Title A–Z' },
];

export const STATUS_LABELS = {
  draft: 'Draft',
  active: 'Open',
  voting: 'Voting',
  judging: 'Judging',
  completed: 'Finished',
  archived: 'Archived',
};

export const statusLabel = (v) => STATUS_LABELS[v] || v || '—';

export const titleCase = (v) =>
  String(v || '').replace(/_/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase()) || '—';

// Judging weights lock the moment a challenge leaves Draft.
export const weightsLocked = (challenge) => {
  if (!challenge?.id) return false;
  if (challenge.config_locked_at) return true;
  return (challenge.round_stage || challenge.status) !== 'draft';
};

export const fmtDate = (d) =>
  d ? new Date(d).toLocaleDateString('en-AU', { day: 'numeric', month: 'short', year: 'numeric' }) : '—';

// entry_fee is in dollars (the payment server charges it x 100 cents). This
// used to guess: anything from 1000 up was read as cents, so a A$1,000 fee
// showed as $10.
export const fmtFee = (dollars) => {
  const n = Number(dollars || 0);
  if (!n) return 'Free';
  return `A$${n.toFixed(2).replace(/\.00$/, '')}`;
};

// Date inputs speak YYYY-MM-DD; the parent stores full ISO timestamps.
export const toDay = (v) => (v ? String(v).slice(0, 10) : '');
export const toIso = (v) => (v ? `${String(v).slice(0, 10)}T00:00:00Z` : '');
// Date-and-time, for <input type="datetime-local">. The value is local time
// with no zone; it becomes a real instant only when saved.
const pad = (n) => String(n).padStart(2, '0');
export const toLocalDT = (v) => {
  if (!v) return '';
  const d = new Date(v);
  if (Number.isNaN(d.getTime())) return String(v).slice(0, 16);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
};
export const dtToIso = (v) => {
  if (!v) return '';
  const d = new Date(v);
  return Number.isNaN(d.getTime()) ? '' : d.toISOString();
};

// A challenge runs on Australian time in its own zone (server: ChallengeCatalog
// TIME_ZONES). An admin in Perth setting up a Sydney challenge types Sydney
// times, daylight saving included. A challenge with no zone keeps the old
// reading: the admin's own browser time.
export const CHALLENGE_TIME_ZONES = [
  { value: 'Australia/Sydney', label: 'Sydney (NSW)' },
  { value: 'Australia/Canberra', label: 'Canberra (ACT)' },
  { value: 'Australia/Melbourne', label: 'Melbourne (VIC)' },
  { value: 'Australia/Brisbane', label: 'Brisbane (QLD, no daylight saving)' },
  { value: 'Australia/Adelaide', label: 'Adelaide (SA)' },
  { value: 'Australia/Darwin', label: 'Darwin (NT, no daylight saving)' },
  { value: 'Australia/Perth', label: 'Perth (WA, no daylight saving)' },
  { value: 'Australia/Hobart', label: 'Hobart (TAS)' },
];

// Milliseconds the zone is ahead of UTC at that moment.
const zoneOffset = (date, tz) => {
  const m = {};
  new Intl.DateTimeFormat('en-US', {
    timeZone: tz, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit',
  }).formatToParts(date).forEach((p) => { m[p.type] = p.value; });
  const asUtc = Date.UTC(+m.year, +m.month - 1, +m.day, +m.hour, +m.minute, +m.second);
  return asUtc - Math.floor(date.getTime() / 1000) * 1000;
};

/** An instant shown as a datetime-local value in the challenge's zone. */
export const toZonedDT = (v, tz) => {
  if (!tz) return toLocalDT(v);
  if (!v) return '';
  const d = new Date(v);
  if (Number.isNaN(d.getTime())) return String(v).slice(0, 16);
  return new Date(d.getTime() + zoneOffset(d, tz)).toISOString().slice(0, 16);
};

/** A datetime-local value typed in the challenge's zone, as a UTC instant. */
export const zonedDtToIso = (v, tz) => {
  if (!tz) return dtToIso(v);
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(v || '');
  if (!m) return '';
  const wall = Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4], +m[5]);
  // Two passes settle the offset either side of a daylight-saving change.
  let t = wall - zoneOffset(new Date(wall), tz);
  t = wall - zoneOffset(new Date(t), tz);
  return new Date(t).toISOString();
};
