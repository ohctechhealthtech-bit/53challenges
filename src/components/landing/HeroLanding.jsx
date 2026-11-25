import { useRef } from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, Play, Sparkles } from 'lucide-react';
import AnimatedBackground from '@/components/animations/backgrounds/AnimatedBackground';
import { useMotion } from '@/components/animations/AnimationProvider';
import { Magnetic } from '@/components/animations/interactive';
import { SouthernCross } from '@/components/animations/ambient';
import { categoryMeta } from '@/lib/challenges-data';
import { formatDate } from '@/lib/viralFormat';
import { deadlineOf } from '@/components/landing/useHomeData';

const PHASE = { submit: 'Open for entries', vote: 'Voting open', upcoming: 'Coming soon', closed: 'Finished' };

/** A real challenge as a small floating card in the hero. */
function FloatCard({ c, className, style, depth }) {
  const cat = categoryMeta(c.category);
  const d = deadlineOf(c);
  return (
    <Link
      to={`/challenges/${c.id}`}
      data-depth={depth}
      className={`c53-parallax glass absolute w-52 overflow-hidden rounded-2xl text-white shadow-2xl transition-transform hover:scale-[1.03] ${className}`}
      style={style}
    >
      <div className="relative h-28" style={{ backgroundColor: cat.color }}>
        {c.cover_image && <img src={c.cover_image} alt="" loading="lazy" decoding="async" className="h-full w-full object-cover" />}
        <span className="absolute left-2 top-2 rounded-full bg-black/55 px-2 py-0.5 text-[10px] font-bold backdrop-blur">{PHASE[c.phase] || ''}</span>
      </div>
      <div className="p-3">
        <p className="line-clamp-2 text-sm font-bold leading-snug">{c.theme || c.title}</p>
        <p className="mt-1 text-[11px] text-white/70">{cat.name}{d ? ` · ${c.phase === 'vote' ? 'votes close' : 'closes'} ${formatDate(d)}` : ''}</p>
      </div>
    </Link>
  );
}

/**
 * "Life Is More Fun With A Challenge." Dark, image-led hero on the brand's
 * deep purple with a soft aurora behind (never over) the content. The
 * headline is plain text so it paints at once (it is the page's largest
 * element); the second line carries the animated gradient. Floating cards are
 * real open challenges; they drift slightly with the pointer on desktop.
 */
export default function HeroLanding({ settings, challenges }) {
  const { pointerFx, reduced, gentle } = useMotion();
  const ref = useRef(null);
  const frame = useRef(0);
  const cards = challenges.filter((c) => c.phase === 'submit' || c.phase === 'vote').slice(0, 3);
  const media = settings.image || cards[0]?.cover_image || '';

  const onMove = (e) => {
    if (!pointerFx || frame.current) return;
    const el = ref.current;
    const { clientX, clientY } = e;
    frame.current = requestAnimationFrame(() => {
      frame.current = 0;
      if (!el) return;
      const r = el.getBoundingClientRect();
      el.style.setProperty('--px', ((clientX - r.left) / r.width - 0.5).toFixed(3));
      el.style.setProperty('--py', ((clientY - r.top) / r.height - 0.5).toFixed(3));
    });
  };

  return (
    <section
      ref={ref}
      onPointerMove={onMove}
      className="relative isolate overflow-hidden bg-brand-night text-white"
      aria-labelledby="hero-heading"
    >
      <AnimatedBackground effect="SoftAurora" colors={['#087CEB', '#FF5277']} />
      <div aria-hidden="true" className="pointer-events-none absolute inset-0 z-0 bg-[radial-gradient(60%_60%_at_80%_20%,rgba(22,205,183,0.18),transparent_70%)]" />
      <SouthernCross className="pointer-events-none absolute right-8 top-8 z-0 hidden h-20 w-20 text-white/40 lg:block" />

      <div className="container-wide relative z-10 grid items-center gap-10 py-14 sm:py-20 lg:grid-cols-[minmax(0,1.05fr)_minmax(0,0.95fr)] lg:py-24">
        <div>
          <p className="inline-flex items-center gap-2 rounded-full border border-white/15 bg-white/10 px-4 py-1.5 text-xs font-semibold backdrop-blur">
            <Sparkles className="h-3.5 w-3.5 text-brand-gold" aria-hidden="true" /> Australia's social challenge platform
          </p>
          <h1 id="hero-heading" className="mt-5 font-heading text-4xl font-extrabold leading-[1.05] tracking-tight text-balance sm:text-6xl xl:text-7xl">
            {settings.headline}
          </h1>
          <p className="gradient-text-live mt-4 font-heading text-2xl font-extrabold sm:text-3xl xl:text-4xl">{settings.subheadline}</p>
          <p className="mt-5 max-w-xl text-base text-white/80 sm:text-lg">{settings.description}</p>
          <div className="mt-8 flex flex-wrap items-center gap-3">
            <Magnetic>
              <Link to="/challenges" className="btn-sweep arrow-nudge inline-flex items-center gap-2 rounded-2xl bg-gradient-to-r from-brand-coral to-brand-blue px-7 py-3.5 text-base font-extrabold text-white shadow-xl shadow-brand-coral/30">
                Explore Challenges <ArrowRight className="h-5 w-5" />
              </Link>
            </Magnetic>
            <Link to="/challenges?phase=vote" className="glass inline-flex items-center gap-2 rounded-2xl px-6 py-3.5 text-base font-bold text-white transition hover:bg-white/15">
              <Play className="h-4 w-4" /> Watch &amp; Vote
            </Link>
          </div>
          <Link to="/host-a-challenge" className="arrow-nudge mt-5 inline-flex items-center gap-1.5 text-sm font-semibold text-brand-aqua hover:underline">
            Host Your Own Challenge <ArrowRight className="h-4 w-4" />
          </Link>
        </div>

        {/* Media + floating real challenges. Reserved height: nothing shifts as images load. */}
        <div className="relative mx-auto aspect-[4/3.4] w-full max-w-[620px]">
          <div className="c53-parallax absolute inset-[6%_8%_10%_4%] overflow-hidden rounded-[2rem] border border-white/10 bg-white/5 shadow-2xl" data-depth="6">
            {settings.video && !reduced && !gentle ? (
              <video src={settings.video} poster={media || undefined} autoPlay muted loop playsInline preload="metadata" className="h-full w-full object-cover" aria-label="53 Challenges in action" />
            ) : media ? (
              <img src={media} alt={settings.image ? 'People taking part in a 53 Challenge' : (cards[0]?.theme || 'A current challenge')} decoding="async" className="h-full w-full object-cover" />
            ) : (
              <div className="h-full w-full bg-gradient-to-br from-brand-blue via-brand-coral to-brand-gold opacity-80" />
            )}
            <div className="absolute inset-0 bg-gradient-to-t from-brand-night/60 via-transparent to-transparent" aria-hidden="true" />
          </div>
          {cards[1] && <FloatCard c={cards[1]} depth="18" className="c53-float -left-2 bottom-0 hidden sm:block" style={{ '--r': '-4deg' }} />}
          {cards[2] && <FloatCard c={cards[2]} depth="26" className="c53-float -right-2 top-2 hidden sm:block" style={{ '--r': '3deg', animationDelay: '-3s' }} />}
        </div>
      </div>
    </section>
  );
}
