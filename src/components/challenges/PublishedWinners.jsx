import { Trophy, Medal } from 'lucide-react';
import VerificationBadge from '@/components/results/VerificationBadge';

const ordinal = (n) => {
  const s = ['th', 'st', 'nd', 'rd'];
  const v = n % 100;
  return n + (s[(v - 20) % 10] || s[v] || s[0]);
};

const PLACE_STYLE = {
  1: 'bg-amber-400 text-white',
  2: 'bg-stone-400 text-white',
  3: 'bg-orange-700/80 text-white',
};

/**
 * The winners published from the admin Results tab: one block per award,
 * places in order, joint places marked. A winner whose entry is not public
 * (a child's entry without guardian approval) keeps its place, unnamed.
 */
export default function PublishedWinners({ results }) {
  const winners = results?.winners || [];
  if (!results?.published || winners.length === 0) return null;

  const awards = [];
  const byKey = {};
  winners.forEach((w) => {
    if (!byKey[w.award_key]) {
      byKey[w.award_key] = { key: w.award_key, label: w.award_label, rows: [] };
      awards.push(byKey[w.award_key]);
    }
    byKey[w.award_key].rows.push(w);
  });
  const showAwardTitles = awards.length > 1 || awards.some((a) => a.label && !/^overall$/i.test(a.label));

  return (
    <section className="mx-auto w-full max-w-3xl px-4 py-6 sm:px-8" aria-labelledby="winners-heading">
      <div className="rounded-2xl border border-amber-200 bg-gradient-to-b from-amber-50 to-white p-5 shadow-sm">
        <h2 id="winners-heading" className="flex items-center gap-2 font-heading text-xl font-bold text-stone-900">
          <Trophy className="h-5 w-5 text-amber-500" aria-hidden="true" /> Winners
        </h2>
        <div className="mt-1 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-stone-500">
          {results.published_at && <span>Announced {new Date(results.published_at).toLocaleDateString()}</span>}
          <VerificationBadge verification={results.verification} className="font-semibold !text-emerald-700" />
        </div>
        <div className="mt-4 space-y-5">
          {awards.map((a) => (
            <div key={a.key}>
              {showAwardTitles && a.label && (
                <h3 className="mb-2 flex items-center gap-1.5 text-sm font-bold uppercase tracking-wide text-stone-600">
                  <Medal className="h-4 w-4 text-amber-500" aria-hidden="true" /> {a.label}
                </h3>
              )}
              <ol className="divide-y divide-stone-100 overflow-hidden rounded-xl border border-stone-200 bg-white">
                {a.rows.map((w, i) => (
                  <li key={(w.entry?.id || 'w') + i} className="flex items-center justify-between gap-3 px-4 py-3">
                    <div className="flex min-w-0 items-center gap-3">
                      <span className={'grid h-9 w-9 shrink-0 place-items-center rounded-full text-sm font-extrabold ' + (PLACE_STYLE[w.place] || 'bg-stone-100 text-stone-600')}>
                        {w.place}
                      </span>
                      <div className="min-w-0">
                        <p className="truncate text-sm font-semibold text-stone-900">
                          {w.entry?.title || 'Entry not shown publicly'}
                        </p>
                        <p className="text-xs text-stone-500">
                          {[w.entry?.creator_name, w.entry?.state].filter(Boolean).join(' · ')}
                        </p>
                      </div>
                    </div>
                    <div className="shrink-0 text-right text-xs text-stone-500">
                      <p className="font-semibold text-stone-800">{ordinal(w.place)}{w.joint ? ' (joint)' : ''}</p>
                      {typeof w.score === 'number' && <p>Score {w.score.toFixed(2)}</p>}
                    </div>
                  </li>
                ))}
              </ol>
            </div>
          ))}
        </div>
      </div>
    </section>
  );
}
