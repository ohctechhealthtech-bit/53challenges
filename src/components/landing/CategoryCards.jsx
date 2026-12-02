import { Link } from 'react-router-dom';
import { ArrowRight } from 'lucide-react';
import { useCategories } from '@/hooks/useCategories';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';
import SmartImg from '@/components/SmartImg';

// Each category gets its own accent from the palette (cycled in order).
const ACCENTS = [
  { ring: 'hover:ring-brand-pink', chip: 'bg-brand-pink', tint: 'from-brand-pink/45' },
  { ring: 'hover:ring-brand-mint', chip: 'bg-brand-mint text-brand-indigo', tint: 'from-brand-mint/45' },
  { ring: 'hover:ring-brand-orange', chip: 'bg-brand-orange', tint: 'from-brand-orange/45' },
  { ring: 'hover:ring-brand-violet', chip: 'bg-brand-violet', tint: 'from-brand-violet/45' },
  { ring: 'hover:ring-brand-blue', chip: 'bg-brand-blue', tint: 'from-brand-blue/45' },
  { ring: 'hover:ring-brand-yellow', chip: 'bg-brand-yellow text-brand-indigo', tint: 'from-brand-yellow/45' },
];

const FALLBACK_IMG = 'https://images.unsplash.com/photo-1499209974431-9ece4f496a52?auto=format&fit=crop&w=900&q=70';

/**
 * Explore by activity: large image cards for the live categories. Each opens
 * the challenge list filtered to that category.
 */
export default function CategoryCards() {
  const { categories, loading } = useCategories();
  if (!loading && !categories.length) return null;
  return (
    <section className="bg-brand-cloud py-16 text-brand-indigo sm:py-20" aria-labelledby="activity-heading">
      <div className="container-wide">
        <FadeUp className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <h2 id="activity-heading" className="font-heading text-3xl font-extrabold tracking-tight sm:text-4xl">Explore by activity</h2>
            <p className="mt-2 text-brand-night/65">Find the kind of challenge that suits you.</p>
          </div>
          <Link to="/challenges" className="arrow-nudge inline-flex items-center gap-1.5 text-sm font-bold text-brand-blue">All challenges <ArrowRight className="h-4 w-4" /></Link>
        </FadeUp>
        {loading ? (
          <div className="mt-8 grid grid-cols-2 gap-4 lg:grid-cols-3">
            {[0, 1, 2, 3, 4, 5].map((i) => <div key={i} className="aspect-[4/3] animate-pulse rounded-3xl bg-brand-night/5" />)}
          </div>
        ) : (
          <Stagger className="mt-8 grid grid-cols-2 gap-3 sm:gap-4 lg:grid-cols-3">
            {categories.map((cat, i) => { const a = ACCENTS[i % ACCENTS.length]; return (
              <StaggerItem key={cat.slug}>
                <Link
                  to={`/challenges?category=${encodeURIComponent(cat.slug)}`}
                  className={`group relative block aspect-[4/3] overflow-hidden rounded-3xl shadow-[0_18px_50px_-30px_rgba(23,32,68,0.6)] ring-4 ring-transparent transition-[box-shadow,transform] duration-500 hover:-translate-y-1 focus-visible:outline-none focus-visible:ring-brand-blue/50 ${a.ring}`}
                >
                  <SmartImg width={480} src={cat.image || FALLBACK_IMG} alt="" loading="lazy" decoding="async" className="h-full w-full object-cover transition-transform duration-700 group-hover:scale-110" />
                  <span className="absolute inset-0 bg-gradient-to-t from-brand-night/90 via-brand-night/30 to-transparent transition-opacity duration-500 group-hover:opacity-90" aria-hidden="true" />
                  <span className={`absolute inset-0 bg-gradient-to-tr ${a.tint} to-transparent opacity-0 transition-opacity duration-500 group-hover:opacity-100`} aria-hidden="true" />
                  <span className={`absolute right-3 top-3 rounded-full px-2.5 py-1 text-[11px] font-extrabold text-white shadow transition-transform duration-500 group-hover:scale-110 ${a.chip}`}>Play</span>
                  <span className="absolute inset-x-4 bottom-4 text-white">
                    <span className="block font-heading text-lg font-extrabold leading-tight transition-transform duration-500 group-hover:-translate-y-1 sm:text-2xl">{cat.icon ? `${cat.icon} ` : ''}{cat.name}</span>
                    <span className="mt-1 hidden items-center gap-1 text-sm font-semibold text-brand-aqua opacity-0 transition-all duration-500 group-hover:opacity-100 sm:inline-flex">See challenges <ArrowRight className="h-4 w-4" /></span>
                  </span>
                </Link>
              </StaggerItem>
            ); })}
          </Stagger>
        )}
      </div>
    </section>
  );
}
