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
  reduced: true, level: 0, speed: 1, opacity: 1, backgrounds: false, pointerFx: false, small: false,
  presetFor: () => ({ key: 'none', background: null, colors: ['#1677C8', '#F5C44E'], intensity: 0 }),
};
