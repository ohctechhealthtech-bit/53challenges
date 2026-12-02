// Ranks roster judges for a challenge panel, from what the challenge says
// (category, entry types, state, stage, dates) and what each judge gave on
// their application (expertise, state, availability) plus their level and
// current workload. Pure functions: JudgeAssignmentsPanel shows the result
// and the admin decides who is invited.

const norm = (v) => String(v || '').toLowerCase().trim().replace(/[\s-]+/g, '_');

// Words in a challenge's category (the categories are admin-defined, so we
// read the slug and name rather than relying on a fixed list) → disciplines.
const CATEGORY_KEYWORDS = [
  { keys: ['photo', 'camera', 'lens'], discipline: 'photography' },
  { keys: ['writ', 'story', 'poet', 'poem', 'essay', 'word', 'book', 'idea'], discipline: 'writing_storytelling' },
  { keys: ['dance', 'choreo'], discipline: 'dance' },
  { keys: ['perform', 'voice', 'sing', 'music', 'acting', 'theatre', 'comedy', 'speak'], discipline: 'performance_voice' },
  { keys: ['digital', 'film', 'video', 'anim', 'design', 'game', 'code', 'tech', 'studio'], discipline: 'digital_creativity' },
  { keys: ['art', 'paint', 'draw', 'craft', 'visual', 'sculpt', 'mak', 'illustr'], discipline: 'visual_arts' },
  { keys: ['open', 'experiment', 'any', 'mixed'], discipline: 'open_experimental' },
];

// What each entry type a challenge accepts asks of its judges.
const ENTRY_TYPE_DISCIPLINES = {
  image: ['visual_arts', 'photography'],
  video: ['digital_creativity', 'performance_voice', 'dance'],
  audio: ['performance_voice'],
  text: ['writing_storytelling'],
  document: ['writing_storytelling'],
  link: ['digital_creativity'],
};

const LEVEL_RANK = { state: 1, national: 2, overall: 3 };
const STAGE_RANK = { state: 1, national: 2, grand_final: 3 };

export const WEIGHTS = { expertise: 45, availability: 20, level: 15, state: 10, workload: 10 };

/** The disciplines a challenge needs, strongest first. */
export function challengeDisciplines(challenge, categories = []) {
  const primary = new Set();
  const secondary = new Set();
  const cat = categories.find((c) => norm(c.key || c.slug) === norm(challenge?.category));
  const text = `${challenge?.category || ''} ${cat?.name || cat?.label || ''}`.toLowerCase();
  // A category slug that is itself a discipline ("photography").
  if (CATEGORY_KEYWORDS.some((k) => k.discipline === norm(challenge?.category))) primary.add(norm(challenge.category));
  for (const { keys, discipline } of CATEGORY_KEYWORDS) {
    if (keys.some((k) => text.includes(k))) primary.add(discipline);
  }
  for (const t of challenge?.accepted_entry_types || []) {
    for (const d of ENTRY_TYPE_DISCIPLINES[norm(t)] || []) if (!primary.has(d)) secondary.add(d);
  }
  return { primary: [...primary], secondary: [...secondary] };
}

/** The days judges will be scoring: submissions close → voting closes (two weeks if unset). */
export function judgingWindow(challenge) {
  const start = new Date(challenge?.end_date || challenge?.submission_ends_at || Date.now());
  let end = new Date(challenge?.voting_end_date || challenge?.voting_ends_at || 0);
  if (Number.isNaN(start.getTime())) return null;
  if (Number.isNaN(end.getTime()) || end <= start) end = new Date(start.getTime() + 14 * 86400000);
  let weekdays = 0;
  let weekends = 0;
  for (let t = start.getTime(); t < end.getTime() && weekdays + weekends < 120; t += 86400000) {
    const day = new Date(t).getDay();
    if (day === 0 || day === 6) weekends += 1; else weekdays += 1;
  }
  return { start, end, weekdays, weekends, days: weekdays + weekends };
}

function availabilityScore(availability, window) {
  const a = (availability || []).map(norm);
  if (a.length === 0) return { score: 0.4, note: 'No availability given' };
  if (a.some((x) => x.includes('any'))) return { score: 1, note: 'Available any time' };
  if (!window || window.days === 0) return { score: 0.7, note: `Available ${a.join(', ').replace(/_/g, ' ')}` };
  let covered = 0;
  if (a.some((x) => x.includes('weekday'))) covered += window.weekdays;
  if (a.some((x) => x.includes('weekend'))) covered += window.weekends;
  // Evenings work on any day, but give less scoring time than a full day.
  const evenings = a.some((x) => x.includes('evening'));
  const score = Math.min(1, covered / window.days + (evenings ? 0.6 * (1 - covered / window.days) : 0));
  let note;
  if (score >= 0.99) note = 'Free across the judging window';
  else if (covered === 0 && evenings) note = 'Evenings only';
  else note = `Free on ${covered} of ${window.days} judging days${evenings ? ', evenings on the rest' : ''}`;
  return { score, note };
}

/**
 * Scores one judge for a challenge. Returns { score 0-100, eligible, reasons[], warnings[] }.
 * Not eligible: inactive, or no expertise in anything the challenge needs.
 */
export function scoreJudge(judge, challenge, { needs, window } = {}) {
  const n = needs || challengeDisciplines(challenge);
  const w = window === undefined ? judgingWindow(challenge) : window;
  const reasons = [];
  const warnings = [];

  const own = new Set([...(judge.disciplines || []), ...(judge.categories || [])].map(norm));
  const applied = new Set((judge.applied_categories || []).map(norm));
  const hitPrimary = n.primary.filter((d) => own.has(d));
  const hitSecondary = n.secondary.filter((d) => own.has(d));
  const hitApplied = [...n.primary, ...n.secondary].filter((d) => !own.has(d) && applied.has(d));
  let expertise = 0;
  if (hitPrimary.length) expertise = 1;
  else if (hitSecondary.length) expertise = 0.7;
  else if (hitApplied.length) expertise = 0.5;
  else if (own.has('open_experimental')) expertise = 0.35;
  else if (n.primary.length === 0 && n.secondary.length === 0) expertise = 0.5;
  const label = (d) => d.replace(/_/g, ' ');
  if (hitPrimary.length) reasons.push(`Expert in ${hitPrimary.map(label).join(', ')}`);
  else if (hitSecondary.length) reasons.push(`Knows ${hitSecondary.map(label).join(', ')} (entry types)`);
  else if (hitApplied.length) reasons.push(`Applied for ${hitApplied.map(label).join(', ')}`);
  else if (expertise > 0 && own.has('open_experimental')) reasons.push('Open / experimental judge');
  else warnings.push('No matching expertise');

  const avail = availabilityScore(judge.availability, w);
  (avail.score >= 0.7 ? reasons : warnings).push(avail.note);

  const need = STAGE_RANK[norm(challenge?.stage)] || 1;
  const has = LEVEL_RANK[norm(judge.level)] || 1;
  const level = has >= need ? 1 : has === need - 1 ? 0.4 : 0;
  if (has >= need) reasons.push(`${judge.level || 'state'} level`);
  else warnings.push(`Level ${judge.level || 'state'} is below the ${label(norm(challenge?.stage))} stage`);

  const chState = String(challenge?.state || '').toUpperCase();
  const jState = String(judge.state || '').toUpperCase();
  let state = 0.6; // national challenge or unknown state: neutral
  if (chState && jState && chState.length <= 3) {
    state = chState === jState ? 1 : 0.3;
    if (chState === jState) reasons.push(`Based in ${jState}`);
  }

  const load = (judge.accepted_count || 0) + (judge.pending_count || 0);
  const workload = load === 0 ? 1 : load === 1 ? 0.75 : load === 2 ? 0.5 : 0.2;
  if (load >= 3) warnings.push(`Already on ${load} panels`);
  else if (load === 0) reasons.push('No other panels right now');

  const score = Math.round(
    WEIGHTS.expertise * expertise + WEIGHTS.availability * avail.score + WEIGHTS.level * level
    + WEIGHTS.state * state + WEIGHTS.workload * workload,
  );
  const eligible = judge.active !== false && expertise > 0;
  if (judge.active === false) warnings.unshift('Inactive');
  return { score, eligible, reasons, warnings };
}

/** Ranks every judge not already on the panel, best first. */
export function rankJudges(judges, challenge, { exclude = new Set(), categories = [] } = {}) {
  const needs = challengeDisciplines(challenge, categories);
  const window = judgingWindow(challenge);
  return judges
    .filter((j) => j.email && !exclude.has(j.email))
    .map((j) => ({ judge: j, ...scoreJudge(j, challenge, { needs, window }) }))
    .sort((a, b) => (b.eligible - a.eligible) || (b.score - a.score));
}
