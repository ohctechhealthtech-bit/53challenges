import { useEffect, useRef, useState } from 'react';
import { Loader2, Lock } from 'lucide-react';
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogFooter } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import CheckboxGroup from '@/components/admin/challenges/CheckboxGroup';
import ChallengeAiSuggestButton from '@/components/admin/challenges/ChallengeAiSuggestButton';
import { statusLabel, titleCase, toLocalDT, dtToIso, weightsLocked } from '@/components/admin/challenges/challengeMeta';
import EntryTypeCards from '@/components/admin/challenges/EntryTypeCards';
import CoverImagePicker from '@/components/challenges/CoverImagePicker';
import JudgePicker, { inviteJudges } from '@/components/admin/challenges/JudgePicker';
import CompetitionRulesFields, { normaliseRules, rulesProblems } from '@/components/challenges/rules/CompetitionRulesFields';
import ChallengeIntroFields from '@/components/challenges/intro/ChallengeIntroFields';
import HideOnSiteNotice from '@/components/admin/challenges/HideOnSiteNotice';
import ChallengeMediaEditor from '@/components/admin/challenges/ChallengeMediaEditor';
import { CONTENT_TYPE_OPTIONS, normalizeContentType } from '@/lib/contentType';

const deepEqual = (a, b) => {
  if (a === b) return true;
  if (a == null || b == null) return a == b;
  if (Array.isArray(a) && Array.isArray(b)) {
    if (a.length !== b.length) return false;
    return a.every((v, i) => deepEqual(v, b[i]));
  }
  // Objects (the intro block) compare by content, so an untouched intro is
  // not re-sent on every edit.
  if (typeof a === 'object' && typeof b === 'object') return JSON.stringify(a) === JSON.stringify(b);
  return false;
};

const initial = (c, categories) => ({
  title: c?.title || '',
  theme: c?.theme || c?.title || '',
  description: c?.description || c?.brief || '',
  category: c?.category || categories?.[0]?.key || '',
  state: c?.state || '',
  season: c?.season || '',
  stage: c?.stage || 'state',
  status: c?.status || 'draft',
  start_date: toLocalDT(c?.start_date),
  end_date: toLocalDT(c?.end_date),
  voting_end_date: toLocalDT(c?.voting_end_date),
  // Voting opens when the challenge starts unless an admin picks another time.
  voting_start_date: toLocalDT(c?.voting_start_date || c?.start_date),
  cover_image: c?.cover_image || '',
  cover_video: c?.cover_video || '',
  entry_fee: c?.entry_fee ?? 0,
  accepted_entry_types: c?.accepted_entry_types || [],
  age_divisions: c?.age_divisions || [],
  judge_weight: c?.judge_weight ?? 70,
  public_weight: c?.public_weight ?? 30,
  judges_required: c?.judges_required ?? 3,
  content_type: normalizeContentType(c?.content_type),
  capacity_limit: c?.capacity_limit ?? 0,
  intro: c?.intro && typeof c.intro === 'object' ? c.intro : {},
  // How winners are decided; locked once the challenge is published.
  results_rules: normaliseRules(c?.results_rules),
});

export default function ChallengeFormDialog({
  open, onOpenChange, challenge, categories, reference, onSaved,
  // Optional overrides — lets other flows (e.g. converting a host request)
  // reuse this exact form with their own create call.
  titleText, submitLabel, intro, onSubmit,
  // When the challenge data is already complete (e.g. from a child-app
  // preview), skip the parent-API fetch and use the passed object as-is.
  skipFetch,
}) {
  const editing = !!challenge?.id;
  const [values, setValues] = useState(() => initial(challenge, categories));
  const [full, setFull] = useState(challenge);
  const [archived, setArchived] = useState(false);
  const [saving, setSaving] = useState(false);
  // Judges chosen in this form, invited once the challenge is saved.
  const [judgeEmails, setJudgeEmails] = useState([]);
  const savingRef = useRef(false);
  const [error, setError] = useState('');

  // Editing pulls the full record so weights, divisions and the archived-season
  // flag reflect what the parent actually stores.
  useEffect(() => {
    if (!editing || skipFetch) return;
    let cancelled = false;
    (async () => {
      try {
        const d = await adminChallengeApi.getChallenge({ id: challenge.id });
        if (cancelled) return;
        setFull(d.challenge || challenge);
        setArchived(!!d.season_archived);
        setValues(initial(d.challenge || challenge, categories));
      } catch (e) {
        if (!cancelled) setError(e.message);
      }
    })();
    return () => { cancelled = true; };
  }, [editing, challenge?.id]);

  // When skipFetch is true, the caller already has the full challenge object —
  // sync it into the form whenever the challenge changes.  Without this, the
  // useState initializer only runs once (on mount), so clicking Edit on a
  // different challenge shows the previous challenge's data.
  useEffect(() => {
    if (!skipFetch) return;
    setFull(challenge);
    setArchived(false);
    setValues(initial(challenge, categories));
    setError('');
  }, [skipFetch, challenge?.id]);

  const set = (k, v) => setValues((p) => {
    const next = { ...p, [k]: v };
    // Voting opens with the challenge by default: while "Voting opens" still
    // matches the start (or is empty), it follows the start time.
    if (k === 'start_date' && (!p.voting_start_date || p.voting_start_date === p.start_date)) {
      next.voting_start_date = v;
    }
    return next;
  });
  const locked = weightsLocked(full);
  // Never lock the form: archived-season challenges stay editable here. If the
  // platform refuses a save, its message is shown below the form.
  const readOnly = false;
  const missing = !values.theme.trim() || !values.description.trim() || !values.start_date || !values.end_date
    || (!full?.rules_locked && rulesProblems(values.results_rules).length > 0);

  const save = async () => {
    // A ref, not the `saving` state: the button is only re-rendered disabled
    // after the click, so a fast second click (or Enter) could start a second
    // create. Two "Six-Word Stories" challenges came from exactly that.
    if (savingRef.current) return;
    savingRef.current = true;
    setSaving(true);
    setError('');
    try {
      let payload;
      if (editing && !onSubmit) {
        // Edit: send only the fields that actually changed (deep-compare arrays).
        const orig = initial(full, categories);
        payload = {};
        const addIfChanged = (key, transform) => {
          const cur = values[key];
          const old = orig[key];
          if (!deepEqual(cur, old)) {
            payload[key] = transform ? transform(cur) : cur;
          }
        };
        addIfChanged('title', (v) => (v || '').trim() || values.theme.trim());
        addIfChanged('theme', (v) => v.trim());
        addIfChanged('description', (v) => v.trim());
        addIfChanged('category');
        addIfChanged('state');
        addIfChanged('season');
        addIfChanged('stage');
        addIfChanged('status');
        addIfChanged('start_date', (v) => dtToIso(v));
        addIfChanged('end_date', (v) => dtToIso(v));
        addIfChanged('voting_end_date', (v) => (v ? dtToIso(v) : null));
        addIfChanged('voting_start_date', (v) => (v ? dtToIso(v) : null));
        addIfChanged('cover_image', (v) => v.trim());
        addIfChanged('cover_video', (v) => (v || '').trim());
        addIfChanged('entry_fee', (v) => Number(v) || 0);
        addIfChanged('accepted_entry_types');
        addIfChanged('age_divisions');
        addIfChanged('content_type');
        addIfChanged('capacity_limit', (v) => Math.max(0, Number(v) || 0));
        addIfChanged('intro');
        if (!full?.rules_locked) addIfChanged('results_rules');
        // Weight fields are only writable while the challenge is still in Draft.
        if (!locked) {
          addIfChanged('judge_weight', (v) => Number(v));
          addIfChanged('public_weight', (v) => Number(v));
          addIfChanged('judges_required', (v) => Number(v));
        }
      } else {
        // Create or custom submit: send the full form.
        payload = {
          title: values.title.trim() || values.theme.trim(),
          theme: values.theme.trim(),
          description: values.description.trim(),
          category: values.category,
          state: values.state,
          season: values.season,
          stage: values.stage,
          status: values.status,
          start_date: dtToIso(values.start_date),
          end_date: dtToIso(values.end_date),
          ...(values.voting_end_date ? { voting_end_date: dtToIso(values.voting_end_date) } : {}),
          ...(values.voting_start_date ? { voting_start_date: dtToIso(values.voting_start_date) } : {}),
          cover_image: values.cover_image.trim(),
          cover_video: (values.cover_video || '').trim(),
          entry_fee: Number(values.entry_fee) || 0,
          accepted_entry_types: values.accepted_entry_types,
          age_divisions: values.age_divisions,
          judges_required: Number(values.judges_required),
          content_type: values.content_type,
          capacity_limit: Math.max(0, Number(values.capacity_limit) || 0),
          intro: values.intro,
          results_rules: values.results_rules,
          ...(locked ? {} : {
            judge_weight: Number(values.judge_weight),
            public_weight: Number(values.public_weight),
          }),
        };
      }
      // Marked Finished while voting is still open: the public pages treat it
      // as closed at once, so the dates and the status disagree.
      const votingEnds = values.voting_end_date ? new Date(dtToIso(values.voting_end_date)) : null;
      if (values.status === 'completed' && votingEnds && votingEnds > new Date()) {
        const close = window.confirm(
          `This challenge is marked Finished, but voting is set to close on ${votingEnds.toLocaleString('en-AU')}.\n\n`
          + 'OK: close voting now as well. Cancel: go back and change the status or dates.');
        if (!close) return;
        payload.voting_end_date = new Date().toISOString();
      }

      // Creating: refuse a silent second copy of the same challenge.
      if (!editing && !onSubmit) {
        try {
          const existing = await adminChallengeApi.listChallenges({ sort: '-created_date' });
          const title = (payload.title || '').trim().toLowerCase();
          const day = String(payload.start_date || '').slice(0, 10);
          const twin = (existing?.challenges || []).find((c) =>
            (c.title || c.theme || '').trim().toLowerCase() === title && String(c.start_date || '').slice(0, 10) === day);
          if (twin && !window.confirm(`"${twin.title || twin.theme}" with the same start date already exists. Create another one anyway?`)) return;
        } catch { /* the check is a courtesy; never block the create on it */ }
      }

      if (onSubmit) await onSubmit(payload);
      else {
        let savedId = challenge?.id;
        if (editing) await adminChallengeApi.updateChallenge({ id: challenge.id, challenge: payload });
        else savedId = (await adminChallengeApi.createChallenge({ challenge: payload }))?.id;
        if (savedId && judgeEmails.length) {
          const failed = await inviteJudges(savedId, judgeEmails);
          // The challenge is saved either way; the form closes so a second
          // save cannot create it twice. Failed invitations are said once.
          if (failed.length) {
            window.alert(`The challenge was saved, but some judges could not be invited:\n\n${failed.join('\n')}\n\n`
              + 'Add them from the challenge list ("Add judges") or the Judge panel tab.');
          }
        }
      }
      onSaved?.();
      onOpenChange(false);
    } catch (e) {
      setError(e.message);
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90vh] w-[95vw] overflow-y-auto sm:max-w-3xl">
        <DialogHeader>
          <DialogTitle>{titleText || (editing ? `Edit ${challenge.title || 'challenge'}` : 'Add challenge')}</DialogTitle>
        </DialogHeader>

        {intro && <p className="text-sm text-muted-foreground">{intro}</p>}

        {archived && <HideOnSiteNotice challenge={full || challenge} />}

        <div className="space-y-4">
          {!readOnly && (
            <ChallengeAiSuggestButton
              values={values}
              reference={reference}
              onApply={(patch) => setValues((p) => ({ ...p, ...patch }))}
            />
          )}

          <div className="grid gap-3 sm:grid-cols-2">
            <Text id="title" label="Title" value={values.title} disabled={readOnly} onChange={set} />
            <Text id="theme" label="Theme" required value={values.theme} disabled={readOnly} onChange={set} />
          </div>

          <Wrap id="description" label="Description" required>
            <textarea id="ch-description" rows={3} className="c53-input" disabled={readOnly} value={values.description} onChange={(e) => set('description', e.target.value)} />
          </Wrap>

          <ChallengeIntroFields value={values.intro} disabled={readOnly} onChange={(v) => set('intro', v)} />
          {editing && challenge?.id && <ChallengeMediaEditor challengeId={challenge.id} disabled={readOnly} />}

          <div className="grid gap-3 sm:grid-cols-3">
            <Wrap id="category" label="Category">
              <select id="ch-category" className="c53-input" disabled={readOnly} value={values.category} onChange={(e) => set('category', e.target.value)}>
                {(categories || []).map((c) => <option key={c.key} value={c.key}>{c.label}</option>)}
              </select>
            </Wrap>
            <Wrap id="state" label="State">
              <select id="ch-state" className="c53-input" disabled={readOnly} value={values.state} onChange={(e) => set('state', e.target.value)}>
                <option value="">Nationwide</option>
                {(reference?.states || []).map((s) => <option key={s} value={s}>{s}</option>)}
              </select>
            </Wrap>
            <Text id="season" label="Season" value={values.season} disabled={readOnly} onChange={set} placeholder="e.g. 2026" />
          </div>

          <div className="grid gap-3 sm:grid-cols-3">
            <Wrap id="stage" label="Stage">
              <select id="ch-stage" className="c53-input" disabled={readOnly} value={values.stage} onChange={(e) => set('stage', e.target.value)}>
                {(reference?.pipeline_stages || ['state']).map((s) => <option key={s} value={s}>{titleCase(s)}</option>)}
              </select>
            </Wrap>
            <Wrap id="status" label="Status">
              <select id="ch-status" className="c53-input" disabled={readOnly} value={values.status} onChange={(e) => set('status', e.target.value)}>
                {(reference?.statuses || ['draft']).map((s) => <option key={s} value={s}>{statusLabel(s)}</option>)}
              </select>
            </Wrap>
            {/* Dollars: the payment server charges entry_fee x 100 cents, so
                "30" is A$30. This used to say "(cents)", which would have
                charged entrants 100 times what the admin meant. */}
            <Text id="entry_fee" label="Entry fee (A$, incl. GST — 0 for free)" type="number" value={values.entry_fee} disabled={readOnly} onChange={set} />
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <Wrap id="content_type" label="Content type">
              <select id="ch-content_type" className="c53-input" disabled={readOnly} value={values.content_type} onChange={(e) => set('content_type', e.target.value)}>
                {CONTENT_TYPE_OPTIONS.map((o) => <option key={o.value} value={o.value}>{o.label} — {o.description}</option>)}
              </select>
            </Wrap>
            <Wrap id="capacity_limit" label="Participant capacity">
              <input id="ch-capacity_limit" type="number" min="0" className="c53-input" disabled={readOnly} placeholder="0 = no limit" value={values.capacity_limit} onChange={(e) => set('capacity_limit', e.target.value)} />
              <p className="mt-1 text-xs text-muted-foreground">Maximum approved entries. 0 = unlimited.</p>
            </Wrap>
          </div>

          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <Text id="start_date" label="Start date & time" type="datetime-local" required value={values.start_date} disabled={readOnly} onChange={set} />
            <Text id="end_date" label="Submission deadline" type="datetime-local" required value={values.end_date} disabled={readOnly} onChange={set} />
            <Text id="voting_start_date" label="Voting opens" type="datetime-local" value={values.voting_start_date} disabled={readOnly} onChange={set} />
            <Text id="voting_end_date" label="Voting closes" type="datetime-local" value={values.voting_end_date} disabled={readOnly} onChange={set} />
          </div>
          <p className="-mt-1 text-xs text-muted-foreground">
            Times are in your own timezone ({Intl.DateTimeFormat().resolvedOptions().timeZone}); visitors see them converted to theirs, with the zone shown.
            Entries open at the start time and close at the submission deadline. Voting runs from "Voting opens" (the start time unless you change it) until "Voting closes", after which the challenge shows as finished and results can be published. The vote buttons stay hidden until voting opens.
            While the status is Draft the page stays private{editing && challenge?.id ? <>: <a href={`/challenges/${challenge.id}`} target="_blank" rel="noopener noreferrer" className="font-semibold text-primary hover:underline">preview the public page ↗</a></> : '.'}
          </p>

          <Wrap id="cover_image" label="Cover image or video">
            <CoverImagePicker value={values.cover_image} video={values.cover_video} disabled={readOnly} onChange={(v) => set('cover_image', v)} onVideoChange={(v) => set('cover_video', v)} />
          </Wrap>

          <Wrap id="accepted_entry_types" label="Entry types accepted">
            <EntryTypeCards
              options={reference?.entry_types || []}
              values={values.accepted_entry_types}
              disabled={readOnly}
              onChange={(v) => set('accepted_entry_types', v)}
            />
            <p className="mt-1 text-xs text-muted-foreground">Leave all unticked to accept every type.</p>
          </Wrap>

          <CheckboxGroup
            label="Age divisions"
            options={reference?.age_divisions || []}
            values={values.age_divisions}
            disabled={readOnly}
            onChange={(v) => set('age_divisions', v)}
          />

          <div className="grid gap-3 sm:grid-cols-3">
            <Text id="judge_weight" label="Judge weight" type="number" value={values.judge_weight} disabled={readOnly || locked} onChange={set} />
            <Text id="public_weight" label="Public weight" type="number" value={values.public_weight} disabled={readOnly || locked} onChange={set} />
            <Text id="judges_required" label="Judges required" type="number" value={values.judges_required} disabled={readOnly || locked} onChange={set} />
          </div>

          <CompetitionRulesFields
            value={values.results_rules}
            onChange={(v) => set('results_rules', v)}
            locked={!!full?.rules_locked || readOnly}
            version={full?.rules_version}
          />

          {!onSubmit && (
            <JudgePicker
              challengeId={editing ? challenge.id : null}
              required={values.judges_required}
              selected={judgeEmails}
              onChange={setJudgeEmails}
              disabled={readOnly}
            />
          )}

          {Number(values.judge_weight) + Number(values.public_weight) !== 100 && !readOnly && !locked && (
            <p className="text-xs text-destructive">Judge and public weights must add up to 100.</p>
          )}
          {locked && !readOnly && (
            <p className="flex items-center gap-1.5 text-xs text-muted-foreground">
              <Lock className="h-3.5 w-3.5" /> Locked once the challenge leaves Draft.
            </p>
          )}

          {missing && !readOnly && (
            <p className="text-xs text-muted-foreground">Theme, description, start date and end date are required.</p>
          )}
          {error && <p className="text-sm text-destructive">{error}</p>}
        </div>

        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>Cancel</Button>
          <Button onClick={save} disabled={saving || readOnly || missing}>
            {saving && <Loader2 className="h-4 w-4 animate-spin" />} {submitLabel || (editing ? 'Save changes' : 'Create challenge')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

function Wrap({ id, label, required, children }) {
  return (
    <div>
      <label htmlFor={`ch-${id}`} className="mb-1.5 block text-xs font-bold uppercase tracking-wide text-muted-foreground">
        {label}{required && <span className="ml-0.5 text-destructive">*</span>}
      </label>
      {children}
    </div>
  );
}

function Text({ id, label, value, type = 'text', required, disabled, placeholder, onChange }) {
  return (
    <Wrap id={id} label={label} required={required}>
      <input
        id={`ch-${id}`}
        type={type}
        className="c53-input"
        placeholder={placeholder}
        disabled={disabled}
        value={value}
        onChange={(e) => onChange(id, e.target.value)}
      />
    </Wrap>
  );
}