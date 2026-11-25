/**
 * What the visitor's browser and the admin allow, in one place. Every
 * animation component asks this before animating.
 *
 *  - admin switch / intensity Off -> no animation at all; content shown at once
 *  - OS "reduce motion"          -> the GENTLE tier: effects that do not move
 *                                    things across the screen stay (fades,
 *                                    colour-shifting text, card spotlight and
 *                                    borders, the slow aurora); parallax,
 *                                    floating, tilt, magnetic pull, marquees
 *                                    and confetti are off. (Framer Motion's
 *                                    reducedMotion="user" drops transforms
 *                                    and keeps opacity, which is exactly this.)
 *  - low-power device / Save-Data -> no WebGL backgrounds (gradient instead)
 *  - touch / coarse pointer       -> no tilt or magnetic effects
 *  - phones                       -> backgrounds only if the admin allows it,
 *                                    at reduced quality
 */
import { useEffect, useMemo, useState } from 'react';
import { useSiteSettings } from '@/hooks/useSiteSettings';
import { INTENSITY, PAGE_GROUPS, PRESETS } from '@/lib/animationPresets';
import { SETTINGS_KEY, parseSettings } from '@/lib/animationSettings';

function media(query) {
  return typeof window !== 'undefined' && window.matchMedia ? window.matchMedia(query) : null;
}

function useMedia(query) {
  const [match, setMatch] = useState(() => !!media(query)?.matches);
  useEffect(() => {
    const m = media(query);
    if (!m) return undefined;
    const on = () => setMatch(m.matches);
    on();
    m.addEventListener?.('change', on);
    return () => m.removeEventListener?.('change', on);
  }, [query]);
  return match;
}

let webgl2;
export function supportsWebGL2() {
  if (webgl2 !== undefined) return webgl2;
  try {
    const c = document.createElement('canvas');
    webgl2 = !!c.getContext('webgl2');
  } catch { webgl2 = false; }
  return webgl2;
}

function lowPowerDevice() {
  if (typeof navigator === 'undefined') return false;
  const mem = navigator.deviceMemory;
  const cores = navigator.hardwareConcurrency;
  const saveData = navigator.connection?.saveData;
  return !!saveData || (mem && mem <= 2) || (cores && cores <= 2);
}

export function useMotionPrefs() {
  const { settings } = useSiteSettings();
  const osReduced = useMedia('(prefers-reduced-motion: reduce)');
  const coarse = useMedia('(pointer: coarse)');
  const small = useMedia('(max-width: 767px)');
  const admin = useMemo(() => parseSettings(settings?.[SETTINGS_KEY]), [settings]);

  return useMemo(() => {
    const level = admin.enabled ? INTENSITY[admin.intensity] ?? 1 : 0;
    const reduced = level === 0;
    const gentle = !reduced && osReduced;
    const backgrounds = !reduced && supportsWebGL2() && !lowPowerDevice() && (!small || admin.mobile);
    return {
      reduced,
      gentle,
      level,
      speed: admin.speed,
      opacity: admin.opacity,
      backgrounds,
      pointerFx: !reduced && !gentle && !coarse,
      small,
      /** Effective preset for a page group (admin override, else the default). */
      presetFor(page) {
        const key = admin.pages[page] || PAGE_GROUPS[page]?.preset || 'minimal';
        return { key, ...PRESETS[key] };
      },
    };
  }, [admin, osReduced, coarse, small]);
}
