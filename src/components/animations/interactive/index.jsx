/**
 * Pointer and feedback effects. Pointer-driven ones (Magnetic, TiltCard) only
 * run with a fine pointer and motion allowed; on touch or reduced motion they
 * render their children untouched, so clicks and focus are never affected.
 */
import { useEffect, useRef, useState } from 'react';
import { motion, useInView, useMotionValue, useSpring, useTransform } from 'framer-motion';
import { useMotion } from '@/components/animations/AnimationProvider';

/** Pulls its child gently towards the pointer. For primary calls to action. */
export function Magnetic({ children, strength = 0.25, className = 'inline-block' }) {
  const { pointerFx } = useMotion();
  const x = useSpring(0, { stiffness: 250, damping: 18 });
  const y = useSpring(0, { stiffness: 250, damping: 18 });
  if (!pointerFx) return <span className={className}>{children}</span>;
  const move = (e) => {
    const r = e.currentTarget.getBoundingClientRect();
    x.set((e.clientX - (r.left + r.width / 2)) * strength);
    y.set((e.clientY - (r.top + r.height / 2)) * strength);
  };
  const reset = () => { x.set(0); y.set(0); };
  return (
    <motion.span className={className} style={{ x, y }} onPointerMove={move} onPointerLeave={reset}>
      {children}
    </motion.span>
  );
}

/** Subtle 3D tilt for cards, desktop only. */
export function TiltCard({ children, className = '', max = 6 }) {
  const { pointerFx } = useMotion();
  const px = useMotionValue(0.5);
  const py = useMotionValue(0.5);
  const rx = useSpring(useTransform(py, [0, 1], [max, -max]), { stiffness: 200, damping: 20 });
  const ry = useSpring(useTransform(px, [0, 1], [-max, max]), { stiffness: 200, damping: 20 });
  if (!pointerFx) return <div className={className}>{children}</div>;
  return (
    <motion.div
      className={className}
      style={{ rotateX: rx, rotateY: ry, transformPerspective: 900 }}
      onPointerMove={(e) => {
        const r = e.currentTarget.getBoundingClientRect();
        px.set((e.clientX - r.left) / r.width);
        py.set((e.clientY - r.top) / r.height);
      }}
      onPointerLeave={() => { px.set(0.5); py.set(0.5); }}
    >
      {children}
    </motion.div>
  );
}

/** Lift + shadow on hover; pure CSS (class c53-hover-lift) so it costs nothing. */
export function HoverLift({ as: Tag = 'div', className = '', children, ...rest }) {
  return <Tag className={`c53-hover-lift ${className}`} {...rest}>{children}</Tag>;
}

/**
 * Counts up to a real number when it comes into view. The final value is
 * rendered from the start for screen readers and with reduced motion, so the
 * number shown is never wrong.
 */
export function CountUp({ to, duration = 1.4, prefix = '', suffix = '', format = (n) => n.toLocaleString('en-AU'), className }) {
  const { reduced, speed } = useMotion();
  const target = Number(to) || 0;
  const ref = useRef(null);
  const inView = useInView(ref, { once: true, amount: 0.6 });
  const [n, setN] = useState(reduced ? target : 0);

  useEffect(() => {
    if (reduced) { setN(target); return undefined; }
    if (!inView) return undefined;
    let raf;
    const start = performance.now();
    const ms = (duration * 1000) / speed;
    const tick = (t) => {
      const p = Math.min(1, (t - start) / ms);
      setN(Math.round(target * (1 - Math.pow(1 - p, 3))));
      if (p < 1) raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [inView, target, reduced, duration, speed]);

  return (
    <span ref={ref} className={className} aria-label={`${prefix}${format(target)}${suffix}`}>
      <span aria-hidden="true">{prefix}{format(n)}{suffix}</span>
    </span>
  );
}

/** A tick that draws itself: completed steps, successful actions. */
export function DrawCheck({ size = 22, className = 'text-emerald-400', draw = true }) {
  const { reduced } = useMotion();
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" className={className} aria-hidden="true">
      <circle cx="12" cy="12" r="11" stroke="currentColor" strokeOpacity="0.35" strokeWidth="2" />
      <motion.path
        d="M7 12.5l3.2 3.2L17 9"
        stroke="currentColor"
        strokeWidth="2.4"
        strokeLinecap="round"
        strokeLinejoin="round"
        initial={reduced || !draw ? false : { pathLength: 0 }}
        whileInView={{ pathLength: 1 }}
        viewport={{ once: true }}
        transition={{ duration: 0.6, ease: 'easeOut' }}
      />
    </svg>
  );
}
