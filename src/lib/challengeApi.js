import { base44 } from '@/api/base44Client';
import { celebrate, successTick } from '@/lib/confetti';
import { getComplianceStatuses } from '@/lib/complianceStatusCache';
import { cachedCall, clearRequestCache } from '@/lib/requestCache';
import { getSessionToken } from '@/lib/customSession';

// Reads that several components request simultaneously on one page load.
const READ_TTL_MS = 60_000;

function normChallenge(c) {
  if (!c) return null;
  return {
    ...c,
    starts_at: c.start_date || c.starts_at,
    submission_ends_at: c.end_date || c.submission_ends_at,
    voting_ends_at: c.voting_end_date || c.voting_ends_at,
    category: (c.category || '').replace(/_/g, '-'),
    brief: c.brief || c.description || '',
    total_votes: c.total_votes || 0,
    is_featured: c.is_featured === true,
  };
}

// Native challenges (this app's Challenge entity) — mapped into the same shape
// the public UI already consumes. Enter/Vote stay hidden until the lifecycle
// gates have actually opened entries or voting.
const NATIVE_LIVE = ['published', 'entry_open', 'voting_open', 'closed'];

function normNative(c) {
  return {
    ...c,
    category: (c.category || '').replace(/_/g, '-'),
    brief: c.brief || c.description || '',
    total_votes: c.total_votes || 0,
    submission_count: c.submission_count || 0,
    is_featured: c.is_featured === true,
    is_native: true,
    // Enter/Vote follow the challenge's stage. Under-18 entrants go through
    // guardian consent when they enter; a Children/Teens division no longer
    // keeps the whole challenge closed.
    compliance_blocked: !['entry_open', 'voting_open'].includes(c.lifecycle_status),
  };
}

async function listNativeChallenges() {
  return cachedCall('native:list', READ_TTL_MS, async () => {
    try {
      const res = await base44.functions.invoke('challengeEngine', { action: 'list' });
      const list = (res.data?.challenges || res.challenges || []).filter((c) => NATIVE_LIVE.includes(c.lifecycle_status));
      return list.map(normNative);
    } catch {
      return [];
    }
  });
}

function divSlugFromName(name) {
  const d = (name || '').toLowerCase();
  if (d.includes('ndi')) return 'ndi';
  if (d.includes('child')) return 'children';
  if (d.includes('teen')) return 'teens';
  return 'adults';
}

function normEntry(e) {
  if (!e) return null;
  return {
    ...e,
    vote_count: e.community_votes ?? e.vote_count ?? 0,
    work_url: e.work_url || e.work_link || '',
    division: e.division || divSlugFromName(e.division_name),
    state: e.state || '',
    city: e.city || '',
    description: e.description || '',
  };
}

function isPubliclyListableEntry(e) {
  if (!e) return false;
  const kids = e.is_minor === true ||
    ['children', 'teens'].includes(String(e.division || e.division_name || '').toLowerCase());
  if (kids && String(e.guardian_approval_status || '') !== 'approved') return false;
  return true;
}

async function call(payload) {
  try {
    const res = await base44.functions.invoke('challengeApi', payload);
    return res.data;
  } catch (err) {
    // Non-2xx: the backend function returns the upstream JSON body (e.g.
    // { error: "Invalid credentials" }) — surface it instead of the raw
    // axios "Request failed with status code N" string.
    const data = err?.response?.data ?? err?.data;
    if (data && (data.error || data.success === false || data.user)) return data;
    throw err;
  }
}

export const challengeApi = {
  async listChallenges(params = {}) {
    // The whole assembled list is cached, keyed by the params asked for, so a
    // reload hands back the last result instantly (see requestCache) and two
    // components asking the same question share one round of fetches. The
    // inner pieces were already cached; the legacy call and the compliance
    // lookup were not, and they are most of the two seconds.
    const cacheKey = `challenges:list:${JSON.stringify(params)}`;
    return cachedCall(cacheKey, READ_TTL_MS, () => this.assembleChallenges(params));
  },
  async assembleChallenges(params = {}) {
    // Every challenge is this site's own now (migration/REMOVE-BASE44.md):
    // the parent platform's list is no longer asked.
    const native = await listNativeChallenges();
    const limit = Number(params.limit) || 0;
    const challenges = limit > 0 ? native.slice(0, limit) : [...native];
    // Override total_votes with live counts from this app's Vote entity so
    // cards/hero/grid match the challenge page (which sums the same entity).
    const ids = challenges.map((c) => c.id).filter(Boolean);
    if (ids.length) {
      const totals = await this.liveVoteTotals(ids);
      challenges.forEach((c) => {
        if (totals[c.id] != null) c.total_votes = totals[c.id];
      });
    }
    return { challenges, count: challenges.length };
  },
  // Category list, from this site's own category table.
  async listCategories(includeInactive = false) {
    const data = await call({ action: 'categories', include_inactive: includeInactive });
    return data.categories || [];
  },
  // Admins only: a challenge that is not public yet (e.g. a draft), for
  // previewing its page before publishing. The server checks the admin role.
  async getChallengePreview(id) {
    const { adminChallengeApi } = await import('@/lib/adminChallengeApi');
    const d = await adminChallengeApi.getChallenge({ id });
    const ch = normChallenge(d?.challenge || d);
    return ch ? { ...ch, is_preview: true } : null;
  },
  async getChallenge(id) {
    // Native challenges first — they are this app's source of truth.
    try {
      const native = await cachedCall(`native:get:${id}`, READ_TTL_MS, async () => {
        const res = await base44.functions.invoke('challengeEngine', { action: 'get', id });
        return res.data?.challenge || res.challenge || null;
      });
      if (native && NATIVE_LIVE.includes(native.lifecycle_status)) {
        const norm = normNative(native);
        const totals = await this.liveVoteTotals([id]);
        if (totals[id] != null) norm.total_votes = totals[id];
        return norm;
      }
    } catch { /* unknown or not public */ }
    return null;
  },
  // Winners recorded and published from the admin Results tab. Until the
  // results are published the server answers { published: false, winners: [] }.
  async getPublishedResults(challenge_id) {
    if (!challenge_id) return { published: false, winners: [] };
    return cachedCall(`results:published:${challenge_id}`, READ_TTL_MS, async () => {
      try {
        const res = await base44.functions.invoke('challengeEngine', { action: 'results', challenge_id });
        const d = res.data || res || {};
        return { ...d, winners: d.winners || [] };
      } catch {
        return { published: false, winners: [] };
      }
    });
  },
  // First places of every published result, newest first (Hall of Fame).
  async listPublishedChampions() {
    return cachedCall('results:champions', READ_TTL_MS, async () => {
      try {
        const res = await base44.functions.invoke('challengeEngine', { action: 'champions' });
        return (res.data || res || {}).champions || [];
      } catch {
        return [];
      }
    });
  },
  // Result badges for up to 100 challenges, decided on the server from
  // approval and audit records: { [id]: { level, since } }. Level "none" (or a
  // missing id) means no badge.
  async getVerification(challenge_ids = []) {
    const ids = [...new Set(challenge_ids.filter(Boolean))].slice(0, 100);
    if (!ids.length) return {};
    return cachedCall(`results:verification:${ids.join(',')}`, READ_TTL_MS, async () => {
      try {
        const res = await base44.functions.invoke('challengeEngine', { action: 'verification', challenge_ids: ids });
        return (res.data || res || {}).verification || {};
      } catch {
        return {};
      }
    });
  },
  // Live vote totals from this app's Vote entity (same source as the challenge
  // page), cached 60s. Returns { [challenge_id]: number }.
  async liveVoteTotals(ids) {
    const key = ids.filter(Boolean).slice(0, 100).join(',');
    if (!key) return {};
    return cachedCall(`votes:totals:${key}`, READ_TTL_MS, async () => {
      try {
        const res = await base44.functions.invoke('challengeVotes', {
          action: 'totals',
          challenge_ids: ids.filter(Boolean).slice(0, 100),
        });
        return res.data?.totals || {};
      } catch {
        return {};
      }
    });
  },
  async listEntries(challenge_id, params = {}) {
    // Entries are this site's own (migration/REMOVE-BASE44.md, Phase 2).
    let entries = [];
    try {
      const native = await cachedCall(`native:entries:${challenge_id}`, READ_TTL_MS, async () => {
        const res = await base44.functions.invoke('challengeEngine', { action: 'entries', challenge_id });
        return res.data?.entries || res.entries || [];
      });
      entries = (native || []).map(normEntry).filter(isPubliclyListableEntry);
    } catch { /* no entries to show */ }
    // Override with live per-entry vote counts from this app's Vote entity
    // (same source as the challenge detail page) so cards, banners, and the
    // detail page all show the same numbers.
    if (entries && entries.length) {
      const votes = await this.getChallengeVotes(challenge_id).catch(() => null);
      const counts = votes?.counts || {};
      entries.forEach((e) => {
        if (counts[e.id] != null) e.vote_count = counts[e.id];
      });
      // Re-sort by the live vote count so "leading/top" lists are ranked by
      // the same numbers we just overwrote — not the stale upstream order.
      const sortParam = String(params.sort || '').toLowerCase();
      const voteSorts = ['popular', '-community_votes', 'community_votes', '-vote_count', 'vote_count', '-votes', 'votes'];
      if (voteSorts.includes(sortParam)) {
        entries.sort((a, b) => (b.vote_count || 0) - (a.vote_count || 0));
      }
    }
    return entries || [];
  },
  // Interim compliance gate (Prompt 13) — read-only block status per
  // external challenge_id. Used to annotate challenges so the UI can hide
  // Enter/Vote buttons for launch-blocked challenges.
  async complianceStatuses(ids) {
    try {
      return await getComplianceStatuses(ids);
    } catch {
      return {};
    }
  },
  // Local vote (this app's Vote entity) — server-enforced one vote per user per entry.
  async castVoteLocal(payload) {
    try {
      const res = await base44.functions.invoke('castVote', {
        ...payload,
        // Custom (Challenge-API) logins have no platform session — the signed
        // token is how the server derives their identity.
        session_token: getSessionToken(),
      });
      clearRequestCache('votes:'); // fresh counts on the next read
      clearRequestCache('challenges:list');
      // Confirmed by the server: celebrate.
      if (res.data && !res.data.error && res.data.success !== false) { celebrate(); successTick('Vote recorded!'); }
      return res.data;
    } catch (err) {
      // Surface the backend's message instead of "Request failed with status code N".
      const data = err?.response?.data ?? err?.data;
      if (data?.error) return data;
      throw err;
    }
  },
  // Take back your own vote while voting is open.
  async removeVoteLocal({ entry_id, challenge_id }) {
    try {
      const res = await base44.functions.invoke('castVote', {
        action: 'remove', entry_id, challenge_id, session_token: getSessionToken(),
      });
      clearRequestCache('votes:');
      clearRequestCache('challenges:list');
      return res.data;
    } catch (err) {
      const data = err?.response?.data ?? err?.data;
      if (data?.error) return data;
      throw err;
    }
  },
  // Per-entry vote counts + the entries the current user has already voted.
  async getChallengeVotes(challenge_id, user_email) {
    return cachedCall(`votes:${challenge_id}:${user_email || ''}`, READ_TTL_MS, async () => {
      const res = await base44.functions.invoke('challengeVotes', {
        challenge_id,
        // The server reads whose votes these are from the session, not the email.
        session_token: user_email ? getSessionToken() : null,
      });
      return res.data;
    });
  },
  // Most recent entries across ALL challenges (from the external API).
  // Cached briefly and shared: the home page asks from two sections.
  async latestEntries(limit = 40) {
    return cachedCall(`latest:${limit}`, READ_TTL_MS, async () => {
      const res = await base44.functions.invoke('latestEntries', { limit });
      return res.data;
    });
  },
  // Public running classes (live, approved) from the upstream Classes API.
  async listClasses(limit = 50) {
    const data = await call({ action: 'classes', limit });
    return data.classes || [];
  },
  // Classes the given student email has booked/enrolled in.
  async myClasses(email) {
    const data = await call({ action: 'my_classes', email, session_token: getSessionToken() });
    return data.classes || [];
  },
  async login({ email, password }) {
    return call({ action: 'login', email, password });
  },
  // "Create account": the server emails a code (through SES), then confirms
  // it. verifyRegistration answers exactly like login on success.
  async register({ email, password, date_of_birth, full_name }) {
    return call({ action: 'register', email, password, date_of_birth, full_name });
  },
  async verifyRegistration({ email, code, password, date_of_birth }) {
    return call({ action: 'verify_registration', email, code, password, date_of_birth });
  },
  // The signed-in person's own details for prefilling forms: the name and
  // date of birth given at sign-up, and the state of their last entry.
  async myDetails() {
    const data = await call({ action: 'my_details', session_token: getSessionToken() });
    return data && !data.error ? data : {};
  },
  async resendRegistration(email) {
    return call({ action: 'resend_registration', email });
  },
  async forgotPassword(email) {
    return call({ action: 'forgot_password', email });
  },
  async verifyReset(token) {
    return call({ action: 'verify_reset', token });
  },
  async resetPassword({ token, new_password }) {
    return call({ action: 'reset_password', token, new_password });
  },
  async submitJudgeApplication(payload) {
    return call({ action: 'submit_judge_application', ...payload });
  },
  // Host-a-Challenge form: calls external API + saves local PartnerInquiry
  // record tagged with the logged-in user's email.
  async hostChallengeRequest(formData, loggedInEmail, verificationToken) {
    const res = await base44.functions.invoke('hostChallengeRequest', {
      form_data: formData,
      logged_in_email: loggedInEmail || '',
      verification_token: verificationToken || '',
    });
    return res.data;
  },
};