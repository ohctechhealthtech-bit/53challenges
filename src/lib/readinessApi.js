import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';

// Client for the Pre-Competition Readiness API (functions/readiness).
// Every decision (statuses, gates, sign-off rules) is made on the server;
// this only carries requests and surfaces its errors.
export async function readinessCall(action, params = {}) {
  try {
    const res = await base44.functions.invoke('readiness', { action, ...params, session_token: getSessionToken() });
    return res.data;
  } catch (err) {
    const data = err?.response?.data ?? err?.data;
    const e = new Error(data?.error || err?.message || 'Request failed');
    e.blockers = data?.blockers || [];
    e.status = err?.response?.status;
    throw e;
  }
}

export const readinessApi = {
  report: (challengeId) => readinessCall('report', { challenge_id: challengeId }),
  evaluate: (challengeId) => readinessCall('evaluate', { challenge_id: challengeId }),
  previewCalc: (challengeId, challenge) => readinessCall('preview_calc', { challenge_id: challengeId || '', challenge }),
  saveConfig: (challengeId, readiness) => readinessCall('save_config', { challenge_id: challengeId, readiness }),
  verify: (challengeId, code, decision, { note = '', evidenceRef = '' } = {}) =>
    readinessCall('verify', { challenge_id: challengeId, code, decision, note, evidence_ref: evidenceRef }),
  // items: [{ code, evidence_ref }] -> { confirmed, failed: [{ code, error }], report }
  verifyMany: (challengeId, items) => readinessCall('verify_many', { challenge_id: challengeId, items }),
  runChecks: (challengeId) => readinessCall('run_checks', { challenge_id: challengeId }),
  setStage: (challengeId, stage) => readinessCall('set_stage', { challenge_id: challengeId, stage }),
  acceptPolicy: (challengeId, policyKey) => readinessCall('accept_policy', { challenge_id: challengeId, policy_key: policyKey }),
  suggestJudges: (challengeId) => readinessCall('suggest_judges', { challenge_id: challengeId }),
  inviteJudges: (challengeId, emails = []) => readinessCall('invite_judges', { challenge_id: challengeId, emails }),
  tasks: (challengeId) => readinessCall('tasks', { challenge_id: challengeId || '' }),
  notifications: () => readinessCall('notifications'),
  notificationRead: (id) => readinessCall('notification_read', { id }),
  audit: (challengeId, limit = 100) => readinessCall('audit', { challenge_id: challengeId, limit }),
  dashboard: (filters = {}) => readinessCall('dashboard', { filters }),
  platformTypes: () => readinessCall('platform_types'),
  platformList: () => readinessCall('platform_list'),
  platformSave: (record) => readinessCall('platform_save', { record }),
  platformApprove: (id) => readinessCall('platform_approve', { id }),
  platformRetire: (id) => readinessCall('platform_retire', { id }),
  weights: () => readinessCall('weights_get'),
  saveWeights: (weights) => readinessCall('weights_save', { weights }),
  dailyRun: () => readinessCall('daily_run'),
  migrate: () => readinessCall('migrate'),
  publicPreview: (challengeId) => readinessCall('public_preview', { challenge_id: challengeId }),
};

// Traffic-light colours shared by every readiness surface.
export const COLOUR_CLASSES = {
  green: 'bg-emerald-500/15 text-emerald-700 border-emerald-500/30',
  amber: 'bg-amber-500/15 text-amber-700 border-amber-500/30',
  red: 'bg-red-500/15 text-red-700 border-red-500/30',
  grey: 'bg-muted text-muted-foreground border-border',
};

export const STATUS_COLOUR = {
  auto_verified: 'green', manually_verified: 'green', pending_review: 'amber',
  action_required: 'red', failed: 'red', expired: 'red', not_applicable: 'grey',
};

export const STAGES = [
  ['draft', 'Draft'], ['coming_soon', 'Coming Soon'], ['eoi', 'Expressions of Interest'],
  ['registration_open', 'Registration Open'], ['submissions_open', 'Submissions Open'],
  ['judging_voting', 'Judging / Voting'], ['results', 'Results'],
];

export const money = (cents) => {
  const n = Number(cents || 0);
  const sign = n < 0 ? '-' : '';
  return `${sign}$${(Math.abs(n) / 100).toLocaleString('en-AU', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
};

// Dollars typed by a person → integer cents, never a float in storage.
export const toCents = (dollars) => {
  const s = String(dollars ?? '').replace(/[^0-9.]/g, '');
  if (!s) return 0;
  const [whole, frac = ''] = s.split('.');
  return Number(whole || 0) * 100 + Number((frac + '00').slice(0, 2));
};
