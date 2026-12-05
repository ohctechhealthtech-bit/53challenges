import { useState, useEffect } from 'react';
import { base44 } from '@/api/base44Client';

// Default logo — used when no custom logo has been set by an admin. Served
// from this site (public/brand), a 640px copy of the original 9000px file.
export const DEFAULT_LOGO_URL = '/brand/53-challenges-emblem.png';

// The last settings seen, kept in localStorage so every tab and every visit
// knows the admin-set logo at first paint. It used to be sessionStorage, which
// is per tab: each new tab drew the default logo first and swapped to the
// custom one a moment later — "sometimes a different logo, until a reload".
// Settings are public (the same for every visitor), so keeping them across
// sessions exposes nothing.
const KEY = 'site-settings:v1';
function readSeed() {
  try {
    const raw = window.localStorage.getItem(KEY);
    const parsed = raw ? JSON.parse(raw) : null;
    return parsed && typeof parsed.value === 'object' && parsed.value ? parsed.value : null;
  } catch { return null; }
}
function writeSeed(obj) {
  try { window.localStorage.setItem(KEY, JSON.stringify({ value: obj, at: Date.now() })); } catch { /* quota */ }
}

const seed = typeof window !== 'undefined' ? readSeed() : null;
let cachedSettings = seed || {};
// Whether the settings are known yet: from the seed, or once the first fetch
// has answered (or failed). The logo waits for this instead of drawing the
// default and then swapping.
let known = !!seed;

let listeners = new Set();
let initialized = false;

async function fetchSettings() {
  try {
    const items = await base44.entities.SiteSetting.list();
    const obj = {};
    for (const it of items) obj[it.key] = it.value;
    cachedSettings = obj;
    writeSeed(obj);
  } catch {
    // Keep the last settings seen: a failed request is no reason to swap the
    // site's logo and theme back to the defaults.
  }
  known = true;
  listeners.forEach((fn) => fn(cachedSettings));
}

/**
 * Returns the current site settings (key → value map). All components
 * sharing this hook see the same cached data; `refreshSiteSettings()`
 * re-fetches and broadcasts to every listener (used by the admin
 * branding panel after a save).
 */
export function useSiteSettings() {
  const [settings, setSettings] = useState(cachedSettings);
  const [isKnown, setKnown] = useState(known);

  useEffect(() => {
    const listener = (next) => { setSettings(next); setKnown(true); };
    listeners.add(listener);
    if (!initialized) {
      initialized = true;
      fetchSettings();
    }
    return () => { listeners.delete(listener); };
  }, []);

  return { settings, known: isKnown };
}

/** Re-fetch settings from the database and broadcast to all listeners. */
export function refreshSiteSettings() {
  return fetchSettings();
}