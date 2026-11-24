import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Volume2, VolumeX, PartyPopper, ChevronUp, ChevronDown } from 'lucide-react';
import ReelItem from './ReelItem';

/**
 * Instagram-reel style voting: one entry per screen, swipe or scroll to the
 * next. Whichever reel is mostly on screen plays; the one you scrolled past
 * stops. Starts muted (browsers block sound on autoplay) with a sound toggle.
 */
export default function ReelFeed({
  entries, votedIds, voteCounts, commentCounts, finished, complianceBlocked, onVoteChange, onOpen,
}) {
  const navigate = useNavigate();
  const scroller = useRef(null);
  const items = useRef([]);
  const [active, setActive] = useState(0);
  const [muted, setMuted] = useState(true);
  const [thanks, setThanks] = useState(null);

  // The reel that is at least 60% visible is the one that plays.
  useEffect(() => {
    const root = scroller.current;
    if (!root) return undefined;
    const io = new IntersectionObserver((records) => {
      for (const r of records) {
        if (r.isIntersecting && r.intersectionRatio >= 0.6) {
          setActive(Number(r.target.dataset.index));
        }
      }
    }, { root, threshold: [0.6] });
    items.current.forEach((el) => el && io.observe(el));
    return () => io.disconnect();
  }, [entries]);

  // A filter change starts from the top.
  useEffect(() => {
    setActive(0);
    scroller.current?.scrollTo({ top: 0 });
  }, [entries]);

  const go = useCallback((i) => {
    const el = items.current[Math.max(0, Math.min(entries.length - 1, i))];
    el?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }, [entries.length]);

  useEffect(() => {
    const onKey = (e) => {
      if (['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement?.tagName)) return;
      if (e.key === 'ArrowDown' || e.key === 'j') { e.preventDefault(); go(active + 1); }
      if (e.key === 'ArrowUp' || e.key === 'k') { e.preventDefault(); go(active - 1); }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [active, go]);

  return (
    <div className="relative mx-auto w-full max-w-md">
      <div
        ref={scroller}
        className="h-[calc(100dvh-170px)] min-h-[480px] snap-y snap-mandatory overflow-y-scroll rounded-none bg-black sm:rounded-3xl [scrollbar-width:none] [&::-webkit-scrollbar]:hidden"
      >
        {entries.map((e, i) => (
          <div key={e.id} className="h-full">
            <ReelItem
              entry={e}
              index={i}
              active={i === active}
              muted={muted}
              voted={votedIds.has(e.id)}
              count={voteCounts[e.id] ?? e.community_votes ?? e.vote_count ?? 0}
              finished={finished}
              complianceBlocked={complianceBlocked}
              commentCount={commentCounts[e.id] || 0}
              onVoteChange={onVoteChange}
              onVotedThanks={(entry) => setThanks(entry)}
              onOpen={onOpen}
              registerRef={(el) => { items.current[i] = el; }}
            />
          </div>
        ))}
      </div>

      {/* Sound + position */}
      <button
        type="button"
        onClick={() => setMuted((m) => !m)}
        aria-label={muted ? 'Turn sound on' : 'Turn sound off'}
        className="absolute left-3 top-3 z-10 grid h-10 w-10 place-items-center rounded-full bg-black/50 text-white backdrop-blur"
      >
        {muted ? <VolumeX className="h-5 w-5" /> : <Volume2 className="h-5 w-5" />}
      </button>
      <span className="absolute right-3 top-3 z-10 rounded-full bg-black/50 px-2.5 py-1 text-xs font-semibold text-white backdrop-blur">
        {entries.length ? active + 1 : 0} / {entries.length}
      </span>
      <div className="absolute -right-14 top-1/2 hidden -translate-y-1/2 flex-col gap-2 lg:flex">
        <button type="button" onClick={() => go(active - 1)} disabled={active === 0} aria-label="Previous entry"
          className="grid h-10 w-10 place-items-center rounded-full border border-stone-300 bg-white text-stone-700 shadow disabled:opacity-40">
          <ChevronUp className="h-5 w-5" />
        </button>
        <button type="button" onClick={() => go(active + 1)} disabled={active >= entries.length - 1} aria-label="Next entry"
          className="grid h-10 w-10 place-items-center rounded-full border border-stone-300 bg-white text-stone-700 shadow disabled:opacity-40">
          <ChevronDown className="h-5 w-5" />
        </button>
      </div>

      {thanks && (
        <div className="fixed inset-0 z-[60] flex items-center justify-center bg-black/60 p-4" role="dialog" aria-modal="true" aria-labelledby="vote-thanks-title">
          <div className="w-full max-w-sm rounded-2xl bg-white p-6 text-center text-stone-900 shadow-2xl">
            <div className="mx-auto grid h-14 w-14 place-items-center rounded-full bg-orange-100 text-orange-600">
              <PartyPopper className="h-7 w-7" />
            </div>
            <h2 id="vote-thanks-title" className="mt-4 text-xl font-extrabold">Thanks for voting!</h2>
            <p className="mt-1 text-sm text-stone-600">
              Your vote for <strong>{thanks.title || 'this entry'}</strong>
              {thanks.creator_name ? <> by {thanks.creator_name}</> : null} is in. You can take it back any time while voting is open.
            </p>
            <p className="mt-4 text-sm font-semibold">Want to vote in another challenge?</p>
            <div className="mt-4 flex flex-col gap-2">
              <button type="button" onClick={() => navigate('/challenges?phase=vote')}
                className="rounded-full bg-orange-500 px-5 py-2.5 font-bold text-white hover:bg-orange-600">
                Yes, show me challenges
              </button>
              <button type="button" onClick={() => { setThanks(null); go(active + 1); }}
                className="rounded-full border border-stone-300 px-5 py-2.5 font-semibold text-stone-700 hover:bg-stone-50">
                Keep watching this one
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
