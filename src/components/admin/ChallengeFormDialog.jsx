import { useEffect, useMemo, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, ListChecks, Loader2, Lock, RotateCcw, Wand2 } from 'lucide-react';
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogFooter } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import CheckboxGroup from '@/components/admin/challenges/CheckboxGroup';
import ChallengeAiSuggestButton from '@/components/admin/challenges/ChallengeAiSuggestButton';
import { titleCase, toZonedDT, zonedDtToIso, weightsLocked, CHALLENGE_TIME_ZONES } from '@/components/admin/challenges/challengeMeta';
import EntryTypeCards from '@/components/admin/challenges/EntryTypeCards';
import CoverImagePicker from '@/components/challenges/CoverImagePicker';
import JudgePicker, { inviteJudges } from '@/components/admin/challenges/JudgePicker';
import MarketingChannels from '@/components/admin/challenges/MarketingChannels';
import CompetitionRulesFields, { normaliseRules, rulesProblems, SINGLE_AWARD_RULES } from '@/components/challenges/rules/CompetitionRulesFields';
import HideOnSiteNotice from '@/components/admin/challenges/HideOnSiteNotice';
import ChallengeMediaEditor from '@/components/admin/challenges/ChallengeMediaEditor';
import SignOffChecklist from '@/components/readiness/SignOffChecklist';
import TabAiSuggest from '@/components/admin/challenges/TabAiSuggest';
import { CONTENT_TYPE_OPTIONS, normalizeContentType } from '@/lib/contentType';
import { readinessApi } from '@/lib/readinessApi';
import ReadinessSummary from '@/components/readiness/ReadinessSummary';
import RequirementList from '@/components/readiness/RequirementList';
import { defaultPrizes } from '@/lib/challengeDefaults';
import StatusPicker, { applyStatus, currentStatus } from '@/components/admin/challenges/StatusPicker';
import { Collapse } from '@/components/readiness/ReadinessBits';
import {
  StructureReadiness, JudgingReadiness, FinanceReadiness, LegalReadiness, TechnicalReadiness, MarketingReadiness,
  StructureFormat, ExpectedEntriesField, WorkloadCalculator,
  FinancePrizes, FinanceBudget, FinanceProjection,
  LegalPolicies, ForecastPanel,
} from '@/components/readiness/ReadinessSections';

// The nine wizard sections, and the readiness category each one reports on.
const STEPS = [
  { key: 'details', label: 'Details', category: 'details' },
  { key: 'structure', label: 'Structure & Rules', category: 'structure' },
  { key: 'judging', label: 'Judges & Judging', category: 'judging' },
  // Staffing is not planned per challenge any more; kept so step numbers stay put.
  { key: 'staffing', label: 'Staffing', category: 'staffing', hidden: true },
  { key: 'finance', label: 'Finance, Budget & Prizes', category: 'finance' },
  { key: 'legal', label: 'Legal, Insurance & Child Safety', category: 'legal' },
  { key: 'technical', label: 'Technical Readiness', category: 'technical' },
  { key: 'marketing', label: 'Marketing', category: 'marketing' },
  { key: 'review', label: 'Final Review & Launch', category: null },
];

// The quick layout: the same fields and checks as the nine sections, fewer
// tabs, optional parts folded. Planning needs a saved challenge.
const TABS = [
  { key: 'essentials', label: 'Essentials', categories: ['details'] },
  { key: 'rules', label: 'Judges & Rules', categories: ['structure', 'judging'] },
  { key: 'prizes', label: 'Prizes & Fees', categories: ['finance'] },
  { key: 'check', label: 'Launch checklist', categories: null },
  // Marketing is optional: no readiness badge.
  { key: 'planning', label: 'Marketing', categories: [] },
];
const TAB_FOR_CATEGORY = {
  details: 'essentials', structure: 'rules', judging: 'rules', finance: 'prizes',
  legal: 'check', technical: 'check', staffing: 'check', marketing: 'planning',
};
const OPEN_STATUSES = ['action_required', 'failed', 'expired', 'pending_review'];

const optValue = (o) => (typeof o === 'string' ? o : o?.value ?? o?.key);

/**
 * The usual values for anything left empty: entries open tomorrow 9 am for
 * four weeks, voting opens with entries and closes a week after they do,
 * Sydney time, this season, every age division except NDIS (an NDIS division
 * is a deliberate choice). Entry types stay empty: that already means every
 * type. Nothing filled in is changed. withDates also fills the two dates the
 * Essentials ask for; on save they are required instead.
 */
export function withAdvancedDefaults(p, reference, { withDates = false } = {}) {
  const pad = (n) => String(n).padStart(2, '0');
  const dt = (d, hh, mm) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(hh)}:${pad(mm)}`;
  const parse = (s) => { const d = s ? new Date(s) : null; return d && !Number.isNaN(d.getTime()) ? d : null; };
  const next = { ...p };
  const tomorrow = new Date(); tomorrow.setDate(tomorrow.getDate() + 1);
  if (withDates && !next.start_date) next.start_date = dt(tomorrow, 9, 0);
  if (withDates && !next.end_date) {
    const end = new Date(parse(next.start_date) || tomorrow); end.setDate(end.getDate() + 28);
    next.end_date = dt(end, 23, 59);
  }
  if (!next.voting_start_date && next.start_date) next.voting_start_date = next.start_date;
  const end = parse(next.end_date);
  if (!next.voting_end_date && end) { const v = new Date(end); v.setDate(v.getDate() + 7); next.voting_end_date = dt(v, 20, 0); }
  if (!next.time_zone && CHALLENGE_TIME_ZONES.some((z) => z.value === 'Australia/Sydney')) next.time_zone = 'Australia/Sydney';
  if (!next.season) next.season = String((parse(next.start_date) || tomorrow).getFullYear());
  if (!(next.age_divisions || []).length) {
    next.age_divisions = (reference?.age_divisions || []).map(optValue).filter((v) => v && v !== 'ndis');
  }
  return next;
}
const draftKey = (id) => 'c53:challenge-draft:' + (id || 'new');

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
  // New challenges follow their dates (server: StatusAutomationService);
  // older ones keep a hand-set status until an admin switches this on.
  // Lifecycle mode: manual | automatic | approval_gated. New admin challenges
  // default to automatic; older ones stay as they were.
  // Always automatic now: the status follows the dates (Open, Voting, Closes,
  // Judging, Results, Complete). Saving an older manual challenge switches it.
  status_mode: 'automatic',
  // The status chosen on the last step (applied after saving).
  go_status: currentStatus(c),
  // A reason, needed when switching an automatic challenge to manual.
  status_reason: '',
  // New challenges run on Sydney time unless changed; older ones have no zone
  // and keep reading dates in the admin's own browser time.
  time_zone: c?.time_zone || (c?.id ? '' : 'Australia/Sydney'),
  // Pause, postpone or cancel without changing the dates (shown on every page).
  availability_state: c?.availability?.state || 'normal',
  availability_message: c?.availability?.message || '',
  start_date: toZonedDT(c?.start_date, zoneFor(c)),
  end_date: toZonedDT(c?.end_date, zoneFor(c)),
  voting_end_date: toZonedDT(c?.voting_end_date, zoneFor(c)),
  // Voting opens when the challenge starts unless an admin picks another time.
  voting_start_date: toZonedDT(c?.voting_start_date || c?.start_date, zoneFor(c)),
  cover_image: c?.cover_image || '',
  cover_video: c?.cover_video || '',
  // Social media accounts (ids) to post this challenge on. null on a new
  // challenge until the accounts load: then every active one is ticked.
  marketing_channels: c?.id ? (c.marketing_channels || []) : null,
  // Optional text shown to entrants on the entry form.
  safety_notes: c?.safety_notes || '',
  entry_fee: c?.entry_fee ?? 0,
  accepted_entry_types: c?.accepted_entry_types || [],
  age_divisions: c?.age_divisions || [],
  judge_weight: c?.judge_weight ?? 70,
  public_weight: c?.public_weight ?? 30,
  // One judge is enough by default; raise it for bigger challenges. Saved
  // challenges without a number keep the old default of 3.
  judges_required: c?.judges_required ?? (c?.id ? 3 : 1),
  content_type: normalizeContentType(c?.content_type),
  capacity_limit: c?.capacity_limit ?? 0,
  intro: c?.intro && typeof c.intro === 'object' ? c.intro : {},
  // How winners are decided; locked once the challenge is published.
  // A new challenge starts with one award (judges + public, all entries);
  // more are one click away. Saved challenges keep exactly what they have.
  results_rules: !c?.id && !c?.results_rules ? SINGLE_AWARD_RULES : normaliseRules(c?.results_rules),
  // Pre-competition readiness answers (wizard sections 2-8). A new challenge
  // starts with the standard conflict-of-interest rule: the conflicted judge
  // steps aside and the entry is averaged over the others.
  readiness: c?.id
    ? (c?.readiness && typeof c.readiness === 'object' ? c.readiness : {})
    : (() => {
      // New (also converted from a host request, whose answers come in
      // c.readiness): the standard rule and budget fill what was not given.
      // Standard budget: Masters > Challenge budget ($100 to 1st place until
      // it loads), replaced by the admin's setting while still untouched.
      const given = c?.readiness && typeof c.readiness === 'object' ? c.readiness : {};
      const prizes = given.finance?.prizes?.length ? given.finance.prizes : defaultPrizes();
      return {
        ...given,
        judging: { conflict_policy: 'recuse_and_rescale', ...(given.judging || {}) },
        finance: { ...(given.finance || {}), prizes },
      };
    })(),
  // When voting closes the server freezes the vote and picks the finalists
  // (server: CompetitionAutomationService). Challenges created before this
  // have it off and keep working exactly as before.
  automation_enabled: c?.automation ? !!c.automation.enabled : !c?.id,
  finalists_count: c?.finalists?.count ?? 10,
  finalists_tie_break: c?.finalists?.tie_break || 'earliest_submission',
  finalists_per_division: !!c?.finalists?.per_division,
});

const zoneFor = (c) => c?.time_zone || (c?.id ? '' : 'Australia/Sydney');

const FINALIST_TIE_BREAKS = [
  { value: 'earliest_submission', label: 'Earliest submission goes through' },
  { value: 'include_all_tied', label: 'Every tied entry goes through' },
  { value: 'review', label: 'Hold for an admin review' },
];

// The form keeps these flat; the server stores them as objects.
const automationPayload = (v) => ({
  finalists: {
    count: Math.round(Number(v.finalists_count)) || 10,
    tie_break: v.finalists_tie_break,
    per_division: !!v.finalists_per_division,
  },
  automation: { enabled: !!v.automation_enabled },
});

export default function ChallengeFormDialog({
  open, onOpenChange, challenge, categories, reference, onSaved,
  // Optional overrides — lets other flows (e.g. converting a host request)
  // reuse this exact form with their own create call.
  titleText, submitLabel, intro, onSubmit,
  // When the challenge data is already complete (e.g. from a child-app
  // preview), skip the parent-API fetch and use the passed object as-is.
  skipFetch,
  // Converting a host request: emails its waiting judges their join link again.
  onResendHostJudges,
}) {
  const editing = !!challenge?.id;
  const [values, setValues] = useState(() => initial(challenge, categories));
  const [full, setFull] = useState(challenge);
  const [archived, setArchived] = useState(false);
  const [saving, setSaving] = useState(false);
  // Judges chosen in this form, invited once the challenge is saved.
  const [judgeEmails, setJudgeEmails] = useState([]);
  const [judgeWithdraw, setJudgeWithdraw] = useState([]);
  const savingRef = useRef(false);
  const [error, setError] = useState('');
  const [step, setStep] = useState('essentials');
  // Quick view by default: Essentials + Launch checklist. The nine full
  // sections are one click away for anyone who needs them.
  const [showAll, setShowAll] = useState(false);
  const CHECK = 'check';
  const [report, setReport] = useState(null);
  const [reportBusy, setReportBusy] = useState(false);
  const [reportError, setReportError] = useState('');
  const [restorable, setRestorable] = useState(null);
  const [autosaved, setAutosaved] = useState('');
  const loadedRef = useRef(false);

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
  const setR = (k, v) => setValues((p) => ({ ...p, readiness: { ...(p.readiness || {}), [k]: v } }));

  const applyDefaults = () => setValues((p) => withAdvancedDefaults(p, reference, { withDates: true }));
  const [showNdis, setShowNdis] = useState(false);
  // Ticked sign-offs ({ code: reference }) and any the server refused.
  const [ticks, setTicks] = useState({});
  const [tickFailures, setTickFailures] = useState({});
  const canPlan = !onSubmit;
  // Judges are picked here for new and saved challenges, and when converting a
  // host request (its prefill names the host's judges).
  const showJudges = !onSubmit || Array.isArray(challenge?.judge_emails);

  // Active social media accounts for the Marketing tab. A new challenge
  // starts with all of them ticked.
  const [channels, setChannels] = useState(null);
  useEffect(() => {
    if (!open || onSubmit) return undefined;
    let alive = true;
    adminChallengeApi.mastersGet()
      .then((d) => {
        if (!alive) return;
        const list = (d?.channels || []).filter((x) => x.is_active !== false);
        setChannels(list);
        setValues((p) => {
          let n = p.marketing_channels == null ? { ...p, marketing_channels: list.map((x) => x.id) } : p;
          const prizes = p.readiness?.finance?.prizes;
          if (!challenge?.id && d?.defaults && JSON.stringify(prizes) === JSON.stringify(defaultPrizes())) {
            const r = n.readiness || {};
            n = { ...n, readiness: { ...r, finance: { ...(r.finance || {}), prizes: defaultPrizes(d.defaults) } } };
          }
          return n;
        });
      })
      .catch(() => { if (alive) setChannels([]); });
    return () => { alive = false; };
  }, [open, onSubmit]);
  const tabs = TABS.filter((t) => !t.savedOnly || canPlan);
  // Where a readiness category is edited, in whichever layout is showing.
  const jump = (cat) => {
    if (showAll) {
      const i = STEPS.findIndex((x) => x.category === cat && !x.hidden);
      if (i >= 0) setStep(i);
      return;
    }
    const tab = TAB_FOR_CATEGORY[cat] || CHECK;
    setStep(tab === 'planning' && !canPlan ? CHECK : tab);
  };

  // A draft autosaved on this device and never saved to the server can be restored.
  useEffect(() => {
    if (!open) return undefined;
    setStep('essentials');
    setShowAll(false);
    setShowNdis(false);
    // A host request being converted: its consents start ticked and its
    // judges start chosen, for the admin to review.
    setTicks(challenge?.id ? {} : Object.fromEntries((challenge?.consent_ticks || []).map((code) => [code, ''])));
    if (!challenge?.id) setJudgeEmails(challenge?.judge_emails || []);
    setTickFailures({});
    loadedRef.current = false;
    try {
      const raw = localStorage.getItem(draftKey(challenge?.id));
      const d = raw ? JSON.parse(raw) : null;
      setRestorable(d && d.values ? d : null);
    } catch { setRestorable(null); }
    const t = setTimeout(() => { loadedRef.current = true; }, 1500);
    return () => clearTimeout(t);
  }, [open, challenge?.id]);

  // Autosave: every change is kept on this device; an existing challenge's
  // readiness answers are also saved to the server (they never change its
  // status or dates, so this is safe even while it is live).
  const readinessJson = JSON.stringify(values.readiness || {});
  useEffect(() => {
    if (!open || !loadedRef.current) return undefined;
    const t = setTimeout(() => {
      try { localStorage.setItem(draftKey(challenge?.id), JSON.stringify({ at: new Date().toISOString(), values })); } catch { /* storage full */ }
      setAutosaved(new Date().toLocaleTimeString('en-AU', { hour: '2-digit', minute: '2-digit' }));
    }, 800);
    return () => clearTimeout(t);
  }, [values, open]);
  useEffect(() => {
    if (!open || !editing || onSubmit || !loadedRef.current) return undefined;
    const t = setTimeout(async () => {
      try {
        const rep = await readinessApi.saveConfig(challenge.id, values.readiness || {});
        setReport(rep);
        setFull((f) => (f ? { ...f, readiness: values.readiness } : f));
      } catch (e) { setReportError(e.message); }
    }, 2000);
    return () => clearTimeout(t);
  }, [readinessJson]);

  // Live readiness of the form as it stands (nothing is saved by this).
  const liveKey = useMemo(() => JSON.stringify({ ...values, intro: undefined }), [values]);
  useEffect(() => {
    if (!open) return undefined;
    let cancelled = false;
    const t = setTimeout(async () => {
      setReportBusy(true);
      try {
        const body = {
          ...values,
          title: values.title || values.theme,
          start_date: values.start_date ? toIso(values.start_date) : null,
          end_date: values.end_date ? toIso(values.end_date) : null,
          voting_end_date: values.voting_end_date ? toIso(values.voting_end_date) : null,
          voting_start_date: values.voting_start_date ? toIso(values.voting_start_date) : null,
          entry_fee: Number(values.entry_fee) || 0,
          judge_weight: Number(values.judge_weight),
          public_weight: Number(values.public_weight),
          judges_required: Number(values.judges_required),
          ...automationPayload(values),
        };
        ['status_mode', 'status_reason', 'time_zone', 'automation_enabled', 'finalists_count', 'finalists_tie_break', 'finalists_per_division', 'availability_state', 'availability_message']
          .forEach((k) => delete body[k]);
        if (values.time_zone) body.time_zone = values.time_zone;
        delete body.status;
        const rep = await readinessApi.previewCalc(editing ? challenge.id : '', body);
        if (!cancelled) { setReport(rep); setReportError(''); }
      } catch (e) {
        if (!cancelled) setReportError(e.message);
      } finally {
        if (!cancelled) setReportBusy(false);
      }
    }, 700);
    return () => { cancelled = true; clearTimeout(t); };
  }, [liveKey, open]);

  const stepIssues = (cat) => (report?.requirements || [])
    .filter((r) => r.category === cat && r.critical && ['action_required', 'failed', 'expired'].includes(r.status)).length;

  const locked = weightsLocked(full);
  const toIso = (v) => zonedDtToIso(v, values.time_zone);
  // Never lock the form: archived-season challenges stay editable here. If the
  // platform refuses a save, its message is shown below the form.
  const readOnly = false;
  // Leaving automatic management needs a reason (kept in the status history).
  const leavingAuto = editing && !onSubmit && !full?.status_schedule?.host
    && (full?.status_schedule?.mode || 'manual') !== 'manual' && values.status_mode === 'manual';
  // A new challenge with nothing typed yet: the standard settings already
  // pass many automatic checks, so a score now would mean nothing. Show 0%
  // and no tab badges until the creator starts on Essentials.
  const notStarted = !editing && !(values.title || '').trim() && !(values.theme || '').trim()
    && !(values.description || '').trim() && !values.start_date && !values.end_date;
  const missing = (leavingAuto && values.status_reason.trim().length < 5) || !values.theme.trim() || !values.description.trim() || !values.start_date || !values.end_date
    || (!full?.rules_locked && rulesProblems(values.results_rules).length > 0)
    || !(Number(values.finalists_count) >= 1 && Number(values.finalists_count) <= 50);

  // Creating fills whatever Advanced field was left empty with the usual
  // value first; editing never adds anything to a saved challenge.
  const save = () => {
    if (editing) return saveWith(values);
    const filled = withAdvancedDefaults(values, reference);
    setValues(filled);
    return saveWith(filled);
  };

  const saveWith = async (values) => {
    const toIso = (v) => zonedDtToIso(v, values.time_zone);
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
        const savedMode = full?.status_auto
          ? (full.status_auto.mode || (full.status_auto.enabled ? 'automatic' : 'manual')) : 'manual';
        if (savedMode !== 'automatic') payload.status_auto = { mode: 'automatic' };
        // An automatic challenge's status changes only through the exceptions
        // in StatusControl, which save on their own.
        if (values.status_mode === 'manual') addIfChanged('status');
        if (values.availability_state !== orig.availability_state || values.availability_message !== orig.availability_message) {
          payload.availability = { state: values.availability_state, message: values.availability_message.trim() };
        }
        if (values.time_zone && values.time_zone !== orig.time_zone) {
          payload.time_zone = values.time_zone;
          ['start_date', 'end_date', 'voting_start_date', 'voting_end_date'].forEach((k) => {
            if (values[k]) payload[k] = toIso(values[k]);
          });
        }
        {
          const nowAuto = automationPayload(values);
          const oldAuto = automationPayload(orig);
          if (!full?.rules_locked && !deepEqual(nowAuto.finalists, oldAuto.finalists)) payload.finalists = nowAuto.finalists;
          if (!deepEqual(nowAuto.automation, oldAuto.automation)) payload.automation = nowAuto.automation;
        }
        addIfChanged('start_date', (v) => toIso(v));
        addIfChanged('end_date', (v) => toIso(v));
        addIfChanged('voting_end_date', (v) => (v ? toIso(v) : null));
        addIfChanged('voting_start_date', (v) => (v ? toIso(v) : null));
        addIfChanged('cover_image', (v) => v.trim());
        addIfChanged('cover_video', (v) => (v || '').trim());
        addIfChanged('safety_notes', (v) => (v || '').trim());
        addIfChanged('marketing_channels', (v) => v || []);
        addIfChanged('entry_fee', (v) => Number(v) || 0);
        addIfChanged('accepted_entry_types');
        addIfChanged('age_divisions');
        addIfChanged('content_type');
        addIfChanged('capacity_limit', (v) => Math.max(0, Number(v) || 0));
        addIfChanged('intro');
        addIfChanged('readiness');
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
          // Other flows (e.g. converting a host request) keep their own status.
          ...(onSubmit ? { status: values.status } : {
            status: values.status_mode === 'manual' ? values.status : 'draft',
            status_auto: { mode: values.status_mode },
          }),
          start_date: toIso(values.start_date),
          end_date: toIso(values.end_date),
          ...(values.voting_end_date ? { voting_end_date: toIso(values.voting_end_date) } : {}),
          ...(values.voting_start_date ? { voting_start_date: toIso(values.voting_start_date) } : {}),
          cover_image: values.cover_image.trim(),
          cover_video: (values.cover_video || '').trim(),
          safety_notes: (values.safety_notes || '').trim(),
          marketing_channels: values.marketing_channels || (channels || []).map((x) => x.id),
          entry_fee: Number(values.entry_fee) || 0,
          accepted_entry_types: values.accepted_entry_types,
          age_divisions: values.age_divisions,
          judges_required: Number(values.judges_required),
          content_type: values.content_type,
          capacity_limit: Math.max(0, Number(values.capacity_limit) || 0),
          intro: values.intro,
          readiness: values.readiness || {},
          results_rules: values.results_rules,
          ...(values.time_zone ? { time_zone: values.time_zone } : {}),
          ...(values.availability_state && values.availability_state !== 'normal'
            ? { availability: { state: values.availability_state, message: values.availability_message.trim() } } : {}),
          ...automationPayload(values),
          ...(locked ? {} : {
            judge_weight: Number(values.judge_weight),
            public_weight: Number(values.public_weight),
          }),
        };
      }
      // Marked Finished while voting is still open: the public pages treat it
      // as closed at once, so the dates and the status disagree.
      const votingEnds = values.voting_end_date ? new Date(toIso(values.voting_end_date)) : null;
      if ((onSubmit || values.status_mode === 'manual') && values.status === 'completed' && votingEnds && votingEnds > new Date()) {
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

      {
        let savedId = challenge?.id;
        if (onSubmit) {
          // e.g. converting a host request: the new challenge's id comes back.
          const res = await onSubmit(payload);
          savedId = res?.challenge_id || res?.challenge?.id || res?.data?.challenge_id || null;
        } else if (editing) await adminChallengeApi.updateChallenge({ id: challenge.id, challenge: payload });
        else savedId = (await adminChallengeApi.createChallenge({ challenge: payload }))?.id;
        const ticked = Object.entries(ticks).map(([code, ref]) => ({ code, evidence_ref: ref || '' }));
        if (savedId && ticked.length) {
          try {
            const res = await readinessApi.verifyMany(savedId, ticked);
            if (res.failed?.length) {
              window.alert(`The challenge was saved and ${res.confirmed} ticked item(s) confirmed. These were not:\n\n`
                + res.failed.map((x) => `- ${x.code}: ${x.error}`).join('\n'));
            }
          } catch (e) {
            window.alert(`The challenge was saved, but the ticked checklist items were not confirmed: ${e.message}`);
          }
        }
        if (savedId && !onSubmit && values.go_status !== currentStatus(full)) {
          try {
            await applyStatus(savedId, currentStatus(full), values.go_status);
          } catch (e) {
            window.alert(`The challenge was saved, but the status was not changed: ${e.message}`);
          }
        }
        if (savedId && (judgeEmails.length || judgeWithdraw.length)) {
          const failed = await inviteJudges(savedId, judgeEmails, judgeWithdraw);
          // The challenge is saved either way; the form closes so a second
          // save cannot create it twice. Failed invitations are said once.
          if (failed.length) {
            window.alert(`The challenge was saved, but some judges could not be invited:\n\n${failed.join('\n')}\n\n`
              + 'Add them from the challenge list ("Add judges") or the Judge panel tab.');
          }
        }
      }
      try { localStorage.removeItem(draftKey(challenge?.id)); } catch { /* ignore */ }
      onSaved?.();
      onOpenChange(false);
    } catch (e) {
      setError(e.message);
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  // Pieces shown in both layouts (quick tabs and the nine sections).
  const statusPicker = onSubmit ? null : (
    <StatusPicker value={values.go_status} current={currentStatus(full)} onChange={(v) => set('go_status', v)}
      report={report} challengeId={editing ? challenge?.id : null} disabled={readOnly}
      hostRun={!!full?.status_schedule?.host} values={values} setDate={(k, v) => setValues((p) => {
        const n = { ...p, [k]: v };
        // Voting must not close before entries do.
        if (k === 'end_date' && p.voting_end_date && zonedDtToIso(p.voting_end_date, p.time_zone) < zonedDtToIso(v, p.time_zone)) n.voting_end_date = v;
        return n;
      })} />
  );
  const rulesBasics = (<>
    <div className="grid gap-3 sm:grid-cols-3">
      <Wrap id="stage" label="Stage">
        <select id="ch-stage" className="c53-input" disabled={readOnly} value={values.stage} onChange={(e) => set('stage', e.target.value)}>
          {(reference?.pipeline_stages || ['state']).map((s) => <option key={s} value={s}>{titleCase(s)}</option>)}
        </select>
      </Wrap>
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
    <div className="grid gap-3 sm:grid-cols-3">
      <Text id="judge_weight" label="Judge weight" type="number" value={values.judge_weight} disabled={readOnly || locked} onChange={set} />
      <Text id="public_weight" label="Public weight" type="number" value={values.public_weight} disabled={readOnly || locked} onChange={set} />
      <Text id="judges_required" label="Judges required" type="number" value={values.judges_required} disabled={readOnly || locked} onChange={set} />
    </div>
    {Number(values.judge_weight) + Number(values.public_weight) !== 100 && !readOnly && !locked && (
      <p className="text-xs text-destructive">Judge and public weights must add up to 100.</p>
    )}
    {locked && !readOnly && (
      <p className="flex items-center gap-1.5 text-xs text-muted-foreground">
        <Lock className="h-3.5 w-3.5" /> Locked once the challenge leaves Draft.
      </p>
    )}
  </>);

  const finalistsFieldset = (
    <fieldset className="rounded-xl border border-border p-3">
      <legend className="px-1 text-sm font-semibold">When voting closes</legend>
      <label className="flex items-start gap-2 text-sm">
        <input type="checkbox" className="mt-0.5" disabled={readOnly} checked={values.automation_enabled} onChange={(e) => set('automation_enabled', e.target.checked)} />
        <span>
          Close voting and pick the finalists automatically
          <span className="block text-xs text-muted-foreground">
            At the closing time the vote is checked for fraud, frozen, and the entries with the most valid votes become finalists.
            Disqualified, withdrawn and excluded entries are skipped. Nobody picks finalists by hand.
          </span>
        </span>
      </label>
      <div className="mt-3 grid gap-3 sm:grid-cols-3">
        <Wrap id="finalists_count" label="Number of finalists">
          <input id="ch-finalists_count" type="number" min="1" max="50" step="1" className="c53-input"
            disabled={readOnly || !!full?.rules_locked} value={values.finalists_count}
            onChange={(e) => set('finalists_count', e.target.value.replace(/[^0-9]/g, '').slice(0, 2))} />
        </Wrap>
        <Wrap id="finalists_tie_break" label="A tie for the last place">
          <select id="ch-finalists_tie_break" className="c53-input" disabled={readOnly || !!full?.rules_locked} value={values.finalists_tie_break} onChange={(e) => set('finalists_tie_break', e.target.value)}>
            {FINALIST_TIE_BREAKS.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
          </select>
        </Wrap>
        <label className="flex items-center gap-2 self-end pb-2 text-sm">
          <input type="checkbox" disabled={readOnly || !!full?.rules_locked} checked={values.finalists_per_division} onChange={(e) => set('finalists_per_division', e.target.checked)} />
          That many in each age division
        </label>
      </div>
      {(Number(values.finalists_count) < 1 || Number(values.finalists_count) > 50) && (
        <p className="mt-1 text-xs text-destructive">Choose between 1 and 50 finalists.</p>
      )}
      {full?.rules_locked && (
        <p className="mt-1 flex items-center gap-1.5 text-xs text-muted-foreground"><Lock className="h-3.5 w-3.5" /> The finalist rules are locked: entrants were told them before they entered.</p>
      )}
    </fieldset>
  );

  const entryFeeField = (
    <div className="grid gap-3 sm:grid-cols-3">
      {/* Dollars: the payment server charges entry_fee x 100 cents, so
          "30" is A$30. This used to say "(cents)", which would have
          charged entrants 100 times what the admin meant. */}
      <Text id="entry_fee" label="Entry fee (A$, incl. GST — 0 for free)" type="number" value={values.entry_fee} disabled={readOnly} onChange={set} />
    </div>
  );

  // The tick list, shared by every tab: ticks live in the form, so moving
  // between tabs keeps them.
  const checklist = (cats, title) => (
    <SignOffChecklist report={report} categories={cats} title={title}
      ticks={ticks} onTicks={setTicks} failures={tickFailures} onFailures={setTickFailures}
      challengeId={editing && !onSubmit ? challenge.id : null} onReport={setReport} onJump={jump} readOnly={readOnly}
      hideNotApplicable={Number(values.entry_fee) === 0} />
  );
  const sectionChecks = (cats) => {
    const open = (report?.requirements || []).filter((r) => cats.includes(r.category) && OPEN_STATUSES.includes(r.status)).length;
    return (
      <Collapse title="Checks for this section" hint={report ? (open ? `${open} open` : 'all done') : undefined}>
        {checklist(cats, 'This section')}
      </Collapse>
    );
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[92vh] w-[97vw] overflow-y-auto sm:max-w-6xl">
        <DialogHeader>
          <DialogTitle>{titleText || (editing ? `Edit ${challenge.title || 'challenge'}` : 'Add challenge')}</DialogTitle>
        </DialogHeader>

        {intro && <p className="text-sm text-muted-foreground">{intro}</p>}

        {archived && <HideOnSiteNotice challenge={full || challenge} />}

        {restorable && (
          <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-amber-500/30 bg-amber-500/10 p-2 text-xs">
            <span>An unsaved draft from {new Date(restorable.at).toLocaleString('en-AU')} was autosaved on this device.</span>
            <span className="flex gap-1.5">
              <Button size="sm" variant="outline" onClick={() => { setValues({ ...initial(full, categories), ...restorable.values }); setRestorable(null); }}><RotateCcw className="h-3.5 w-3.5" /> Restore</Button>
              <Button size="sm" variant="ghost" onClick={() => { try { localStorage.removeItem(draftKey(challenge?.id)); } catch { /* ignore */ } setRestorable(null); }}>Discard</Button>
            </span>
          </div>
        )}

        <nav aria-label="Wizard sections" className="-mx-1 flex flex-wrap items-center gap-1 pb-1">
          {showAll ? STEPS.map((st, i) => {
            if (st.hidden) return null;
            const n = STEPS.slice(0, i).filter((x) => !x.hidden).length + 1;
            const issues = notStarted ? 0 : st.category ? stepIssues(st.category) : (report?.blocker_count || 0);
            const pct = notStarted ? null : st.category ? report?.categories?.find((c) => c.key === st.category)?.percent : report?.overall_percent;
            return (
              <button key={st.key} type="button" onClick={() => setStep(i)}
                className={`flex shrink-0 items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-semibold transition-colors ${step === i ? 'bg-primary text-primary-foreground' : 'bg-muted text-muted-foreground hover:text-foreground'}`}>
                <span>{`${n}. ${st.label}`}</span>
                {pct != null && <span className={`rounded-full px-1.5 text-[10px] ${step === i ? 'bg-white/25' : issues ? 'bg-red-500/15 text-red-700' : pct >= 100 ? 'bg-emerald-500/15 text-emerald-700' : 'bg-amber-500/15 text-amber-700'}`}>{issues ? `${issues}!` : `${pct}%`}</span>}
              </button>
            );
          }) : tabs.map((t) => {
            const active = step === t.key;
            let badge = null;
            if (notStarted) {
              badge = null;
            } else if (report && t.categories) {
              const issues = t.categories.reduce((n, c) => n + stepIssues(c), 0);
              const pcts = t.categories.map((c) => report.categories?.find((x) => x.key === c)?.percent).filter((p) => p != null);
              const pct = pcts.length ? Math.min(...pcts) : null;
              if (issues || pct != null) {
                badge = <span className={`rounded-full px-1.5 text-[10px] ${active ? 'bg-white/25' : issues ? 'bg-red-500/15 text-red-700' : pct >= 100 ? 'bg-emerald-500/15 text-emerald-700' : 'bg-amber-500/15 text-amber-700'}`}>{issues ? `${issues}!` : `${pct}%`}</span>;
              }
            } else if (report && t.key === CHECK) {
              badge = <span className={`rounded-full px-1.5 text-[10px] ${active ? 'bg-white/25' : report.blocker_count ? 'bg-red-500/15 text-red-700' : 'bg-emerald-500/15 text-emerald-700'}`}>{report.blocker_count ? `${report.blocker_count} required` : 'ready'}</span>;
            }
            return (
              <button key={t.key} type="button" onClick={() => setStep(t.key)}
                className={`flex shrink-0 items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-semibold transition-colors ${active ? 'bg-primary text-primary-foreground' : 'bg-muted text-muted-foreground hover:text-foreground'}`}>
                {t.key === CHECK && <ListChecks className="h-3.5 w-3.5" />}
                {t.label}
                {badge}
              </button>
            );
          })}
          <button type="button" onClick={() => { const all = !showAll; setShowAll(all); setStep(all ? 0 : 'essentials'); }}
            className="ml-auto shrink-0 rounded-lg px-2.5 py-1.5 text-xs font-semibold text-primary hover:underline">
            {showAll ? 'Quick view' : `Show all ${STEPS.filter((x) => !x.hidden).length} sections`}
          </button>
        </nav>

        <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_280px]">
        <div className="min-w-0 space-y-4">
          {(step === 0 || step === 'essentials') && (<>
          {!readOnly && (
            <ChallengeAiSuggestButton
              values={values}
              reference={reference}
              categories={categories}
              onApply={(patch) => setValues((p) => ({ ...p, ...patch }))}
            />
          )}
          {!readOnly && (
            <div className="flex flex-wrap items-center gap-2">
              <button type="button" onClick={applyDefaults}
                className="inline-flex items-center gap-1.5 rounded-lg border border-border px-3 py-2 text-sm font-semibold hover:bg-muted">
                <Wand2 className="h-4 w-4" /> Use recommended defaults
              </button>
              <span className="text-xs text-muted-foreground">
                Fills every empty Advanced detail with the usual setting{editing ? '.' : ' (also done automatically when you create the challenge).'}
              </span>
            </div>
          )}

          <div className="grid gap-3 sm:grid-cols-2">
            <Text id="title" label="Title" value={values.title} disabled={readOnly} onChange={set} />
            <Text id="theme" label="Theme" required value={values.theme} disabled={readOnly} onChange={set} />
          </div>

          <Wrap id="description" label="Description" required>
            <textarea id="ch-description" rows={3} className="c53-input" disabled={readOnly} value={values.description} onChange={(e) => set('description', e.target.value)} />
          </Wrap>

          <div className="grid gap-3 sm:grid-cols-2">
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
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <Text id="start_date" label="Start date & time" type="datetime-local" required value={values.start_date} disabled={readOnly} onChange={set} />
            <Text id="end_date" label="Submission deadline" type="datetime-local" required value={values.end_date} disabled={readOnly} onChange={set} />
          </div>

          <section className="space-y-4 border-t border-border pt-4">
            <h3 className="text-xs font-bold uppercase tracking-wide text-muted-foreground">More details <span className="font-normal normal-case">· season, voting, time zone, cover, entry types, ages (filled with the usual values if left empty)</span></h3>
            <div className="grid gap-3 sm:grid-cols-3">
              <Text id="season" label="Season" value={values.season} disabled={readOnly} onChange={set} placeholder="e.g. 2026" />
              <Text id="voting_start_date" label="Voting opens" type="datetime-local" value={values.voting_start_date} disabled={readOnly} onChange={set} />
              <Text id="voting_end_date" label="Voting closes" type="datetime-local" value={values.voting_end_date} disabled={readOnly} onChange={set} />
            </div>
            {(() => {
              // Plain warnings for the dates that silently stop people entering.
              const t = (v) => (v ? new Date(zonedDtToIso(v, values.time_zone)).getTime() : NaN);
              const now = Date.now();
              const end = t(values.end_date);
              const vEnd = t(values.voting_end_date);
              const notes = [];
              if (end < now) notes.push('The submission deadline has passed, so nobody can enter. Move it later to accept entries.');
              else if (end - now < 2 * 86400000) notes.push('Entries close within 2 days. Is the submission deadline right?');
              if (vEnd - end > 183 * 86400000) notes.push('Voting closes more than 6 months after entries close. Check the year.');
              return notes.length ? (
                <div id="date-warnings" className="rounded-lg border border-amber-500/40 bg-amber-500/10 p-2 text-sm text-amber-700">
                  {notes.map((n) => <p key={n}>⚠ {n}</p>)}
                </div>
              ) : null;
            })()}
            <div className="grid gap-3 sm:grid-cols-2">
              <Wrap id="time_zone" label="Challenge time zone">
                <select id="ch-time_zone" className="c53-input" disabled={readOnly} value={values.time_zone} onChange={(e) => set('time_zone', e.target.value)}>
                  {!values.time_zone && <option value="">Not set: your own browser time</option>}
                  {CHALLENGE_TIME_ZONES.map((z) => <option key={z.value} value={z.value}>{z.label}</option>)}
                </select>
              </Wrap>
            </div>
            <p className="-mt-1 text-xs text-muted-foreground">
              {values.time_zone
                ? <>Times are in {CHALLENGE_TIME_ZONES.find((z) => z.value === values.time_zone)?.label || values.time_zone} time, daylight saving included; visitors see them converted to theirs, with the zone shown.</>
                : <>Times are in your own timezone ({Intl.DateTimeFormat().resolvedOptions().timeZone}); visitors see them converted to theirs, with the zone shown.</>}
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

            <div>
              <CheckboxGroup
                label="Age divisions"
                options={(reference?.age_divisions || []).filter((o) => optValue(o) !== 'ndis' || showNdis || (values.age_divisions || []).includes('ndis'))}
                values={values.age_divisions}
                disabled={readOnly}
                onChange={(v) => set('age_divisions', v)}
              />
              {!showNdis && !(values.age_divisions || []).includes('ndis') && (reference?.age_divisions || []).some((o) => optValue(o) === 'ndis') && (
                <button type="button" onClick={() => setShowNdis(true)} className="mt-1 text-xs font-semibold text-primary hover:underline">+ Add an NDIS division</button>
              )}
            </div>

            {editing && challenge?.id && <ChallengeMediaEditor challengeId={challenge.id} disabled={readOnly} />}
          </section>
          </>)}

          {step === 1 && (<>
            {rulesBasics}
            <CompetitionRulesFields
              value={values.results_rules}
              onChange={(v) => set('results_rules', v)}
              locked={!!full?.rules_locked || readOnly}
              version={full?.rules_version}
            />
            {finalistsFieldset}
            <StructureReadiness r={values.readiness || {}} setR={setR} report={report} challengeId={editing ? challenge.id : null} onReport={setReport} disabled={readOnly} />
          </>)}

          {step === 'rules' && (<>
            {!readOnly && <TabAiSuggest tab="rules" values={values} setValues={setValues} locked={locked || !!full?.rules_locked} />}
            {rulesBasics}
            <CompetitionRulesFields
              section="awards"
              value={values.results_rules}
              onChange={(v) => set('results_rules', v)}
              locked={!!full?.rules_locked || readOnly}
              version={full?.rules_version}
            />
            {showJudges && (
              <JudgePicker
                challengeId={editing ? challenge.id : null}
                challenge={values}
                categories={categories}
                required={values.judges_required}
                selected={judgeEmails}
                onChange={setJudgeEmails}
                withdraw={judgeWithdraw}
                onWithdrawChange={setJudgeWithdraw}
                disabled={readOnly}
                hostJudges={challenge?.id ? [] : challenge?.host_judges || []}
                onResendHost={onResendHostJudges}
              />
            )}
            <Collapse title="Advanced judging rules" hint="Ties: more public votes wins">
              <CompetitionRulesFields
                section="ties"
                fixedTies
                value={values.results_rules}
                onChange={(v) => set('results_rules', v)}
                locked={!!full?.rules_locked || readOnly}
                version={full?.rules_version}
              />
              {finalistsFieldset}
              <StructureFormat r={values.readiness || {}} setR={setR} disabled={readOnly} withEntries={false} />
            </Collapse>
            <Collapse title="Planning calculator (optional)"
              hint={report?.calculators?.judge_workload?.min_judges != null ? `Minimum judges: ${report.calculators.judge_workload.min_judges}` : undefined}>
              <div className="sm:max-w-xs"><ExpectedEntriesField r={values.readiness || {}} setR={setR} disabled={readOnly} /></div>
              <WorkloadCalculator r={values.readiness || {}} setR={setR} report={report} disabled={readOnly} />
            </Collapse>
            {sectionChecks(['structure', 'judging'])}
          </>)}

          {step === 2 && (<>
          {showJudges && (
            <JudgePicker
              challengeId={editing ? challenge.id : null}
              challenge={values}
              categories={categories}
              required={values.judges_required}
              selected={judgeEmails}
              onChange={setJudgeEmails}
              withdraw={judgeWithdraw}
              onWithdrawChange={setJudgeWithdraw}
              disabled={readOnly}
              hostJudges={challenge?.id ? [] : challenge?.host_judges || []}
              onResendHost={onResendHostJudges}
            />
          )}

            <JudgingReadiness r={values.readiness || {}} setR={setR} report={report} challengeId={editing ? challenge.id : null} onReport={setReport} disabled={readOnly} />
          </>)}


          {step === 4 && (<>
            {entryFeeField}
            <FinanceReadiness r={values.readiness || {}} setR={setR} report={report} challengeId={editing ? challenge.id : null} onReport={setReport} disabled={readOnly} entryFee={values.entry_fee} />
          </>)}

          {step === 'prizes' && (<>
            {!readOnly && <TabAiSuggest tab="prizes" values={values} setValues={setValues} report={report} locked={locked || !!full?.rules_locked} />}
            {entryFeeField}
            <FinancePrizes r={values.readiness || {}} setR={setR} disabled={readOnly} />
            <Collapse title="Budget & projection (optional)" hint="Expenses, paid entries, projected net">
              <FinanceBudget r={values.readiness || {}} setR={setR} disabled={readOnly} />
              <FinanceProjection report={report} />
            </Collapse>
            {sectionChecks(['finance'])}
          </>)}

          {step === 5 && <LegalReadiness r={values.readiness || {}} setR={setR} report={report} challengeId={editing ? challenge.id : null} onReport={setReport} disabled={readOnly} />}
          {step === 6 && <TechnicalReadiness report={report} challengeId={editing ? challenge.id : null} onReport={setReport} disabled={readOnly} />}
          {step === 7 && !onSubmit && (
            <MarketingChannels channels={channels} value={values.marketing_channels} disabled={readOnly}
              onChange={(v) => set('marketing_channels', v)} />
          )}
          {step === 7 && <MarketingReadiness r={values.readiness || {}} setR={setR} report={report} challengeId={editing ? challenge.id : null} onReport={setReport} disabled={readOnly} />}

          {step === CHECK && (<>
            {statusPicker}
            {checklist(null, 'Launch checklist')}

            <h3 className="pt-2 font-heading text-base font-bold">Legal &amp; Safety</h3>
            <div className="space-y-2 rounded-xl border border-border bg-card p-4">
              <Wrap id="safety_notes" label="Safety notes for entrants (optional)">
                <textarea id="ch-safety_notes" rows={3} maxLength={1000} className="c53-input" disabled={readOnly}
                  placeholder="e.g. Keep faces and names of children out of photos. Don't photograph pets near roads. Ask before including other people."
                  value={values.safety_notes} onChange={(e) => set('safety_notes', e.target.value)} />
              </Wrap>
              <p className="text-xs text-muted-foreground">Shown to people as they enter. Leave empty if there is nothing special to say.</p>
              {!readOnly && <TabAiSuggest tab="check" values={values} setValues={setValues} locked={locked || !!full?.rules_locked} />}
            </div>
            <LegalPolicies challengeId={editing ? challenge.id : null} onReport={setReport} disabled={readOnly} />

            <h3 className="pt-2 font-heading text-base font-bold">Technical</h3>
            <TechnicalReadiness report={report} challengeId={editing ? challenge.id : null} onReport={setReport} disabled={readOnly} withList={false} />

            <h3 className="pt-2 font-heading text-base font-bold">What happens when</h3>
            <DateTimeline values={values} status={full?.status} manual={values.status_mode === 'manual' && !onSubmit}
              onAutomatic={() => set('status_mode', 'automatic')} readOnly={readOnly} />
          </>)}

          {step === 'planning' && canPlan && (<>
            <MarketingChannels channels={channels} value={values.marketing_channels} disabled={readOnly}
              onChange={(v) => set('marketing_channels', v)} />
            {editing && (<>
              <ForecastPanel report={report} r={values.readiness || {}} />
              <p className="text-xs text-muted-foreground">
                The Coming Soon page shows the title, theme, description, prizes with confirmed funding and judges who accepted.{' '}
                <a className="font-semibold text-primary hover:underline" href={`/coming-soon/${challenge.id}`} target="_blank" rel="noreferrer">Open it ↗</a>
              </p>
            </>)}
          </>)}

          {step === 8 && (<>
            {statusPicker}
            <RequirementList report={report} challengeId={editing ? challenge.id : null} onChanged={setReport} readOnly={readOnly} />
          </>)}

          {missing && !readOnly && (
            <p className="text-xs text-muted-foreground">Theme, description, start date and submission deadline are required (Essentials).</p>
          )}
          {error && <p className="whitespace-pre-line rounded-lg bg-red-500/10 p-2 text-sm text-destructive">{error}</p>}
        </div>
        {/* Scrolls on its own so the whole checklist is reachable beside a long form. */}
        <div id="readiness-scroll" className="lg:sticky lg:top-0 lg:self-start lg:max-h-[calc(92vh-3rem)] lg:overflow-y-auto lg:overscroll-contain lg:pr-2 [scrollbar-width:thin]">
          <ReadinessSummary report={report} loading={reportBusy} error={reportError} notStarted={notStarted}
            onJump={jump} />
          {autosaved && <p className="mt-2 text-[11px] text-muted-foreground">Draft autosaved {autosaved}{editing ? '; readiness answers saved to the server.' : ' on this device.'}</p>}
        </div>
        </div>

        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>Cancel</Button>
          {(() => {
            const order = showAll ? STEPS.map((x, i) => (x.hidden ? null : i)).filter((i) => i !== null) : tabs.map((t) => t.key);
            const at = order.indexOf(step);
            if (at < 0) return null;
            return (<>
              {at > 0 && <Button variant="outline" onClick={() => setStep(order[at - 1])}><ChevronLeft className="h-4 w-4" /> Back</Button>}
              {at < order.length - 1 && <Button variant="outline" onClick={() => setStep(order[at + 1])}>Next <ChevronRight className="h-4 w-4" /></Button>}
            </>);
          })()}
          <Button onClick={save} disabled={saving || readOnly || missing}>
            {saving && <Loader2 className="h-4 w-4 animate-spin" />} {submitLabel || (editing ? 'Save changes' : 'Create challenge')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

const fmtWhen = (v) => {
  const d = v ? new Date(v) : null;
  return d && !Number.isNaN(d.getTime())
    ? d.toLocaleString('en-AU', { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit' })
    : null;
};

/**
 * The status follows the dates on its own: what happens at each date entered
 * in Essentials (server: StatusAutomationService and the competition
 * automation). Read-only. Judging and the results follow the vote without a
 * date of their own; results go out once judging is finished and approved.
 */
function DateTimeline({ values, status, manual, onAutomatic, readOnly }) {
  const now = Date.now();
  const at = (v) => { const t = v ? new Date(v).getTime() : NaN; return Number.isNaN(t) ? null : t; };
  const start = at(values.start_date);
  const voteOpen = at(values.voting_start_date) ?? start;
  const deadline = at(values.end_date);
  const voteClose = at(values.voting_end_date);
  const steps = [
    { label: 'Open for entries', when: values.start_date, t: start, note: 'The challenge goes live and people can take part.' },
    { label: 'Voting opens', when: values.voting_start_date || values.start_date, t: voteOpen, note: 'The public can vote on entries.' },
    { label: 'Entries close', when: values.end_date, t: deadline, note: 'No new entries after the submission deadline.' },
    { label: 'Voting closes', when: values.voting_end_date, t: voteClose, note: 'Votes are checked and frozen; the finalists are picked automatically.' },
    { label: 'Judging', when: null, t: voteClose, note: 'Starts when voting closes: the judges score the finalists.' },
    { label: 'Results announced', when: null, t: null, note: 'As soon as judging is finished and the results are approved.' },
    { label: 'Complete', when: null, t: null, note: 'Winners show on the challenge page and the Hall of Fame.' },
  ];
  return (
    <div className="rounded-xl border border-border bg-card p-4">
      <p className="mb-3 text-xs text-muted-foreground">
        The status changes by itself on these dates. Nothing to manage here; change a date in Essentials to move a step.
        {status ? <> Now: <b className="text-foreground">{String(status).replace(/_/g, ' ')}</b>.</> : null}
      </p>
      <ol className="relative space-y-3 border-l border-border pl-5">
        {steps.map((s) => {
          const done = s.t != null && s.t <= now;
          return (
            <li key={s.label} className="relative">
              <span className={`absolute -left-[1.6rem] top-1 h-3 w-3 rounded-full border-2 ${done ? 'border-emerald-500 bg-emerald-500' : 'border-muted-foreground/50 bg-background'}`} />
              <div className="flex flex-wrap items-baseline justify-between gap-x-3">
                <span className="text-sm font-semibold">{s.label}</span>
                <span className="text-xs text-muted-foreground">{fmtWhen(s.when) || (s.when === null ? 'automatic' : 'set the date in Essentials')}</span>
              </div>
              <p className="text-xs text-muted-foreground">{s.note}</p>
            </li>
          );
        })}
      </ol>
      {manual && (
        <div className="mt-3 flex flex-wrap items-center justify-between gap-2 rounded-lg bg-amber-500/10 px-3 py-2 text-xs text-amber-800">
          <span>This challenge's status is currently changed by hand, so the dates above don't move it.</span>
          {!readOnly && <button type="button" onClick={onAutomatic} className="font-semibold text-primary hover:underline">Let the dates run it</button>}
        </div>
      )}
      <p className="mt-3 text-[11px] text-muted-foreground">
        A step waits if a required check on the list above is still open (it moves as soon as it is ticked). To pause or cancel a live challenge, use Show all sections → Final Review.
      </p>
    </div>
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