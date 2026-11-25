import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';
import { cachedCall } from '@/lib/requestCache';

/**
 * 53 Second Viral Challenges (server: viral/ViralChallengeController).
 * Public reads are cached briefly; admin calls always go to the server.
 */
async function call(action, body = {}) {
  try {
    const res = await base44.functions.invoke('viralChallenges', { action, ...body, session_token: getSessionToken() });
    return res.data;
  } catch (err) {
    const data = err?.response?.data ?? err?.data;
    throw new Error(data?.error || err?.message || 'Request failed');
  }
}

export const VIRAL_FORMATS = [
  { key: 'hero', label: 'Hero banner', w: 1920, h: 1080 },
  { key: 'card', label: 'Listing card', w: 1200, h: 900 },
  { key: 'instagram', label: 'Instagram post', w: 1080, h: 1350 },
  { key: 'story', label: 'Story / Reel cover', w: 1080, h: 1920 },
  { key: 'share', label: 'Social share', w: 1200, h: 630 },
];

export const viralApi = {
  list: () => cachedCall('viral:list', 60_000, async () => (await call('list')).challenges || []),
  get: (params) => call('get', params).then((d) => d.challenge),
  adminList: () => call('admin_list').then((d) => d.challenges || []),
  save: (challenge) => call('save', { challenge }).then((d) => d.challenge),
  duplicate: (id) => call('duplicate', { id }).then((d) => d.challenge),
  setStatus: (id, status) => call('set_status', { id, status }).then((d) => d.challenge),
  link: (id, upstreamId) => call('link', { id, upstream_challenge_id: upstreamId }).then((d) => d.challenge),
  remove: (id) => call('delete', { id }),
  entryChecks: (challengeId) => call('entry_checks', { challenge_id: challengeId }).then((d) => d.checks || []),
};

/** Challenges hidden on this site (server: hidden/HiddenChallengeController). Admin only. */
async function hiddenCall(action, body = {}) {
  const res = await base44.functions.invoke('hiddenChallenges', { action, ...body, session_token: getSessionToken() })
    .catch((err) => { throw new Error(err?.response?.data?.error || err?.message || 'Request failed'); });
  return res.data;
}

export const hiddenApi = {
  list: () => hiddenCall('list').then((d) => d.hidden || []),
  hide: (challenge_id, title, reason) => hiddenCall('hide', { challenge_id, title, reason }),
  restore: (challenge_id) => hiddenCall('restore', { challenge_id }),
};
