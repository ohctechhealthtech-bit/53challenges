import { useEffect, useState } from 'react';
import { viralApi } from '@/lib/viralApi';
import { challengeApi } from '@/lib/challengeApi';
import { challengePhase, daysLeft } from '@/lib/challenges-data';

/**
 * Published viral challenges, each joined with its linked platform challenge
 * for the live facts: dates, phase, real entry count. Nothing is made up:
 * with no linked live challenge the card says "Opening soon" and shows no
 * count or deadline.
 */
export function withLive(v, live) {
  const phase = live ? challengePhase(live) : 'upcoming';
  const closes = live ? (phase === 'vote' ? live.voting_ends_at : live.submission_ends_at || live.end_date) : null;
  return {
    ...v,
    live: live || null,
    phase,
    closes: closes || null,
    daysLeft: closes ? daysLeft(closes) : null,
    entries: live ? Number(live.submission_count) || 0 : null,
  };
}

export function badgesFor(item, all = []) {
  const c = item.content || {};
  const out = [];
  const created = item.created_date ? new Date(item.created_date).getTime() : 0;
  if (created && Date.now() - created < 14 * 86400000) out.push({ key: 'new', label: 'New Challenge', cls: 'bg-sky-500 text-white' });
  if (!Number(c.entry_fee)) out.push({ key: 'free', label: 'Free Entry', cls: 'bg-emerald-500 text-white' });
  if (c.involves_children || /family/i.test(c.label || '')) out.push({ key: 'family', label: 'Family Friendly', cls: 'bg-pink-500 text-white' });
  if (item.phase === 'vote') out.push({ key: 'vote', label: 'Voting Open', cls: 'bg-amber-400 text-slate-900' });
  if (item.phase === 'submit' && item.daysLeft !== null && item.daysLeft <= 3) out.push({ key: 'closing', label: 'Closing Soon', cls: 'bg-red-500 text-white' });
  // Trending only on real numbers: the most entries in the series, at least 10.
  const max = Math.max(0, ...all.map((x) => x.entries || 0));
  if (item.entries >= 10 && item.entries === max) out.push({ key: 'trending', label: 'Trending', cls: 'bg-purple-500 text-white' });
  return out;
}

export function useViralChallenges() {
  const [state, setState] = useState({ items: [], loading: true });
  useEffect(() => {
    let alive = true;
    (async () => {
      try {
        const [list, { challenges }] = await Promise.all([
          viralApi.list(),
          challengeApi.listChallenges({ status: 'active', limit: 200 }).catch(() => ({ challenges: [] })),
        ]);
        const byId = new Map((challenges || []).map((c) => [c.id, c]));
        const items = list.map((v) => withLive(v, byId.get(v.upstream_challenge_id)));
        if (alive) setState({ items, loading: false });
      } catch {
        if (alive) setState({ items: [], loading: false });
      }
    })();
    return () => { alive = false; };
  }, []);
  return state;
}
