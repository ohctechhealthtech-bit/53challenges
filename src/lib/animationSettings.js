/**
 * The admin's animation settings, stored in one SiteSetting row
 * (`animation_settings`, max 255 characters). Everything read back is
 * validated against fixed lists, so a hand-edited or corrupt value can never
 * reach a component as anything but a known option. No code is stored or run.
 */
import { INTENSITY_KEYS, PAGE_KEYS, PRESET_KEYS } from '@/lib/animationPresets';

export const SETTINGS_KEY = 'animation_settings';

export const DEFAULT_SETTINGS = Object.freeze({
  enabled: true,
  intensity: 'balanced', // shown as "Standard"
  speed: 1, // 0.5 – 1.5
  opacity: 1, // 0.3 – 1
  mobile: true, // backgrounds on phones (entrances always respect reduced motion)
  pages: {}, // page group -> preset override
});

const clamp = (n, lo, hi, d) => (Number.isFinite(Number(n)) ? Math.min(hi, Math.max(lo, Number(n))) : d);

/** Any stored value -> a safe settings object. */
export function parseSettings(raw) {
  let v = {};
  try { v = typeof raw === 'string' && raw ? JSON.parse(raw) : (raw && typeof raw === 'object' ? raw : {}); } catch { v = {}; }
  const pages = {};
  if (v.p && typeof v.p === 'object') {
    for (const [k, preset] of Object.entries(v.p)) {
      if (PAGE_KEYS.includes(k) && PRESET_KEYS.includes(preset)) pages[k] = preset;
    }
  }
  return {
    enabled: v.e !== 0,
    intensity: INTENSITY_KEYS.includes(v.i) ? v.i : DEFAULT_SETTINGS.intensity,
    speed: clamp(v.s, 0.5, 1.5, 1),
    opacity: clamp(v.o, 0.3, 1, 1),
    mobile: v.m !== 0,
    pages,
  };
}

/** A settings object -> the compact stored string (always under 255 characters). */
export function serializeSettings(s) {
  const p = {};
  for (const [k, preset] of Object.entries(s.pages || {})) {
    if (PAGE_KEYS.includes(k) && PRESET_KEYS.includes(preset)) p[k] = preset;
  }
  const out = JSON.stringify({
    e: s.enabled ? 1 : 0,
    i: INTENSITY_KEYS.includes(s.intensity) ? s.intensity : DEFAULT_SETTINGS.intensity,
    s: Math.round(clamp(s.speed, 0.5, 1.5, 1) * 100) / 100,
    o: Math.round(clamp(s.opacity, 0.3, 1, 1) * 100) / 100,
    m: s.mobile ? 1 : 0,
    p,
  });
  if (out.length > 255) throw new Error('Too many page overrides to save.');
  return out;
}
