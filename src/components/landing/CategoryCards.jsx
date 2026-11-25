import { Link } from 'react-router-dom';
import { ArrowRight } from 'lucide-react';
import { useCategories } from '@/hooks/useCategories';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';

const FALLBACK_IMG = 'https://images.unsplash.com/photo-1499209974431-9ece4f496a52?auto=format&fit=crop&w=900&q=70';

/**
 * Explore by activity: large image cards for the live categories. Each opens
 * the challenge list filtered to that category.
 */
export default function CategoryCards() {
  const { categories, loading } = useCategories();
  if (!loading && !categories.length) return null;
  return (
    <section className="bg-brand-mist py-16 text-brand-night sm:py-20" aria-labelledby="activity-heading">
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
            {categories.map((cat) => (
              <StaggerItem key={cat.slug}>
                <Link
                  to={`/challenges?category=${encodeURIComponent(cat.slug)}`}
                  className="group relative block aspect-[4/3] overflow-hidden rounded-3xl shadow-[0_18px_50px_-30px_rgba(20,11,41,0.6)] focus-visible:outline-none focus-visible:ring-4 focus-visible:ring-brand-blue/50"
                >
                  <img src={cat.image || FALLBACK_IMG} alt="" loading="lazy" decoding="async" className="h-full w-full object-cover transition-transform duration-700 group-hover:scale-110" />
                  <span className="absolute inset-0 bg-gradient-to-t from-brand-night/90 via-brand-night/30 to-transparent transition-opacity duration-500 group-hover:opacity-90" aria-hidden="true" />
                  <span className="absolute inset-0 bg-gradient-to-br from-brand-blue/0 to-brand-coral/0 transition-colors duration-500 group-hover:from-brand-blue/25 group-hover:to-brand-coral/25" aria-hidden="true" />
                  <span className="absolute inset-x-4 bottom-4 text-white">
                    <span className="block font-heading text-lg font-extrabold leading-tight transition-transform duration-500 group-hover:-translate-y-1 sm:text-2xl">{cat.icon ? `${cat.icon} ` : ''}{cat.name}</span>
                    <span className="mt-1 hidden items-center gap-1 text-sm font-semibold text-brand-aqua opacity-0 transition-all duration-500 group-hover:opacity-100 sm:inline-flex">See challenges <ArrowRight className="h-4 w-4" /></span>
                  </span>
                </Link>
              </StaggerItem>
            ))}
          </Stagger>
        )}
      </div>
    </section>
  );
}
