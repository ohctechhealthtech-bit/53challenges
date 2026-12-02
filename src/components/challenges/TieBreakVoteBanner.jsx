import { useEffect, useState } from 'react';
import { Gavel, Loader2 } from 'lucide-react';
import { toast } from 'sonner';
import { base44 } from '@/api/base44Client';
import { useAuth } from '@/lib/AuthContext';

/**
 * A tie-break public vote, when the published rules settle a tie that way:
 * one vote per person per round, for one of the tied entries. Totals are not
 * shown while the vote is open.
 */
export default function TieBreakVoteBanner({ challengeId }) {
  const { isAuthenticated, navigateToLogin } = useAuth();
  const [rounds, setRounds] = useState([]);
  const [busy, setBusy] = useState('');
  const [done, setDone] = useState({});

  useEffect(() => {
    if (!challengeId) return undefined;
    let alive = true;
    base44.functions.invoke('tieBreakVote', { action: 'rounds', challenge_id: challengeId })
      .then((res) => { if (alive) setRounds(res.data?.rounds || []); })
      .catch(() => {});
    return () => { alive = false; };
  }, [challengeId]);

  if (!rounds.length) return null;

  const vote = async (round, entryId) => {
    if (!isAuthenticated) { navigateToLogin(); return; }
    setBusy(`${round.id}:${entryId}`);
    try {
      await base44.functions.invoke('tieBreakVote', { action: 'cast', resolution_id: round.id, entry_id: entryId });
      setDone((d) => ({ ...d, [round.id]: entryId }));
      toast.success('Thank you for voting in the tie-break!');
    } catch (e) {
      const msg = e?.response?.data?.error || e.message;
      if (/already voted/i.test(msg)) setDone((d) => ({ ...d, [round.id]: true }));
      toast.error(msg);
    } finally {
      setBusy('');
    }
  };

  return (
    <div className="mx-auto mt-4 w-full max-w-3xl space-y-3 px-4 sm:px-8">
      {rounds.map((r) => (
        <section key={r.id} className="rounded-2xl border-2 border-amber-400 bg-amber-50 p-4 text-stone-900">
          <p className="flex items-center gap-2 font-bold"><Gavel className="h-5 w-5 text-amber-600" /> Tie-break vote for place {r.place}</p>
          <p className="mt-1 text-sm text-stone-600">
            These entries finished level. Choose one; your vote counts once.
            {r.ends_at && ` Voting closes ${new Date(r.ends_at).toLocaleString('en-AU', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })}.`}
          </p>
          <div className="mt-3 grid gap-2 sm:grid-cols-2">
            {r.entries.map((e) => (
              <button
                key={e.id}
                type="button"
                disabled={!!done[r.id] || !!busy}
                onClick={() => vote(r, e.id)}
                className={'flex items-center justify-between rounded-xl border px-3 py-2 text-left text-sm font-semibold transition disabled:cursor-default '
                  + (done[r.id] === e.id ? 'border-orange-500 bg-orange-100' : 'border-stone-300 bg-white hover:border-orange-400')}
              >
                <span>{e.title}</span>
                {busy === `${r.id}:${e.id}` ? <Loader2 className="h-4 w-4 animate-spin" /> : done[r.id] === e.id ? 'Voted' : 'Vote'}
              </button>
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}
