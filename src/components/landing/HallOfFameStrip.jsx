import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { useChampions } from '@/hooks/useChampions';
import { ArrowRight, Trophy } from 'lucide-react';
import ChampionCard from '@/components/halloffame/ChampionCard';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';
import { Wave } from '@/components/landing/PlayDecor';

/**
 * Hall of Fame preview: verified champions only (the same records as the
 * Hall of Fame page). Before the first champion is inducted it says so.
 */
export default function HallOfFameStrip() {
  // Champion records take several requests, so they load only when this
  // section is about to scroll into view. A fixed-height placeholder holds
  // its place until then, so nothing jumps.
  const probe = useRef(null);
  const [near, setNear] = useState(false);
  useEffect(() => {
    const el = probe.current;
    if (!el || typeof IntersectionObserver === 'undefined') { setNear(true); return undefined; }
    const io = new IntersectionObserver(([e]) => { if (e.isIntersecting) { setNear(true); io.disconnect(); } }, { rootMargin: '600px' });
    io.observe(el);
    return () => io.disconnect();
  }, []);
  const { winners, loading } = useChampions(near);
  if (!near || loading) return <div ref={probe} className="h-[420px] bg-brand-cloud" aria-hidden="true" />;
  const top = winners.slice(0, 3);
  return (
    <>
    <Wave bg="#F8FAFF" fill="#172044" />
    <section className="relative isolate overflow-hidden bg-[radial-gradient(90%_70%_at_50%_30%,#3d3a86_0%,#172044_62%)] py-16 text-white sm:py-20" aria-labelledby="fame-heading">
      <div className="container-wide">
        <FadeUp className="text-center">
          <span className="mx-auto grid h-16 w-16 place-items-center rounded-full bg-brand-gold/15 ring-1 ring-brand-gold/40">
            <Trophy className="c53-bob h-8 w-8 text-brand-gold" aria-hidden="true" />
          </span>
          <h2 id="fame-heading" className="mt-4 font-heading text-3xl font-extrabold tracking-tight sm:text-4xl">
            The <span className="shimmer-gold">Hall of Fame</span>
          </h2>
          <p className="mx-auto mt-2 max-w-xl text-white/70">Champions are inducted once a competition closes and its results pass independent audit.</p>
        </FadeUp>
        {top.length > 0 ? (
          <Stagger className="mt-10 grid gap-5 md:grid-cols-3">
            {top.map((w, i) => (
              <StaggerItem key={(w.entry_id || w.creator_name || 'c') + i} className="h-full">
                <ChampionCard champion={w} position={i + 1} featured />
              </StaggerItem>
            ))}
          </Stagger>
        ) : (
          <p className="mx-auto mt-8 max-w-md rounded-2xl border border-brand-gold/30 bg-brand-gold/10 p-5 text-center text-sm text-white/80">
            Our first champions will be celebrated here soon. Could it be you?
          </p>
        )}
        <div className="mt-8 text-center">
          <Link to="/hall-of-fame" className="arrow-nudge inline-flex items-center gap-2 rounded-2xl border border-brand-gold/50 px-6 py-3 font-bold text-brand-gold transition hover:bg-brand-gold/10">
            View Hall of Fame <ArrowRight className="h-4 w-4" />
          </Link>
        </div>
      </div>
    </section>
    <Wave bg="#172044" fill="#F8FAFF" flip />
    </>
  );
}
