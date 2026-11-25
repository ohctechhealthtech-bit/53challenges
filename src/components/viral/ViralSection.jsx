import { useMemo, useState } from 'react';
import AnimatedSection from '@/components/animations/AnimatedSection';
import { FadeUp, Letters, Stagger, StaggerItem } from '@/components/animations/entrance';
import ViralCard from '@/components/viral/ViralCard';
import DecorativeTimer from '@/components/viral/DecorativeTimer';
import { badgesFor, useViralChallenges } from '@/components/viral/useViralChallenges';

// Filters come from each challenge's own label (and real badges for
// Trending); a filter is offered only when at least one challenge matches.
const FILTERS = [
  { key: 'family', label: 'Family', test: (i) => /family|parent/i.test(i.content?.label || '') },
  { key: 'friends', label: 'Friends', test: (i) => /friend/i.test(i.content?.label || '') },
  { key: 'couples', label: 'Couples', test: (i) => /couple/i.test(i.content?.label || '') },
  { key: 'funny', label: 'Funny', test: (i) => /comedy|funny|laugh/i.test(`${i.content?.label} ${i.title}`) },
  { key: 'creative', label: 'Creative', test: (i) => /creative|art|craft|music|dance/i.test(i.content?.label || '') },
  { key: 'trending', label: 'Trending', test: (i, all) => badgesFor(i, all).some((b) => b.key === 'trending') },
];

/**
 * "Think You've Got 53 Seconds?" — the 53 Second Viral Challenges. On the home
 * page it is the signature section (featured challenges, filters, the
 * decorative timer); on Explore it lists them all. Renders nothing until at
 * least one challenge is published.
 */
export default function ViralSection({ featuredOnly = false, signature = false, tone = 'dark', className = '' }) {
  const { items, loading } = useViralChallenges();
  const [filter, setFilter] = useState('all');
  const base = featuredOnly ? items.filter((i) => i.featured) : items;
  const filters = useMemo(() => FILTERS.filter((f) => base.some((i) => f.test(i, items))), [base, items]);
  const active = filters.find((f) => f.key === filter);
  const shown = active ? base.filter((i) => active.test(i, items)) : base;
  if (loading || base.length === 0) return null;

  return (
    <AnimatedSection
      page="explore"
      tone={tone}
      id="53-seconds"
      className={`${signature ? 'bg-[radial-gradient(120%_80%_at_0%_0%,#2a1052_0%,#140B29_55%)] text-white' : ''} ${className}`}
      aria-labelledby="viral-heading"
    >
      <div className="container-wide py-14 sm:py-20">
        <div className="flex flex-wrap items-center justify-between gap-8">
          <div className="max-w-2xl">
            <p className="text-xs font-bold uppercase tracking-[0.2em] text-brand-coral">53 Second Viral Challenges</p>
            <h2 id="viral-heading" className="mt-2 font-heading text-3xl font-extrabold tracking-tight sm:text-5xl">
              <Letters text="Think You've Got 53 Seconds?" />
            </h2>
            <FadeUp delay={0.1}>
              <p className="gradient-text-live mt-3 font-heading text-xl font-bold sm:text-2xl">Real people. Real reactions. Real fun.</p>
              <p className="mt-3 text-base text-white/75">
                Challenge your friends, surprise your family, capture unforgettable reactions and share your moment with Australia.
              </p>
            </FadeUp>
          </div>
          {signature && <DecorativeTimer />}
        </div>

        {filters.length > 0 && (
          <div className="mt-8 flex flex-wrap gap-2" role="group" aria-label="Filter viral challenges">
            {[{ key: 'all', label: 'All' }, ...filters].map((f) => (
              <button
                key={f.key}
                type="button"
                aria-pressed={filter === f.key}
                onClick={() => setFilter(f.key)}
                className={`rounded-full px-4 py-2 text-sm font-semibold transition ${filter === f.key ? 'bg-white text-brand-night' : 'bg-white/10 text-white/80 hover:bg-white/20'}`}
              >
                {f.label}
              </button>
            ))}
          </div>
        )}

        <Stagger key={filter} className="mt-8 grid gap-5 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-4">
          {shown.map((item, i) => (
            <StaggerItem key={item.id} className="h-full">
              <ViralCard item={item} all={items} index={i} />
            </StaggerItem>
          ))}
        </Stagger>
      </div>
    </AnimatedSection>
  );
}
