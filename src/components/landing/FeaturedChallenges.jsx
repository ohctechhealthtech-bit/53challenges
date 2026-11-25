import { Link } from 'react-router-dom';
import { ArrowRight, CalendarClock, Gift, Users } from 'lucide-react';
import ChallengeLink from '@/components/challenges/ChallengeLink';
import ShareButton from '@/components/viral/ShareButton';
import { FadeUp, Letters, Stagger, StaggerItem } from '@/components/animations/entrance';
import { TiltCard } from '@/components/animations/interactive';
import { ENTRY_TYPE_OPTIONS } from '@/components/challenges/entryTypes';
import { categoryMeta } from '@/lib/challenges-data';
import { formatDate } from '@/lib/viralFormat';
import { closingSoon, deadlineOf } from '@/components/landing/useHomeData';
import FlipCountdown from '@/components/landing/FlipCountdown';

const PHASE = {
  submit: { text: 'Open for entries', cls: 'bg-emerald-400 text-emerald-950' },
  vote: { text: 'Voting open', cls: 'bg-brand-gold text-brand-night' },
  upcoming: { text: 'Coming soon', cls: 'bg-brand-blue text-white' },
};
const ORDER = { submit: 0, vote: 1, upcoming: 2 };

/** Featured first, then open challenges by nearest deadline; each challenge once. */
export function pickFeatured(challenges, max = 8) {
  const live = challenges.filter((c) => ORDER[c.phase] !== undefined);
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

function Card({ c }) {
  const cat = categoryMeta(c.category);
  const phase = c.compliance_blocked && c.phase === 'submit' ? { text: 'Opening soon', cls: 'bg-white text-brand-night' } : PHASE[c.phase];
  const fee = Number(c.entry_fee) || 0;
  const types = (c.accepted_entry_types || []).map((t) => ENTRY_TYPE_OPTIONS.find((o) => o.value === t)?.label || t);
  const d = deadlineOf(c);
  const prize = prizeOf(c);
  const canEnter = c.phase === 'submit' && !c.compliance_blocked;
  return (
    <TiltCard className="h-full" max={4}>
      <article className="card-lift magic-border group flex h-full flex-col overflow-hidden rounded-3xl border border-white/10 bg-white/[0.04] text-white">
        <ChallengeLink challengeId={c.id} className="relative block aspect-[4/3] overflow-hidden" style={{ backgroundColor: cat.color }} aria-label={c.theme || c.title}>
          {c.cover_image
            ? <img src={c.cover_image} alt="" loading="lazy" decoding="async" className="h-full w-full object-cover transition-transform duration-700 group-hover:scale-110" />
            : <span className="grid h-full place-items-center text-6xl opacity-40" aria-hidden="true">{cat.icon}</span>}
          <span className="absolute inset-0 bg-gradient-to-t from-brand-night/80 via-transparent to-transparent" aria-hidden="true" />
          {phase && <span className={`absolute left-3 top-3 rounded-full px-2.5 py-1 text-[11px] font-bold ${phase.cls}`}>{phase.text}</span>}
          <span className="absolute bottom-3 left-3 rounded-full bg-white/90 px-2.5 py-1 text-[11px] font-semibold" style={{ color: cat.color }}>{cat.name}</span>
        </ChallengeLink>
        <div className="flex flex-1 flex-col p-5">
          <h3 className="font-heading text-lg font-extrabold leading-snug">
            <ChallengeLink challengeId={c.id} className="hover:underline">{c.theme || c.title}</ChallengeLink>
          </h3>
          {c.brief && <p className="mt-1.5 line-clamp-2 text-sm text-white/65">{c.brief}</p>}
          <dl className="mt-4 space-y-1.5 text-xs text-white/70">
            {types.length > 0 && <div><dt className="sr-only">Entry types</dt><dd>Enter with: {types.join(', ')}</dd></div>}
            <div className="flex flex-wrap gap-x-4 gap-y-1">
              <div><dt className="sr-only">Entry fee</dt><dd className="font-semibold text-white">{fee ? `A$${fee} entry` : 'Free entry'}</dd></div>
              {prize && <div className="flex items-center gap-1"><Gift className="h-3.5 w-3.5 text-brand-gold" aria-hidden="true" /><dt className="sr-only">Prize</dt><dd>{prize}</dd></div>}
            </div>
            {d && <div className="flex items-center gap-1"><CalendarClock className="h-3.5 w-3.5" aria-hidden="true" /><dt className="sr-only">Closing date</dt><dd>{c.phase === 'vote' ? 'Voting closes' : c.phase === 'upcoming' ? 'Opens' : 'Entries close'} {formatDate(d)}</dd></div>}
            <div className="flex items-center gap-1"><Users className="h-3.5 w-3.5" aria-hidden="true" /><dt className="sr-only">Entries</dt><dd>{Number(c.submission_count) || 0} {Number(c.submission_count) === 1 ? 'entry' : 'entries'} · {Number(c.total_votes) || 0} votes</dd></div>
          </dl>
          {closingSoon(c) && (
            <div className="mt-4">
              <FlipCountdown deadline={d} label={c.phase === 'vote' ? 'Voting closes in' : 'Entries close in'} />
            </div>
          )}
          <div className="mt-auto flex flex-wrap items-center gap-2 pt-5">
            <ChallengeLink challengeId={c.id} className="rounded-xl border border-white/15 px-3.5 py-2 text-sm font-bold hover:bg-white/10">View</ChallengeLink>
            {canEnter && <ChallengeLink challengeId={c.id} path="/submit" className="btn-sweep rounded-xl bg-gradient-to-r from-brand-coral to-brand-blue px-3.5 py-2 text-sm font-bold">Join Challenge</ChallengeLink>}
            {c.phase === 'vote' && <ChallengeLink challengeId={c.id} path="/vote" className="btn-sweep rounded-xl bg-brand-gold px-3.5 py-2 text-sm font-bold text-brand-night">Vote</ChallengeLink>}
            <ShareButton url={`/challenges/${c.id}`} title={c.theme || c.title} text={c.brief} label="Share" className="ml-auto inline-flex items-center gap-1.5 text-xs font-semibold text-white/70 hover:text-white" />
          </div>
        </div>
      </article>
    </TiltCard>
  );
}

/** Featured and trending challenges on the deep-purple band. */
export default function FeaturedChallenges({ challenges, loading }) {
  const list = pickFeatured(challenges);
  if (!loading && list.length === 0) return null;
  return (
    <section className="bg-brand-night py-16 text-white sm:py-20" aria-labelledby="featured-heading">
      <div className="container-wide">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <FadeUp>
            <p className="text-xs font-bold uppercase tracking-[0.2em] text-brand-aqua">Happening now</p>
            <h2 id="featured-heading" className="mt-2 font-heading text-3xl font-extrabold tracking-tight sm:text-4xl">
              <Letters text="Featured challenges" />
            </h2>
          </FadeUp>
          <Link to="/challenges" className="arrow-nudge inline-flex items-center gap-1.5 text-sm font-bold text-brand-aqua">View all challenges <ArrowRight className="h-4 w-4" /></Link>
        </div>
        {loading ? (
          <div className="mt-8 grid gap-5 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-4">
            {[0, 1, 2, 3].map((i) => <div key={i} className="aspect-[3/4] animate-pulse rounded-3xl bg-white/5" />)}
          </div>
        ) : (
          <Stagger className="mt-8 grid gap-5 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-4">
            {list.map((c) => <StaggerItem key={c.id} className="h-full"><Card c={c} /></StaggerItem>)}
          </Stagger>
        )}
      </div>
    </section>
  );
}
