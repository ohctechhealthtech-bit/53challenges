import { useEffect, useRef, useState } from 'react';
import { useMotion } from '@/components/animations/AnimationProvider';

/**
 * A playful 53-second countdown ring. Purely decorative: it loops, is hidden
 * from screen readers, and is captioned as the video length, so it can never
 * be mistaken for an entry deadline. Static with reduced motion and when off
 * screen.
 */
export default function DecorativeTimer({ size = 150 }) {
  const { reduced } = useMotion();
  const ref = useRef(null);
  const [t, setT] = useState(53);
  const [visible, setVisible] = useState(false);

  useEffect(() => {
    const el = ref.current;
    if (!el || typeof IntersectionObserver === 'undefined') return undefined;
    const io = new IntersectionObserver(([e]) => setVisible(e.isIntersecting));
    io.observe(el);
    return () => io.disconnect();
  }, []);

  useEffect(() => {
    if (reduced || !visible) return undefined;
    const id = setInterval(() => setT((x) => (x <= 0 ? 53 : x - 1)), 1000);
    return () => clearInterval(id);
  }, [reduced, visible]);

  const r = 44;
  const len = 2 * Math.PI * r;
  const shown = reduced ? 53 : t;
  return (
    <figure ref={ref} className="flex flex-col items-center" aria-hidden="true">
      <svg width={size} height={size} viewBox="0 0 100 100" className="-rotate-90 drop-shadow-[0_0_24px_rgba(255,82,119,0.45)]">
        <circle cx="50" cy="50" r={r} fill="none" stroke="rgba(255,255,255,0.12)" strokeWidth="7" />
        <circle
          cx="50" cy="50" r={r} fill="none" stroke="url(#c53-timer-grad)" strokeWidth="7" strokeLinecap="round"
          strokeDasharray={len} strokeDashoffset={len * (1 - shown / 53)}
          style={{ transition: reduced ? 'none' : 'stroke-dashoffset 1s linear' }}
        />
        <defs>
          <linearGradient id="c53-timer-grad" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0%" stopColor="#FFD43B" /><stop offset="50%" stopColor="#FF4F81" /><stop offset="100%" stopColor="#743DE0" />
          </linearGradient>
        </defs>
      </svg>
      <span className="-mt-[96px] mb-[52px] font-heading text-4xl font-extrabold tabular-nums text-white">{shown}</span>
      <figcaption className="text-[11px] font-semibold uppercase tracking-[0.2em] text-white/60">Every video: 53 seconds max</figcaption>
    </figure>
  );
}
