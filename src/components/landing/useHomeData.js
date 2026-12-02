import { useEffect, useState } from 'react';
import { challengeApi } from '@/lib/challengeApi';
import { challengePhase, daysLeft, isPublicChallenge } from '@/lib/challenges-data';

/**
 * The public challenge list for the homepage, fetched once (and cached by
 * challengeApi) and shared by the hero cards, live stats and featured grid.
 * Each challenge appears once: the list is de-duplicated by id.
 */
export function useHomeChallenges() {
  const [state, setState] = useState({ challenges: [], loading: true, error: false });
  useEffect(() => {
    let alive = true;
    challengeApi.listChallenges({ status: 'active', limit: 200 })
      .then((r) => {
        const seen = new Set();
        const list = (r?.challenges || []).filter((c) => {
          if (!c?.id || seen.has(c.id) || !isPublicChallenge(c)) return false;
          seen.add(c.id);
          return true;
        }).map((c) => ({ ...c, phase: challengePhase(c) }));
        if (alive) setState({ challenges: list, loading: false, error: false });
      })
      .catch(() => alive && setState({ challenges: [], loading: false, error: true }));
    return () => { alive = false; };
  }, []);
  return state;
}

export const deadlineOf = (c) => (c.phase === 'vote' ? c.voting_ends_at : c.phase === 'upcoming' ? c.starts_at : (c.submission_ends_at || c.end_date));
export const isOpen = (c) => c.phase === 'submit' || c.phase === 'vote';
export const closingSoon = (c) => isOpen(c) && deadlineOf(c) && daysLeft(deadlineOf(c)) <= 7;
