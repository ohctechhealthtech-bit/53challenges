import { useEffect, useState } from 'react';
import { Heart, MessageCircle, Share2, Maximize2, Loader2, X } from 'lucide-react';
import { motion, AnimatePresence } from 'framer-motion';
import { challengeApi } from '@/lib/challengeApi';
import { useAuth } from '@/lib/AuthContext';
import { getSessionToken } from '@/lib/customSession';
import { divisionBySlug } from '@/lib/challenges-data';
import CommentSection from '@/components/challenges/discover/CommentSection';
import { STATE_NAMES } from '@/components/challenges/discover/discoverConstants';
import ReelMedia from './ReelMedia';
import { toast } from 'sonner';

// After signing in, come back to this exact entry (the vote page opens it).
const voteReturnPath = (e) => (e?.challenge_id || e?.id)
  ? `${window.location.pathname.replace(/\/$/, '')}?entry=${encodeURIComponent(e.id)}`
  : undefined;

/** One full-height reel: the entry's work, its details, and vote / comment / share. */
export default function ReelItem({
  entry, index, active, muted, voted, count, finished, complianceBlocked, votingNotice = '',
  commentCount = 0, onVoteChange, onVotedThanks, onOpen, registerRef,
  // Ranks and vote totals only once results are public (judging stays confidential).
  showRanks = true,
}) {
  const { isAuthenticated, navigateToLogin, clearChallengeApiSession } = useAuth();
  const [busy, setBusy] = useState(false);
  const [burst, setBurst] = useState(0);
  const [commentsOpen, setCommentsOpen] = useState(false);
  const [comments, setComments] = useState(commentCount);
  useEffect(() => { setComments(commentCount); }, [commentCount]);
  useEffect(() => { if (!active) setCommentsOpen(false); }, [active]);

  const division = divisionBySlug(entry.division);
  // votingNotice is set while voting is outside its window ("Voting opens …").
  const canVote = !finished && !complianceBlocked && !votingNotice;

  const toggleVote = async () => {
    if (!isAuthenticated && !getSessionToken()) { navigateToLogin(voteReturnPath(entry)); return; }
    if (busy) return;
    setBusy(true);
    try {
      if (voted) {
        const res = await challengeApi.removeVoteLocal({ entry_id: entry.id, challenge_id: entry.challenge_id });
        if (res?.success) {
          onVoteChange(entry.id, false, res.votes);
          toast('Vote removed', { description: `You took back your vote for "${entry.title || 'this entry'}".` });
        } else {
          toast.error(res?.error || 'Could not remove your vote.');
        }
        return;
      }
      const res = await challengeApi.castVoteLocal({ entry_id: entry.id, challenge_id: entry.challenge_id });
      if (res?.success) {
        onVoteChange(entry.id, true, res.votes);
        setBurst(Date.now());
        onVotedThanks(entry);
      } else if (res?.duplicate) {
        onVoteChange(entry.id, true, res.votes ?? count);
        toast('You already voted for this entry.');
      } else if (/signed in|sign in|unauthor/i.test(res?.error || '')) {
        clearChallengeApiSession?.();
        toast.error('Your sign-in has expired. Taking you to the login page…');
        setTimeout(() => navigateToLogin(voteReturnPath(entry)), 1500);
      } else {
        toast.error(res?.error || 'Vote could not be registered.');
      }
    } catch (e) {
      toast.error(e?.message || 'Something went wrong.');
    } finally {
      setBusy(false);
    }
  };

  const share = async () => {
    const url = `${window.location.origin}/challenges/${entry.challenge_id || ''}?entry=${entry.id}`;
    try {
      if (navigator.share) await navigator.share({ title: entry.title, url });
      else { await navigator.clipboard.writeText(url); toast.success('Link copied'); }
    } catch { /* cancelled */ }
  };

  const SideButton = ({ label, onClick, children, disabled }) => (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      aria-label={label}
      className="flex flex-col items-center gap-1 text-white drop-shadow disabled:opacity-60"
    >
      {children}
    </button>
  );

  return (
    <section
      ref={registerRef}
      data-index={index}
      className="relative flex h-full w-full snap-start snap-always items-center justify-center overflow-hidden bg-black"
      aria-label={`Entry ${index + 1}: ${entry.title || 'untitled'}`}
    >
      <div className="absolute inset-0 flex items-center justify-center">
        <ReelMedia entry={entry} active={active} muted={muted} />
      </div>

      {/* Readability for the text and buttons over the media. */}
      <div className="pointer-events-none absolute inset-x-0 bottom-0 h-1/2 bg-gradient-to-t from-black/85 via-black/30 to-transparent" />

      {/* Details */}
      <div className="absolute bottom-0 left-0 right-20 p-4 text-white sm:p-5">
        <p className="text-sm font-semibold text-white/80">@{entry.creator_name || 'entrant'}</p>
        <h3 className="mt-0.5 line-clamp-2 text-lg font-extrabold leading-snug">{entry.title || 'Untitled entry'}</h3>
        {entry.description && <p className="mt-1 line-clamp-2 text-sm text-white/85">{entry.description}</p>}
        <div className="mt-2 flex flex-wrap gap-1.5 text-[11px] font-semibold">
          {entry.state && <span className="rounded-full bg-white/15 px-2 py-0.5 backdrop-blur">{STATE_NAMES[entry.state] || entry.state}</span>}
          {division && <span className="rounded-full bg-white/15 px-2 py-0.5 backdrop-blur">{division.name}</span>}
          {entry.is_winner && showRanks && <span className="rounded-full bg-amber-400 px-2 py-0.5 text-black">🏆 Winner</span>}
          {entry.is_finalist && <span className="rounded-full bg-violet-500/90 px-2 py-0.5 text-white">★ Finalist</span>}
          {finished && showRanks && <span className="rounded-full bg-amber-400/90 px-2 py-0.5 text-black">#{index + 1} · {count} {count === 1 ? 'vote' : 'votes'}</span>}
        </div>
      </div>

      {/* Side actions */}
      <div className="absolute bottom-6 right-3 flex flex-col items-center gap-5 sm:right-4">
        {canVote ? (
          <SideButton label={voted ? 'Remove your vote' : 'Vote for this entry'} onClick={toggleVote} disabled={busy}>
            <span className={`relative grid h-12 w-12 place-items-center rounded-full ${voted ? 'bg-orange-500' : 'bg-white/20 backdrop-blur'}`}>
              {busy ? <Loader2 className="h-6 w-6 animate-spin" /> : <Heart className={`h-6 w-6 ${voted ? 'fill-current' : ''}`} />}
              <AnimatePresence>
                {burst > 0 && (
                  <motion.span
                    key={burst}
                    initial={{ scale: 0.6, opacity: 0.9 }}
                    animate={{ scale: 2.4, opacity: 0 }}
                    transition={{ duration: 0.7 }}
                    className="pointer-events-none absolute inset-0 rounded-full bg-orange-400"
                  />
                )}
              </AnimatePresence>
            </span>
            <span className="text-xs font-bold">{voted ? 'Voted' : 'Vote'}</span>
          </SideButton>
        ) : (
          <span className="rounded-full bg-black/50 px-2 py-1 text-[11px] font-semibold text-white/80">
            {complianceBlocked ? 'Voting not open' : votingNotice || 'Voting closed'}
          </span>
        )}
        <SideButton label={`${comments} comments`} onClick={() => setCommentsOpen((o) => !o)}>
          <span className="grid h-12 w-12 place-items-center rounded-full bg-white/20 backdrop-blur"><MessageCircle className="h-6 w-6" /></span>
          <span className="text-xs font-bold">{comments}</span>
        </SideButton>
        <SideButton label="Share" onClick={share}>
          <span className="grid h-12 w-12 place-items-center rounded-full bg-white/20 backdrop-blur"><Share2 className="h-6 w-6" /></span>
          <span className="text-xs font-bold">Share</span>
        </SideButton>
        <SideButton label="View entry" onClick={() => onOpen?.(index)}>
          <span className="grid h-10 w-10 place-items-center rounded-full bg-white/20 backdrop-blur"><Maximize2 className="h-5 w-5" /></span>
        </SideButton>
      </div>

      {/* Comments sheet */}
      <AnimatePresence>
        {commentsOpen && (
          <motion.div
            initial={{ y: '100%' }}
            animate={{ y: 0 }}
            exit={{ y: '100%' }}
            transition={{ type: 'tween', duration: 0.25 }}
            className="absolute inset-x-0 bottom-0 z-20 max-h-[65%] overflow-y-auto rounded-t-2xl bg-white p-4 text-stone-900"
          >
            <div className="mb-2 flex items-center justify-between">
              <p className="font-bold">Comments</p>
              <button type="button" onClick={() => setCommentsOpen(false)} aria-label="Close comments" className="rounded-full p-1 hover:bg-stone-100">
                <X className="h-5 w-5" />
              </button>
            </div>
            <CommentSection entryId={entry.id} challengeId={entry.challenge_id} onCountChange={setComments} />
          </motion.div>
        )}
      </AnimatePresence>
    </section>
  );
}
