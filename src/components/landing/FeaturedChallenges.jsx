import { useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, CalendarClock, Gift, Users } from 'lucide-react';
import ChallengeLink from '@/components/challenges/ChallengeLink';
import ShareButton from '@/components/viral/ShareButton';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';
import { TiltCard } from '@/components/animations/interactive';
import { useMotion } from '@/components/animations/AnimationProvider';
import { categoryMeta } from '@/lib/challenges-data';
import { formatDate } from '@/lib/viralFormat';
import { closingSoon, deadlineOf } from '@/components/landing/useHomeData';
import FlipCountdown from '@/components/landing/FlipCountdown';
import CoverMedia, { coverVideoOf } from '@/components/challenges/CoverMedia';

const ORDER = { submit: 0, vote: 1, upcoming: 2 };

/** Featured first, then open challenges by nearest deadline; each challenge once. */
export function pickFeatured(challenges, max = 8) {
  const seen = new Set();
  const live = challenges.filter((c) => ORDER[c.phase] !== undefined && !seen.has(c.id) && seen.add(c.id));
  const byDeadline = (a, b) => new Date(deadlineOf(a) || 8.64e15) - new Date(deadlineOf(b) || 8.64e15);
  const featured = live.filter((c) => c.is_featured).sort(byDeadline);
  const rest = live.filter((c) => !c.is_featured).sort((a, b) => ORDER[a.phase] - ORDER[b.phase] || byDeadline(a, b));
  return [...featured, ...rest].slice(0, max);
}

const prizeOf = (c) => {
  const p = c.prize_summary || c.prize || c.prize_pool;
  if (p === undefined || p === null || p === '' || p === 0) return '';
  return typeof p === 'number' ? `A$${p.toLocaleString('en-AU')}` : String(p);
};
const isVideoFile = (u) => /^https:\/\/.+\.(mp4|webm|mov|m4v)(\?|$)/i.test(String(u || ''));

/** Status chips, only when the record supports them. */
function chips(c, trendingId) {
  const out = [];
  if (c.compliance_blocked && c.phase === 'submit') out.push(['Opening soon', 'bg-white text-brand-indigo']);
  else if (c.phase === 'submit') out.push(['Open for entries', 'bg-brand-mint text-brand-indigo']);
  else if (c.phase === 'vote') out.push(['Voting open', 'bg-brand-violet text-white']);
  else if (c.phase === 'upcoming') out.push(['Coming soon', 'bg-brand-blue text-white']);
  if (closingSoon(c)) out.push(['Closing soon', 'bg-brand-orange text-white']);
  if (c.sponsor_name || (Array.isArray(c.sponsors) && c.sponsors.length)) out.push(['Sponsored', 'bg-brand-yellow text-brand-indigo']);
  if (trendingId && c.id === trendingId) out.push(['Trending 🔥', 'bg-brand-pink text-white']);
  return out;
}

export function Card({ c, trendingId }) {
  const { pointerFx } = useMotion();
  const vref = useRef(null);
  const [preview, setPreview] = useState(false);
  const cat = categoryMeta(c.category);
  const fee = Number(c.entry_fee) || 0;
  const d = deadlineOf(c);
  const prize = prizeOf(c);
  const canEnter = c.phase === 'submit' && !c.compliance_blocked;
  const video = isVideoFile(c.intro?.video_url) ? c.intro.video_url : '';
  const entries = Number(c.submission_count) || 0;

  return (
    <TiltCard className="h-full" max={5}>
      <article
        className="card-lift magic-border group flex h-full flex-col overflow-hidden rounded-3xl bg-white text-brand-indigo shadow-[0_18px_45px_-28px_rgba(23,32,68,0.55)] ring-1 ring-brand-indigo/5"
        onMouseEnter={() => { if (video && pointerFx) setPreview(true); }}
        onMouseLeave={() => { setPreview(false); vref.current?.pause(); }}
      >
        <ChallengeLink challengeId={c.id} className="relative block aspect-[4/3] overflow-hidden" style={{ backgroundColor: cat.color }} aria-label={c.theme || c.title}>
          {c.cover_image
            ? <CoverMedia width={400} image={c.cover_image} video={coverVideoOf(c)} loading="lazy" className="h-full w-full object-cover transition-transform duration-700 group-hover:scale-110" />
            : <span className="grid h-full place-items-center text-6xl opacity-50" aria-hidden="true">{cat.icon}</span>}
          {preview && <video ref={vref} src={video} muted loop autoPlay playsInline preload="none" className="absolute inset-0 h-full w-full object-cover" aria-hidden="true" />}
          <span className="absolute inset-x-0 bottom-0 h-1/3 bg-gradient-to-t from-black/40 to-transparent" aria-hidden="true" />
          <span className="absolute left-3 top-3 flex flex-wrap gap-1.5">
            {chips(c, trendingId).map(([t, cls]) => <span key={t} className={`rounded-full px-2.5 py-1 text-[11px] font-extrabold shadow ${cls}`}>{t}</span>)}
          </span>
        </ChallengeLink>
        <div className="flex flex-1 flex-col p-5">
          <p className="text-[11px] font-bold uppercase tracking-wider" style={{ color: cat.color }}>{cat.name}</p>
          <h3 className="mt-1 font-heading text-lg font-extrabold leading-snug">
            <ChallengeLink challengeId={c.id} className="hover:underline">{c.theme || c.title}</ChallengeLink>
          </h3>
          <dl className="mt-3 flex flex-wrap gap-x-4 gap-y-1.5 text-xs text-brand-indigo/65">
            <div><dt className="sr-only">Entry fee</dt><dd className={`rounded-full px-2 py-0.5 font-bold ${fee ? 'bg-brand-orange/15 text-brand-orange' : 'bg-brand-mint/15 text-emerald-700'}`}>{fee ? `A$${fee} entry` : 'Free entry'}</dd></div>
            {prize && <div className="flex items-center gap-1"><Gift className="h-3.5 w-3.5 text-brand-orange" aria-hidden="true" /><dt className="sr-only">Prize</dt><dd className="font-semibold text-brand-indigo">{prize}</dd></div>}
            {d && <div className="flex items-center gap-1"><CalendarClock className="h-3.5 w-3.5" aria-hidden="true" /><dt className="sr-only">Closing date</dt><dd>{c.phase === 'vote' ? 'Voting closes' : c.phase === 'upcoming' ? 'Opens' : 'Closes'} {formatDate(d)}</dd></div>}
            {entries > 0 && <div className="flex items-center gap-1"><Users className="h-3.5 w-3.5" aria-hidden="true" /><dt className="sr-only">Entries</dt><dd>{entries} {entries === 1 ? 'entry' : 'entries'}</dd></div>}
          </dl>
          {closingSoon(c) && <div className="mt-3"><FlipCountdown deadline={d} label={c.phase === 'vote' ? 'Voting closes in' : 'Entries close in'} /></div>}
          <div className="mt-auto flex items-center gap-2 pt-4">
            {canEnter && <ChallengeLink challengeId={c.id} path="/submit" className="btn-sweep arrow-nudge inline-flex flex-1 items-center justify-center gap-1.5 rounded-xl bg-gradient-to-r from-brand-blue to-brand-violet px-3.5 py-2.5 text-sm font-extrabold text-white">Join <ArrowRight className="h-4 w-4" /></ChallengeLink>}
            {c.phase === 'vote' && <ChallengeLink challengeId={c.id} path="/vote" className="btn-sweep arrow-nudge inline-flex flex-1 items-center justify-center gap-1.5 rounded-xl bg-gradient-to-r from-brand-pink to-brand-orange px-3.5 py-2.5 text-sm font-extrabold text-white">Vote now <ArrowRight className="h-4 w-4" /></ChallengeLink>}
            {!canEnter && c.phase !== 'vote' && <ChallengeLink challengeId={c.id} className="arrow-nudge inline-flex flex-1 items-center justify-center gap-1.5 rounded-xl bg-brand-cloud px-3.5 py-2.5 text-sm font-extrabold text-brand-indigo ring-1 ring-brand-indigo/10">View <ArrowRight className="h-4 w-4" /></ChallengeLink>}
            <ShareButton url={`/challenges/${c.id}`} title={c.theme || c.title} text={c.brief} label="Share" className="inline-flex items-center gap-1 rounded-xl px-2.5 py-2.5 text-xs font-bold text-brand-indigo/60 hover:bg-brand-cloud hover:text-brand-indigo" />
          </div>
        </div>
      </article>
    </TiltCard>
  );
}

/** What's Everyone Playing? Trending and featured challenges, bright and image-first. */
export default function FeaturedChallenges({ challenges, loading }) {
  const list = pickFeatured(challenges);
  // "Trending" only on real numbers: the most entries, at least 10.
  const top = [...list].sort((a, b) => (Number(b.submission_count) || 0) - (Number(a.submission_count) || 0))[0];
  const trendingId = top && Number(top.submission_count) >= 10 ? top.id : null;
  if (!loading && list.length === 0) return null;
  return (
    <section className="relative bg-brand-cloud pb-16 pt-4 text-brand-indigo sm:pb-20" aria-labelledby="featured-heading">
      <div className="container-wide">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <FadeUp>
            <h2 id="featured-heading" className="font-heading text-3xl font-extrabold tracking-tight sm:text-4xl">What's Everyone Playing?</h2>
            <p className="mt-2 text-brand-indigo/65">Discover exciting challenges and find your next adventure.</p>
          </FadeUp>
          <Link to="/challenges" className="arrow-nudge inline-flex items-center gap-1.5 rounded-full bg-white px-4 py-2 text-sm font-extrabold text-brand-blue shadow-sm ring-1 ring-brand-indigo/10">See all challenges <ArrowRight className="h-4 w-4" /></Link>
        </div>
        {loading ? (
          <div className="mt-8 grid gap-5 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
            {[0, 1, 2, 3].map((i) => <div key={i} className="aspect-[3/4] animate-pulse rounded-3xl bg-brand-indigo/5" />)}
          </div>
        ) : (
          <Stagger className="mt-8 grid gap-5 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
            {list.map((c) => <StaggerItem key={c.id} className="h-full"><Card c={c} trendingId={trendingId} /></StaggerItem>)}
          </Stagger>
        )}
      </div>
    </section>
  );
}
