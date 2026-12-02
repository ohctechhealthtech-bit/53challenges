/**
 * Ambient decoration: light blooms, the Southern Cross, travelling dots,
 * scroll progress, a pausable ticker and image parallax. All decorative
 * pieces are aria-hidden and ignore the pointer; all stop with reduced motion.
 */
import { useEffect, useRef, useState } from 'react';
import { motion, useScroll, useSpring, useTransform } from 'framer-motion';
import { Pause, Play } from 'lucide-react';
import { useMotion } from '@/components/animations/AnimationProvider';

/** Soft, slowly drifting light blooms behind a hero. */
export function HeroFlare({ colors = ['#F97316', '#8B5CF6'], className = '' }) {
  const { reduced } = useMotion();
  return (
    <div aria-hidden="true" className={`pointer-events-none absolute inset-0 z-0 overflow-hidden ${className}`}>
      {colors.map((c, i) => (
        <span
          key={c + i}
          className={`absolute h-[42vmax] w-[42vmax] rounded-full opacity-25 blur-3xl ${reduced ? '' : 'c53-drift'}`}
          style={{
            background: `radial-gradient(circle, ${c}, transparent 65%)`,
            left: i % 2 ? '55%' : '-10%',
            top: i % 2 ? '35%' : '-20%',
            animationDelay: `${i * -6}s`,
          }}
        />
      ))}
    </div>
  );
}

/** The Southern Cross, gently twinkling. Australian challenges only. */
export function SouthernCross({ className = 'absolute right-6 top-6 h-24 w-24 text-white/70' }) {
  const { reduced } = useMotion();
  const stars = [[50, 8, 4], [52, 92, 4.5], [14, 46, 3.5], [82, 38, 3.5], [64, 62, 2.2]];
  return (
    <svg viewBox="0 0 100 100" aria-hidden="true" className={`pointer-events-none ${className}`}>
      {stars.map(([x, y, r], i) => (
        <circle key={i} cx={x} cy={y} r={r} fill="currentColor" className={reduced ? '' : 'c53-twinkle'} style={{ animationDelay: `${i * 0.7}s` }} />
      ))}
    </svg>
  );
}

/** A dot that travels along a line: journeys, step-by-step sections. */
export function TravelDot({ className = '', color = '#F5C44E', duration = 4 }) {
  const { reduced, speed } = useMotion();
  return (
    <div aria-hidden="true" className={`pointer-events-none relative h-0.5 w-full overflow-hidden rounded-full bg-white/10 ${className}`}>
      {!reduced && (
        <span
          className="c53-travel absolute top-1/2 h-2 w-2 -translate-y-1/2 rounded-full"
          style={{ background: color, boxShadow: `0 0 12px ${color}`, animationDuration: `${duration / speed}s` }}
        />
      )}
    </div>
  );
}

/** Thin reading-progress bar at the top of long pages. */
export function ScrollProgress({ color = 'linear-gradient(90deg,#1677C8,#F5C44E)' }) {
  const { scrollYProgress } = useScroll();
  const scaleX = useSpring(scrollYProgress, { stiffness: 140, damping: 24, restDelta: 0.001 });
  return (
    <motion.div
      aria-hidden="true"
      className="pointer-events-none fixed inset-x-0 top-0 z-[60] h-1 origin-left"
      style={{ scaleX, background: color }}
    />
  );
}

/**
 * A scrolling marquee with a pause button (WCAG 2.2.2: moving content over
 * five seconds must be pausable). It also pauses off screen and with reduced
 * motion, where it shows as a static, wrapping row.
 */
export function Ticker({ items = [], className = '', speed: base = 40, label = 'Scrolling content', staticScroll = false, gap = 'gap-10 pr-10' }) {
  const { reduced: off, gentle, speed } = useMotion();
  const reduced = off || gentle;
  const ref = useRef(null);
  const [visible, setVisible] = useState(true);
  const [paused, setPaused] = useState(false);
  useEffect(() => {
    const el = ref.current;
    if (!el || typeof IntersectionObserver === 'undefined') return undefined;
    const io = new IntersectionObserver(([e]) => setVisible(e.isIntersecting));
    io.observe(el);
    return () => io.disconnect();
  }, []);
  if (!items.length) return null;
  if (reduced) {
    // Still: a swipeable row (photos) or a wrapping line (text).
    return staticScroll
      ? <div className={`flex gap-4 overflow-x-auto pb-2 ${className}`} aria-label={label}>{items.map((t, i) => <span key={i} className="shrink-0">{t}</span>)}</div>
      : <div className={`flex flex-wrap justify-center gap-x-8 gap-y-2 ${className}`}>{items.map((t, i) => <span key={i}>{t}</span>)}</div>;
  }
  const running = visible && !paused;
  return (
    <div ref={ref} className={`group relative flex items-center overflow-hidden ${className}`} aria-label={label}>
      <div
        className={`c53-marquee flex shrink-0 whitespace-nowrap ${gap}`}
        style={{ animationDuration: `${base / speed}s`, animationPlayState: running ? 'running' : 'paused' }}
      >
        {[...items, ...items].map((t, i) => <span key={i} aria-hidden={i >= items.length || undefined}>{t}</span>)}
      </div>
      <button
        type="button"
        onClick={() => setPaused((p) => !p)}
        aria-label={paused ? `Play: ${label}` : `Pause: ${label}`}
        className="absolute right-1 grid h-7 w-7 place-items-center rounded-full bg-black/40 text-white opacity-60 backdrop-blur transition hover:opacity-100 focus-visible:opacity-100"
      >
        {paused ? <Play className="h-3.5 w-3.5" /> : <Pause className="h-3.5 w-3.5" />}
      </button>
    </div>
  );
}

/** A background image that moves a little slower than the page. */
export function ParallaxBanner({ src, className = '', children, strength = 60, imgClassName = 'object-cover' }) {
  const { reduced: off, gentle } = useMotion();
  const reduced = off || gentle;
  const ref = useRef(null);
  const { scrollYProgress } = useScroll({ target: ref, offset: ['start end', 'end start'] });
  const y = useTransform(scrollYProgress, [0, 1], [-strength, strength]);
  return (
    <div ref={ref} className={`relative overflow-hidden ${className}`}>
      {src && (
        <motion.img
          src={src}
          alt=""
          aria-hidden="true"
          className={`absolute inset-x-0 -top-[10%] h-[120%] w-full ${imgClassName}`}
          style={reduced ? undefined : { y }}
        />
      )}
      <div className="relative">{children}</div>
    </div>
  );
}
