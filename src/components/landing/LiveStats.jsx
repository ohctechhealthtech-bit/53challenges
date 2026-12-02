import { Flame, Hourglass, Users, Heart, Trophy } from 'lucide-react';
import { CountUp } from '@/components/animations/interactive';
import { Stagger, StaggerItem } from '@/components/animations/entrance';
import { closingSoon, isOpen } from '@/components/landing/useHomeData';

/**
 * Live challenge activity, from real records only: challenge phases and
 * deadlines, entry counts and live vote totals from the challenge list, and
 * the number of verified champions. Nothing is estimated; when the data did
 * not load the strip is not shown at all.
 */
export default function LiveStats({ challenges, error, winners }) {
  if (error || !challenges.length) return null;
  const stats = [
    { icon: Flame, label: 'Active challenges', value: challenges.filter(isOpen).length, color: 'text-brand-coral' },
    { icon: Hourglass, label: 'Closing this week', value: challenges.filter(closingSoon).length, color: 'text-brand-gold' },
    { icon: Users, label: 'Entries submitted', value: challenges.reduce((n, c) => n + (Number(c.submission_count) || 0), 0), color: 'text-brand-blue' },
    { icon: Heart, label: 'Votes cast', value: challenges.reduce((n, c) => n + (Number(c.total_votes) || 0), 0), color: 'text-brand-coral' },
    { icon: Trophy, label: 'Winners celebrated', value: winners.length, color: 'text-brand-gold' },
  ];
  return (
    <section className="bg-brand-mist text-brand-night" aria-label="Live challenge activity">
      <div className="container-wide -mt-8 pb-8 sm:-mt-10">
        <Stagger className="relative z-20 grid grid-cols-2 gap-3 rounded-3xl border border-brand-night/5 bg-white p-4 shadow-[0_24px_60px_-30px_rgba(20,11,41,0.35)] sm:grid-cols-3 sm:p-6 lg:grid-cols-5">
          {stats.map((s) => (
            <StaggerItem key={s.label} className="flex items-center gap-3 rounded-2xl p-2 sm:p-3">
              <span className="grid h-11 w-11 shrink-0 place-items-center rounded-2xl bg-brand-mist">
                <s.icon className={`h-5 w-5 ${s.color}`} aria-hidden="true" />
              </span>
              <span>
                <span className="block font-heading text-2xl font-extrabold leading-none sm:text-3xl"><CountUp to={s.value} /></span>
                <span className="mt-1 block text-xs font-medium text-brand-night/60">{s.label}</span>
              </span>
            </StaggerItem>
          ))}
        </Stagger>
      </div>
    </section>
  );
}
