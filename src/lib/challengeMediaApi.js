import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';
import { cachedCall, clearRequestCache } from '@/lib/requestCache';

/** Page media and play steps per challenge (server: media/ChallengeMediaController). */
export const challengeMediaApi = {
  get: (challengeId) => cachedCall(`media:${challengeId}`, 60_000, async () => {
    try {
      const res = await base44.functions.invoke('challengeMedia', { action: 'get', challenge_id: challengeId });
      return res.data?.media || {};
    } catch {
      return {};
    }
  }),
  save: async (challengeId, media) => {
    try {
      const res = await base44.functions.invoke('challengeMedia', { action: 'save', challenge_id: challengeId, media, session_token: getSessionToken() });
      clearRequestCache(`media:${challengeId}`);
      return res.data?.media;
    } catch (err) {
      throw new Error(err?.response?.data?.error || err?.message || 'Could not save the media.');
    }
  },
};
