import { Lock, Plus, Trash2 } from 'lucide-react';

// The competition rules: how winners are decided (server: CompetitionRules).
export const TIE_BREAKS = [
  { value: 'judge_score', label: "Higher average judges' score" },
  { value: 'public_votes', label: 'More counted public votes' },
  { value: 'criterion_theme_interpretation', label: 'Higher theme interpretation score' },
  { value: 'criterion_originality_creativity', label: 'Higher originality & creativity score' },
  { value: 'criterion_technical_skill', label: 'Higher technical skill score' },
  { value: 'criterion_emotional_impact', label: 'Higher emotional impact score' },
  { value: 'earliest_submission', label: 'Entry submitted first' },
  { value: 'none', label: 'None' },
];
export const UNRESOLVED = [
  { value: 'additional_judging', label: 'Extra judging round for the tied entries' },
  { value: 'additional_voting', label: 'Tie-break public vote between the tied entries' },
  { value: 'joint_winners', label: 'Joint winners share the place' },
  { value: 'manual_review', label: 'Documented review, approved by two administrators' },
];
const BASES = [
  { value: 'combined', label: 'Judges + public (weighted)' },
  { value: 'judges', label: 'Judges only' },
  { value: 'public', label: 'Public votes only' },
];
const DIVISIONS = ['', 'children', 'teens', 'adults', 'ndis'];

export const DEFAULT_RULES = {
  awards: [
    { key: 'official', label: 'Winner', basis: 'combined', places: 1, division: '' },
    { key: 'peoples_choice', label: "People's Choice", basis: 'public', places: 1, division: '' },
  ],
  tie_break_primary: 'judge_score',
  tie_break_secondary: 'public_votes',
  joint_winners_allowed: false,
  unresolved_tie_method: 'manual_review',
};

/** Fills in anything missing so the form always has a full set of rules. */
export function normaliseRules(r) {
  const rules = r && typeof r === 'object' ? r : {};
  return {
    ...DEFAULT_RULES,
    ...rules,
    awards: Array.isArray(rules.awards) && rules.awards.length ? rules.awards : DEFAULT_RULES.awards,
  };
}

/** Problems the server would refuse, said before saving. */
export function rulesProblems(r) {
  const out = [];
  const keys = new Set();
  (r.awards || []).forEach((a) => {
    if (!a.key) out.push('Every award needs a short key.');
    if (keys.has(a.key)) out.push(`Two awards have the key "${a.key}".`);
    keys.add(a.key);
    const p = Number(a.places);
    if (!(p >= 1 && p <= 10)) out.push(`"${a.label || a.key}" needs 1–10 places.`);
  });
  if (!(r.awards || []).length) out.push('Configure at least one award.');
  if (r.tie_break_primary !== 'none' && r.tie_break_primary === r.tie_break_secondary) {
    out.push('The secondary tie-break must differ from the primary.');
  }
  if (r.unresolved_tie_method === 'joint_winners' && !r.joint_winners_allowed) {
    out.push('Settling ties with joint winners needs joint winners to be allowed.');
  }
  return out;
}

const keyOf = (label) => String(label || '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '').slice(0, 40);

/**
 * Number of winners, award categories, primary and secondary tie-breaks,
 * joint winners and how a remaining tie is settled. Read-only once the
 * challenge is published (the rules are then locked and versioned).
 */
/**
 * The platform's fixed tie rule: equal final scores go to the entry with more
 * counted public votes, and if those are equal too, to the entry submitted
 * first. That always settles it, with nobody choosing.
 */
export const STANDARD_TIES = {
  tie_break_primary: 'public_votes',
  tie_break_secondary: 'earliest_submission',
  joint_winners_allowed: false,
  unresolved_tie_method: 'manual_review',
};
export const STANDARD_TIE_TEXT = 'If two entries tie, the one with more public votes wins. If their votes are equal too, the entry submitted first wins.';
const isStandardTies = (r) => Object.entries(STANDARD_TIES).every(([k, v]) => r[k] === v);

/** One award decided by judges + public over all entries, with the fixed tie rule: the usual set-up. */
export const SINGLE_AWARD_RULES = {
  ...DEFAULT_RULES,
  ...STANDARD_TIES,
  awards: [{ key: 'official', label: 'Winner', basis: 'combined', places: 1, division: '' }],
};

// section: 'awards' shows only the award categories (and every rule problem,
// so none hides in a folded part); 'ties' only the tie-break settings.
export default function CompetitionRulesFields({ value, onChange, locked = false, version = 0, compact = false, section, fixedTies = false }) {
  const showAwards = section !== 'ties';
  const showTies = section !== 'awards';
  const r = normaliseRules(value);
  const set = (k, v) => onChange({ ...r, [k]: v });
  const setAward = (i, k, v) => {
    const awards = r.awards.map((a, j) => (j === i ? { ...a, [k]: v } : a));
    onChange({ ...r, awards });
  };
  const addAward = () => {
    const n = r.awards.length + 1;
    onChange({ ...r, awards: [...r.awards, { key: `award_${n}`, label: `Award ${n}`, basis: 'combined', places: 1, division: '' }] });
  };
  const removeAward = (i) => onChange({ ...r, awards: r.awards.filter((_, j) => j !== i) });
  const problems = rulesProblems(r);
  if (section === 'ties' && fixedTies) {
    const standard = isStandardTies(r);
    return (
      <div className="rounded-xl border border-border p-3">
        <p className="text-xs font-bold uppercase tracking-wide text-muted-foreground">Ties</p>
        <p className="mt-1 text-sm">{STANDARD_TIE_TEXT}</p>
        {!standard && (
          <div className="mt-2 flex flex-wrap items-center gap-2 rounded-lg bg-amber-500/10 px-3 py-2 text-xs text-amber-800">
            <span>This challenge was saved with a different tie rule.</span>
            {!locked && <button type="button" onClick={() => onChange({ ...r, ...STANDARD_TIES })} className="font-semibold text-primary hover:underline">Use the standard rule</button>}
            {locked && <span>It is locked because entrants were told it.</span>}
          </div>
        )}
      </div>
    );
  }
  const input = 'c53-input';

  return (
    <fieldset disabled={locked} className="space-y-3 rounded-xl border border-border p-3">
      <legend className="px-1 text-xs font-bold uppercase tracking-wide text-muted-foreground">
        {section === 'ties' ? 'Ties' : section === 'awards' ? 'Award categories' : 'How winners are decided'}
      </legend>
      {locked && (
        <p className="flex items-center gap-1.5 text-xs text-muted-foreground">
          <Lock className="h-3.5 w-3.5" /> Locked at version {version || 1} since the challenge was published. Participants have seen these rules.
        </p>
      )}

      {showAwards && <div className="space-y-2">
        {r.awards.map((a, i) => (
          <div key={i} className="grid gap-2 rounded-lg border border-border p-2 sm:grid-cols-[1.4fr_1fr_0.6fr_0.9fr_auto] sm:items-end">
            <label className="text-xs font-semibold text-muted-foreground">Award
              <input className={input} value={a.label} onChange={(e) => {
                const label = e.target.value;
                const awards = r.awards.map((x, j) => (j === i
                  ? { ...x, label, key: ['official', 'peoples_choice'].includes(x.key) ? x.key : keyOf(label) || x.key }
                  : x));
                onChange({ ...r, awards });
              }} />
            </label>
            <label className="text-xs font-semibold text-muted-foreground">Decided by
              <select className={input} value={a.basis} onChange={(e) => setAward(i, 'basis', e.target.value)}>
                {BASES.map((b) => <option key={b.value} value={b.value}>{b.label}</option>)}
              </select>
            </label>
            <label className="text-xs font-semibold text-muted-foreground">Winners
              <input className={input} type="number" min="1" max="10" value={a.places}
                onChange={(e) => setAward(i, 'places', Math.max(1, Math.min(10, Number(e.target.value) || 1)))} />
            </label>
            {!compact && (
              <label className="text-xs font-semibold text-muted-foreground">Division
                <select className={input} value={a.division || ''} onChange={(e) => setAward(i, 'division', e.target.value)}>
                  {DIVISIONS.map((d) => <option key={d} value={d}>{d ? d[0].toUpperCase() + d.slice(1) : 'All entries'}</option>)}
                </select>
              </label>
            )}
            <button type="button" onClick={() => removeAward(i)} disabled={r.awards.length === 1}
              className="mb-1 inline-flex h-9 w-9 items-center justify-center rounded-lg text-muted-foreground hover:bg-muted hover:text-destructive disabled:opacity-30"
              aria-label={`Remove ${a.label}`}>
              <Trash2 className="h-4 w-4" />
            </button>
          </div>
        ))}
        {r.awards.length < 8 && (
          <button type="button" onClick={addAward} className="inline-flex items-center gap-1.5 text-sm font-semibold text-primary">
            <Plus className="h-4 w-4" /> Add an award category
          </button>
        )}
      </div>}

      {showTies && <div className="grid gap-2 sm:grid-cols-2">
        <label className="text-xs font-semibold text-muted-foreground">Tie-break, first
          <select className={input} value={r.tie_break_primary} onChange={(e) => set('tie_break_primary', e.target.value)}>
            {TIE_BREAKS.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
          </select>
        </label>
        <label className="text-xs font-semibold text-muted-foreground">Tie-break, then
          <select className={input} value={r.tie_break_secondary} onChange={(e) => set('tie_break_secondary', e.target.value)}>
            {TIE_BREAKS.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
          </select>
        </label>
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" checked={!!r.joint_winners_allowed} onChange={(e) => {
            const joint = e.target.checked;
            onChange({ ...r, joint_winners_allowed: joint,
              unresolved_tie_method: !joint && r.unresolved_tie_method === 'joint_winners' ? 'manual_review' : r.unresolved_tie_method });
          }} />
          Joint winners allowed
        </label>
        <label className="text-xs font-semibold text-muted-foreground">If still tied
          <select className={input} value={r.unresolved_tie_method} onChange={(e) => set('unresolved_tie_method', e.target.value)}>
            {UNRESOLVED.filter((u) => u.value !== 'joint_winners' || r.joint_winners_allowed)
              .map((u) => <option key={u.value} value={u.value}>{u.label}</option>)}
          </select>
        </label>
      </div>}
      {showAwards && problems.length > 0 && !locked && (
        <ul className="list-disc pl-5 text-xs text-destructive">{problems.map((p) => <li key={p}>{p}</li>)}</ul>
      )}
      {showTies && <p className="text-xs text-muted-foreground">
        Equal scores share a place (1, 1, 3). The tie-breaks apply in order; anything still tied is settled only as chosen above.
        These rules are shown to participants and lock when the challenge is published.
      </p>}
    </fieldset>
  );
}
