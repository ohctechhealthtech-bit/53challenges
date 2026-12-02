import { useEffect, useState } from 'react';
import { base44 } from '@/api/base44Client';
import { getCombinedResults } from '@/lib/votes';
import { challengeApi } from '@/lib/challengeApi';
import { challengePhase } from '@/lib/challenges-data';
import { cachedCall } from '@/lib/requestCache';

/**
 * Verified champions only: CombinedResult rank 1 from closed competitions,
 * plus locked series rank-1 standings. Shared by the Hall of Fame page and
 * the home page so both show exactly the same records. Cached for a minute.
 */
export async function loadChampions() {
  return cachedCall('champions:all', 60_000, async () => {
    const chs = await challengeApi.listChallenges({ status: 'active', limit: 200 }).then((r) => r?.challenges || []).catch(() => []);
    const closed = chs.filter((c) => challengePhase(c) === 'closed');
    const rows = await Promise.all(closed.map(async (c) => {
      const cr = await getCombinedResults(c.id).catch(() => ({ rows: [] }));
      return cr.rows.filter((r) => r.combined_rank === 1).map((r) => ({ ...r, challenge: c }));
    }));
    const champs = rows.flat()
      .sort((a, b) => (b.combined_score || 0) - (a.combined_score || 0))
      .slice(0, 50);
    const sstandings = await base44.entities.SeriesStanding.list('-total_points', 200).catch(() => []);
    const seriesChamps = (sstandings || []).filter((s) => s.rank === 1).map((s) => ({
      entry_title: s.creator_name, creator_name: s.creator_name, combined_score: s.total_points,
      challenge: { theme: 'Series Champion', category: '' }, series: true, state: s.state,
    }));
    return [...champs, ...seriesChamps];
  });
}

export function useChampions(enabled = true) {
  const [state, setState] = useState({ winners: [], loading: true });
  useEffect(() => {
    if (!enabled) return undefined;
    let alive = true;
    loadChampions()
      .then((winners) => alive && setState({ winners, loading: false }))
      .catch(() => alive && setState({ winners: [], loading: false }));
    return () => { alive = false; };
  }, [enabled]);
  return state;
}
