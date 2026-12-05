import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Volume2, VolumeX, PartyPopper, ChevronUp, ChevronDown } from 'lucide-react';
import { toast } from 'sonner';
import ReelItem from './ReelItem';

// The "Thanks for voting" popup shows once per challenge (remembered in this
// browser); every later vote there gets a small toast instead.
const THANKS_KEY = (challengeId) => `vote-thanks-shown:${challengeId}`;
function thanksAlreadyShown(challengeId) {
  try { return !!window.localStorage.getItem(THANKS_KEY(challengeId)); } catch { return false; }
}
function rememberThanks(challengeId) {
  try { window.localStorage.setItem(THANKS_KEY(challengeId), String(Date.now())); } catch { /* storage off */ }
}

/**
 * Instagram-reel style voting: one entry per screen, swipe or scroll to the
 * next. Whichever reel is mostly on screen plays; the one you scrolled past
 * stops. Starts muted (browsers block sound on autoplay) with a sound toggle.
 */
export default function ReelFeed({
  entries, votedIds, voteCounts, commentCounts, finished, complianceBlocked, votingNotice = '', onVoteChange, onOpen,
  // Open at this entry (a "View entry" link) instead of the first one; once.
  startEntryId = '',
  showRanks = true,
  // A feed of entries from many challenges passes false: only the toast.
  thanksPopup = true,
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

  // The first time the entries arrive, open at the linked entry if there is
  // one; after that, a filter change starts from the top.
  const startedAt = useRef('');
  const shownList = useRef('');
  useEffect(() => {
    const root = scroller.current;
    // The same entries in the same order (only counts changed): stay put.
    const listKey = entries.map((e) => e.id).join(',');
    if (listKey === shownList.current) return;
    shownList.current = listKey;
    const at = startEntryId && startedAt.current !== startEntryId
      ? entries.findIndex((e) => e.id === startEntryId) : -1;
    if (at >= 0) {
      startedAt.current = startEntryId;
      setActive(at);
      // Every reel is one scroller-height tall.
      root?.scrollTo({ top: at * root.clientHeight });
      // And bring the player itself into view, so the entry is on screen
      // (and, being mostly visible, starts playing).
      requestAnimationFrame(() => root?.scrollIntoView({ behavior: 'smooth', block: 'center' }));
      return;
    }
    setActive(0);
    root?.scrollTo({ top: 0 });
  }, [entries, startEntryId]);

  const go = useCallback((i) => {
    const el = items.current[Math.max(0, Math.min(entries.length - 1, i))];
    el?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }, [entries.length]);

  const thank = useCallback((entry) => {
    const challengeId = entry?.challenge_id || '';
    if (thanksPopup && challengeId && !thanksAlreadyShown(challengeId)) {
      rememberThanks(challengeId);
      setThanks(entry);
      return;
    }
    toast.success('Thank you for voting!');
  }, [thanksPopup]);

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
              showRanks={showRanks}
              complianceBlocked={complianceBlocked}
              votingNotice={votingNotice}
              commentCount={commentCounts[e.id] || 0}
              onVoteChange={onVoteChange}
              onVotedThanks={thank}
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
