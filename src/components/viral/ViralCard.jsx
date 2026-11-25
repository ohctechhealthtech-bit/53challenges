import { Link } from 'react-router-dom';
import { Clock, Timer, Users, Video, ArrowRight } from 'lucide-react';
import ShareButton from '@/components/viral/ShareButton';
import { badgesFor } from '@/components/viral/useViralChallenges';
import { formatDate } from '@/lib/viralFormat';
import SmartImg from '@/components/SmartImg';

const GRADIENTS = [
  'from-orange-500 via-pink-500 to-purple-600',
  'from-sky-500 via-indigo-500 to-purple-600',
  'from-amber-400 via-orange-500 to-red-500',
  'from-emerald-400 via-teal-500 to-sky-600',
];

/** One viral challenge in the discovery grid: large image card with the facts that exist. */
export default function ViralCard({ item, all, index = 0, light = false }) {
  const c = item.content || {};
  const badges = badgesFor(item, all);
  const to = `/53-seconds/${item.slug}`;
  const canJoin = item.live && item.phase === 'submit';
  const fee = Number(c.entry_fee) || 0;
  return (
    <article className={`card-lift group flex h-full flex-col overflow-hidden rounded-3xl ${light ? 'bg-white text-brand-indigo shadow-[0_20px_50px_-25px_rgba(23,32,68,0.6)]' : 'border border-border bg-card shadow-sm'}`}>
      <Link to={to} className="relative block aspect-[4/3] overflow-hidden" aria-label={item.title}>
        {c.images?.card ? (
          <SmartImg
            width={400}
            src={c.images.card}
            alt={c.image_alt || ''}
            width="1200"
            height="900"
            loading="lazy"
            decoding="async"
            className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-110"
          />
        ) : (
          <div className={`grid h-full w-full place-items-center bg-gradient-to-br ${GRADIENTS[index % GRADIENTS.length]} p-6 text-center`}>
            <span className="font-heading text-2xl font-extrabold text-white drop-shadow">{item.title}</span>
          </div>
        )}
        <span className="absolute inset-x-0 bottom-0 h-1/2 bg-gradient-to-t from-black/55 to-transparent" aria-hidden="true" />
        {badges.length > 0 && (
          <div className="absolute left-3 top-3 flex flex-wrap gap-1.5">
            {badges.map((b) => <span key={b.key} className={`rounded-full px-2.5 py-1 text-[11px] font-bold shadow ${b.cls}`}>{b.label}</span>)}
          </div>
        )}
        {c.label && <span className="absolute bottom-3 left-3 rounded-full bg-white/90 px-3 py-1 text-xs font-semibold text-slate-900">{c.label}</span>}
      </Link>

      <div className="flex flex-1 flex-col p-5">
        <h3 className="font-heading text-xl font-extrabold leading-snug">
          <Link to={to} className="hover:underline">{item.title}</Link>
        </h3>
        <p className={`mt-1 text-sm font-semibold ${light ? 'text-brand-pink' : 'text-primary'}`}>{c.hook}</p>

        <dl className={`mt-4 grid grid-cols-2 gap-x-3 gap-y-2 text-xs ${light ? 'text-brand-indigo/65' : 'text-muted-foreground'}`}>
          {c.participants && <div className="flex items-center gap-1.5"><Users className="h-3.5 w-3.5" aria-hidden="true" /><dt className="sr-only">Participants</dt><dd>{c.participants}</dd></div>}
          {c.prep_time && <div className="flex items-center gap-1.5"><Clock className="h-3.5 w-3.5" aria-hidden="true" /><dt className="sr-only">Preparation</dt><dd>{c.prep_time} prep</dd></div>}
          <div className="flex items-center gap-1.5"><Video className="h-3.5 w-3.5" aria-hidden="true" /><dt className="sr-only">Video length</dt><dd>Up to {c.max_seconds || 53}s video</dd></div>
          <div className="flex items-center gap-1.5"><dt className="sr-only">Entry fee</dt><dd className={`font-semibold ${light ? 'text-brand-indigo' : 'text-foreground'}`}>{fee ? `A$${fee} entry` : 'Free entry'}</dd></div>
          {item.closes && <div className="col-span-2 flex items-center gap-1.5"><Timer className="h-3.5 w-3.5" aria-hidden="true" /><dt className="sr-only">Closes</dt><dd>{item.phase === 'vote' ? 'Voting closes' : 'Entries close'} {formatDate(item.closes)}</dd></div>}
          {item.entries !== null && <div className="col-span-2"><dt className="sr-only">Entries</dt><dd>{item.entries === 1 ? '1 entry' : `${item.entries} entries`} so far</dd></div>}
          {!item.live && <div className="col-span-2"><dd className="font-semibold text-amber-600">Opening soon</dd></div>}
        </dl>

        <div className="mt-auto flex flex-wrap gap-2 pt-5">
          <Link to={to} className={`arrow-nudge inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-sm font-bold ${light ? 'bg-brand-cloud ring-1 ring-brand-indigo/10' : 'border border-border'}`}>
            View Challenge <ArrowRight className="h-4 w-4" />
          </Link>
          {canJoin ? (
            <Link to={`/challenges/${item.upstream_challenge_id}/submit`} className={`btn-sweep inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-sm font-bold ${light ? 'bg-gradient-to-r from-brand-pink to-brand-orange text-white' : 'bg-primary text-primary-foreground'}`}>
              Join Challenge
            </Link>
          ) : (
            <span className={`inline-flex cursor-not-allowed items-center rounded-xl px-4 py-2 text-sm font-semibold ${light ? 'bg-brand-indigo/5 text-brand-indigo/50' : 'bg-muted text-muted-foreground'}`} title={item.phase === 'vote' ? 'Entries are closed; voting is open.' : 'Entries are not open yet.'}>
              {item.phase === 'vote' ? 'Voting open' : 'Join soon'}
            </span>
          )}
          <Link to={`${to}#how-to-play`} className={`inline-flex items-center rounded-xl px-2 py-2 text-sm font-semibold hover:underline ${light ? 'text-brand-violet' : 'text-primary'}`}>How to play</Link>
          <ShareButton url={to} title={item.title} text={c.hook} className={`inline-flex items-center gap-1.5 rounded-xl px-3 py-2 text-sm font-semibold ${light ? 'text-brand-indigo/60 hover:text-brand-indigo' : 'text-muted-foreground hover:text-foreground'}`} label="Share with friends" />
        </div>
      </div>
    </article>
  );
}
