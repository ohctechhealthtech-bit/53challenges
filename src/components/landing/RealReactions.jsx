import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Heart, Play, Share2 } from 'lucide-react';
import { challengeApi } from '@/lib/challengeApi';
import EntryThumb from '@/components/challenges/EntryThumb';
import ShareButton from '@/components/viral/ShareButton';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';
import CommunityMarquee from '@/components/landing/CommunityMarquee';
import { Wave } from '@/components/landing/PlayDecor';

const isVideo = (u) => /\.(mp4|mov|m4v|webm)(\?|$)/i.test(String(u || ''));

/**
 * One approved entry as a vertical card. Only the poster loads; the video is
 * fetched when the visitor presses play, and always plays with controls (so
 * sound is never forced on anyone).
 */
function ReactionCard({ e }) {
  const [playing, setPlaying] = useState(false);
  const url = e.work_url;
  const voteHref = `/challenges/${e.challenge_id}/vote?entry=${e.id}`;
  return (
    <article className="card-lift group flex h-full flex-col overflow-hidden rounded-3xl border border-white/10 bg-white/[0.04]">
      <div className="relative aspect-[9/16] overflow-hidden bg-black">
        {playing && isVideo(url) ? (
          <video src={url} controls autoPlay playsInline preload="auto" className="h-full w-full object-cover" aria-label={e.title || 'Challenge entry'} />
        ) : (
          <>
            <EntryThumb entry={e} className="h-full w-full object-cover transition-transform duration-700 group-hover:scale-105" />
            <span className="absolute inset-0 bg-gradient-to-t from-black/70 via-transparent to-black/10" aria-hidden="true" />
            {isVideo(url) ? (
              <button type="button" onClick={() => setPlaying(true)} className="absolute inset-0 grid place-items-center" aria-label={`Play ${e.title || 'entry'}`}>
                <span className="grid h-14 w-14 place-items-center rounded-full bg-white/90 text-brand-night shadow-xl transition-transform group-hover:scale-110"><Play className="ml-0.5 h-6 w-6" /></span>
              </button>
            ) : (
              <Link to={voteHref} className="absolute inset-0" aria-label={`Watch ${e.title || 'entry'}`} />
            )}
          </>
        )}
      </div>
      <div className="flex flex-1 flex-col p-4 text-white">
        <p className="line-clamp-1 font-bold">{e.title || 'Entry'}</p>
        <p className="line-clamp-1 text-xs text-white/60">{[e.creator_name, e.challenge_title].filter(Boolean).join(' · ')}</p>
        <div className="mt-auto flex items-center gap-2 pt-3">
          <Link to={voteHref} className="inline-flex items-center gap-1.5 rounded-full bg-brand-coral px-3 py-1.5 text-xs font-bold text-white"><Heart className="h-3.5 w-3.5" /> Vote · {Number(e.community_votes) || 0}</Link>
          <ShareButton url={voteHref} title={e.title || 'A 53 Challenges entry'} label="Share" className="inline-flex items-center gap-1 text-xs font-semibold text-white/70 hover:text-white" />
        </div>
      </div>
    </article>
  );
}

/**
 * Watch real reactions: approved entries only (the latestEntries feed returns
 * moderator-approved entries and leaves out children's entries until a
 * guardian approves). With nothing approved yet, an invitation to take part.
 */
export default function RealReactions({ challenges = [] }) {
  const [state, setState] = useState({ entries: [], loading: true });
  useEffect(() => {
    let alive = true;
    challengeApi.latestEntries(24)
      .then((d) => {
        const seen = new Set();
        const entries = (d?.entries || []).filter((e) => e?.id && e.challenge_id && !seen.has(e.id) && seen.add(e.id)).slice(0, 8);
        if (alive) setState({ entries, loading: false });
      })
      .catch(() => alive && setState({ entries: [], loading: false }));
    return () => { alive = false; };
  }, []);

  // Nothing approved to show: the section is left out entirely.
  if (state.loading || state.entries.length === 0) return null;
  return (
    <>
    <Wave bg="#F8FAFF" fill="#172044" />
    <section className="bg-brand-indigo py-14 text-white sm:py-16" aria-labelledby="reactions-heading">
      <div className="container-wide">
        <FadeUp>
          <p className="text-xs font-bold uppercase tracking-[0.2em] text-brand-yellow">From the community</p>
          <h2 id="reactions-heading" className="mt-2 font-heading text-3xl font-extrabold tracking-tight sm:text-4xl">
            <span className="text-brand-mint">Watch.</span> <span className="text-brand-yellow">Laugh.</span> <span className="text-brand-pink">React.</span> <span className="text-white">Vote.</span>
          </h2>
        </FadeUp>
        <CommunityMarquee challenges={challenges} />
        {state.entries.length === 0 ? (
          <FadeUp className="mt-8 rounded-3xl border border-white/10 bg-white/[0.04] p-8 text-center">
            <Share2 className="mx-auto h-8 w-8 text-brand-aqua" aria-hidden="true" />
            <p className="mt-3 font-heading text-xl font-bold">Be the first to share your moment.</p>
            <p className="mt-1 text-white/65">Approved entries appear here for everyone to watch and vote on.</p>
            <Link to="/challenges" className="btn-sweep mt-5 inline-flex rounded-xl bg-gradient-to-r from-brand-coral to-brand-blue px-5 py-2.5 font-bold">Find a challenge</Link>
          </FadeUp>
        ) : (
          <Stagger className="mt-8 grid grid-cols-2 gap-3 sm:gap-4 md:grid-cols-3 lg:grid-cols-4">
            {state.entries.map((e) => <StaggerItem key={e.id} className="h-full"><ReactionCard e={e} /></StaggerItem>)}
          </Stagger>
        )}
      </div>
    </section>
    <Wave bg="#172044" fill="#F8FAFF" flip />
    </>
  );
}
