import { Link } from 'react-router-dom';
import { ArrowRight, Award, Crown, Gift, Medal, Sparkles, Star as StarIcon, Users, Compass } from 'lucide-react';
import ChallengeLink from '@/components/challenges/ChallengeLink';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';
import { isOpen } from '@/components/landing/useHomeData';
import { Ribbon, Star, Trophy } from '@/components/landing/PlayDecor';

const BENEFITS = [
  { icon: Sparkles, title: 'Showcase your talent', cls: 'from-brand-pink to-brand-orange' },
  { icon: Users, title: 'Challenge your friends', cls: 'from-brand-blue to-brand-violet' },
  { icon: Compass, title: 'Discover new experiences', cls: 'from-brand-mint to-brand-blue' },
  { icon: StarIcon, title: 'Earn recognition', cls: 'from-brand-yellow to-brand-orange' },
  { icon: Gift, title: 'Compete for available prizes', cls: 'from-brand-violet to-brand-pink' },
  { icon: Medal, title: 'Celebrate achievements', cls: 'from-brand-orange to-brand-yellow' },
  { icon: Crown, title: 'Join the Hall of Fame', cls: 'from-brand-yellow to-brand-pink' },
];

const prizeOf = (c) => {
  const p = c.prize_summary || c.prize || c.prize_pool;
  return p && p !== 0 ? (typeof p === 'number' ? `A$${p.toLocaleString('en-AU')}` : String(p)) : '';
};

/**
 * "Your Next Winning Moment Starts Here." What taking part brings, with real
 * prizes listed only where an open challenge has one. It never suggests that
 * every entry wins.
 */
export default function RewardsSection({ challenges = [] }) {
  const prizes = challenges.filter((c) => isOpen(c) && prizeOf(c)).slice(0, 4);
  return (
    <section className="relative isolate overflow-hidden bg-[linear-gradient(180deg,#F8FAFF_0%,#FFF3CF_30%,#FFE6D8_70%,#F8FAFF_100%)] py-16 text-brand-indigo sm:py-20" aria-labelledby="rewards-heading">
      <Trophy className="c53-bob pointer-events-none absolute -right-6 top-6 hidden h-40 w-40 opacity-90 md:block" />
      <Star className="c53-twirl pointer-events-none absolute left-[6%] top-[14%] h-8 w-8" color="#FF9F43" />
      <Star className="c53-twirl pointer-events-none absolute left-[46%] bottom-[8%] h-6 w-6" color="#743DE0" style={{ animationDelay: '-2s' }} />
      <Ribbon className="c53-bob pointer-events-none absolute right-[20%] top-[8%] h-8 w-24" color="#FF4F81" style={{ '--r': '8deg' }} />
      <div className="container-wide relative">
        <FadeUp className="max-w-2xl">
          <p className="inline-flex items-center gap-2 rounded-full bg-white px-3.5 py-1.5 text-xs font-extrabold text-brand-orange shadow-sm"><Award className="h-4 w-4" /> Rewards &amp; achievements</p>
          <h2 id="rewards-heading" className="mt-3 font-heading text-3xl font-extrabold tracking-tight sm:text-5xl">Your Next Winning Moment Starts Here.</h2>
          <p className="mt-3 text-brand-indigo/70">Every challenge is a chance to shine. Prizes depend on each challenge and its rules, and not every entry wins one, but everyone gets the fun.</p>
        </FadeUp>

        <Stagger className="mt-8 grid grid-cols-2 gap-3 sm:grid-cols-4 lg:grid-cols-7">
          {BENEFITS.map((b) => (
            <StaggerItem key={b.title}>
              <div className="group flex h-full flex-col items-center rounded-3xl bg-white/85 p-4 text-center shadow-[0_14px_34px_-22px_rgba(23,32,68,0.5)] ring-1 ring-white backdrop-blur transition hover:-translate-y-1">
                <span className={`grid h-14 w-14 place-items-center rounded-2xl bg-gradient-to-br ${b.cls} text-white shadow-lg transition-transform duration-500 group-hover:rotate-[-8deg] group-hover:scale-110`}>
                  <b.icon className="h-7 w-7" aria-hidden="true" />
                </span>
                <p className="mt-3 text-sm font-extrabold leading-tight">{b.title}</p>
              </div>
            </StaggerItem>
          ))}
        </Stagger>

        {prizes.length > 0 && (
          <FadeUp className="mt-8 rounded-3xl bg-brand-indigo p-5 text-white sm:p-6">
            <p className="flex items-center gap-2 font-heading text-lg font-extrabold"><Gift className="h-5 w-5 text-brand-yellow" /> Prizes on offer right now</p>
            <ul className="mt-3 grid gap-2 sm:grid-cols-2">
              {prizes.map((c) => (
                <li key={c.id}>
                  <ChallengeLink challengeId={c.id} className="flex items-center justify-between gap-3 rounded-2xl bg-white/10 px-4 py-3 transition hover:bg-white/15">
                    <span className="min-w-0"><span className="block truncate font-bold">{c.theme || c.title}</span><span className="block truncate text-sm text-brand-yellow">{prizeOf(c)}</span></span>
                    <ArrowRight className="h-4 w-4 shrink-0" />
                  </ChallengeLink>
                </li>
              ))}
            </ul>
            <p className="mt-3 text-xs text-white/60">Prizes, eligibility and judging are set out in each challenge's rules.</p>
          </FadeUp>
        )}

        <div className="mt-8">
          <Link to="/challenges" className="btn-sweep arrow-nudge inline-flex items-center gap-2 rounded-2xl bg-gradient-to-r from-brand-pink to-brand-orange px-6 py-3.5 font-extrabold text-white shadow-[0_14px_30px_-12px_rgba(255,79,129,0.7)]">
            Find your challenge <ArrowRight className="h-5 w-5" />
          </Link>
        </div>
      </div>
    </section>
  );
}
