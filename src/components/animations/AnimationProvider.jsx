import { createContext, useContext, useEffect } from 'react';
import { MotionConfig } from 'framer-motion';
import { useMotionPrefs } from '@/lib/useMotionPrefs';

const Ctx = createContext(null);

/**
 * Works out the motion preferences once for the whole app (see
 * useMotionPrefs) and makes Framer Motion follow them: reduced motion from the
 * OS, or animations switched off by an admin, turn movement off everywhere.
 */
export default function AnimationProvider({ children }) {
  const prefs = useMotionPrefs();
  // CSS-only effects (sweeps, shimmer, marquees) read this class.
  useEffect(() => {
    document.documentElement.classList.toggle('c53-motion-off', prefs.reduced);
  }, [prefs.reduced]);

  // Cards (.card-lift, .c53-hover-lift) glow where the pointer is. One
  // passive listener for the whole site, at most one style write per frame,
  // desktop pointers only.
  useEffect(() => {
    if (!prefs.pointerFx) return undefined;
    let frame = 0;
    let last;
    const onMove = (e) => {
      last = e;
      if (frame) return;
      frame = requestAnimationFrame(() => {
        frame = 0;
        const card = last.target?.closest?.('.card-lift, .c53-hover-lift');
        if (!card) return;
        const r = card.getBoundingClientRect();
        card.style.setProperty('--mx', `${last.clientX - r.left}px`);
        card.style.setProperty('--my', `${last.clientY - r.top}px`);
      });
    };
    document.addEventListener('pointermove', onMove, { passive: true });
    return () => { document.removeEventListener('pointermove', onMove); cancelAnimationFrame(frame); };
  }, [prefs.pointerFx]);

  return (
    <Ctx.Provider value={prefs}>
      <MotionConfig reducedMotion={prefs.reduced ? 'always' : 'user'}>{children}</MotionConfig>
    </Ctx.Provider>
  );
}

/**
 * Overrides some preferences for a subtree. Used by the admin panel's live
 * preview to show unsaved settings without changing the rest of the site.
 */
export function MotionOverride({ value, children }) {
  const base = useContext(Ctx) || FALLBACK;
  return <Ctx.Provider value={{ ...base, ...value }}>{children}</Ctx.Provider>;
}

/** The current motion preferences. Safe outside the provider (falls back to reduced). */
export function useMotion() {
  return useContext(Ctx) || FALLBACK;
}

const FALLBACK = {
  reduced: true, gentle: false, level: 0, speed: 1, opacity: 1, backgrounds: false, pointerFx: false, small: false,
  presetFor: () => ({ key: 'none', background: null, colors: ['#1677C8', '#F5C44E'], intensity: 0 }),
};
