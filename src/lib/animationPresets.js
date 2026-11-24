/**
 * Animation presets and the page registry: which effects each page uses.
 *
 * Deterministic configuration, no runtime decisions beyond the visitor's own
 * preferences and device (see useMotionPrefs). Admins can override the preset
 * per page group from Admin > Branding > Animation & Visual Effects.
 *
 * 53 Challenges' personality is "energetic": competitive, lively, colourful.
 * Functional pages (sign-in, forms, checkout, dashboards, admin) are not in the
 * registry at all and get no promotional effects.
 */

// Brand palette (from src/index.css): blue primary, gold accent, orange/purple
// used across challenge pages.
export const BRAND = {
  blue: '#1677C8',
  blueLight: '#4FA3E8',
  gold: '#F5C44E',
  orange: '#F97316',
  purple: '#8B5CF6',
  pink: '#EC4899',
  ink: '#0B1020',
};

/** The eight presets. `background` is the default effect for a hero section. */
export const PRESETS = {
  premium: {
    label: 'Premium', background: 'SoftAurora', entrance: 'fadeUp', heading: 'letters', hover: 'lift',
    colors: [BRAND.blue, BRAND.purple], intensity: 0.8,
  },
  cinematic: {
    label: 'Cinematic', background: 'Threads', entrance: 'reveal', heading: 'wordFade', hover: 'zoom',
    colors: [BRAND.gold, BRAND.orange], intensity: 0.7,
  },
  adventure: {
    label: 'Adventure', background: 'Topography', entrance: 'slideIn', heading: 'letters', hover: 'lift',
    colors: [BRAND.blueLight, BRAND.gold], intensity: 0.8,
  },
  creative: {
    label: 'Creative', background: 'SoftAurora', entrance: 'pop', heading: 'bubble', hover: 'tilt',
    colors: [BRAND.pink, BRAND.gold], intensity: 0.9,
  },
  energetic: {
    label: 'Energetic', background: 'WebThreads', entrance: 'fadeUp', heading: 'letters', hover: 'tilt',
    colors: [BRAND.orange, BRAND.purple], intensity: 1,
  },
  corporate: {
    label: 'Corporate', background: 'ShapeGrid', entrance: 'fadeUp', heading: 'wordFade', hover: 'lift',
    colors: [BRAND.blue, BRAND.blueLight], intensity: 0.6,
  },
  minimal: {
    label: 'Minimal', background: null, entrance: 'fadeUp', heading: null, hover: 'lift',
    colors: [BRAND.blue, BRAND.gold], intensity: 0.4,
  },
  none: {
    label: 'None', background: null, entrance: null, heading: null, hover: null,
    colors: [BRAND.blue, BRAND.gold], intensity: 0,
  },
};

export const PRESET_KEYS = Object.keys(PRESETS);
export const BACKGROUNDS = ['SoftAurora', 'WebThreads', 'ShapeGrid', 'Threads', 'Topography'];

/**
 * Page groups and their default preset. Keys are short on purpose: the admin
 * overrides are stored in a 255-character setting.
 */
export const PAGE_GROUPS = {
  home: { label: 'Home', preset: 'energetic' },
  explore: { label: 'Explore & categories', preset: 'energetic' },
  challenge: { label: 'Challenge pages', preset: 'cinematic' },
  fame: { label: 'Hall of Fame & leaderboard', preset: 'premium' },
  host: { label: 'Host a Challenge', preset: 'corporate' },
  partner: { label: 'Sponsors & judges', preset: 'corporate' },
  journey: { label: 'Pathways & ecosystem', preset: 'adventure' },
  story: { label: 'About & how it works', preset: 'cinematic' },
  info: { label: 'Legal & contact', preset: 'minimal' },
};
export const PAGE_KEYS = Object.keys(PAGE_GROUPS);

/** Intensity levels the admin can choose, as a multiplier. */
export const INTENSITY = { off: 0, subtle: 0.55, balanced: 1, immersive: 1.35 };
export const INTENSITY_KEYS = Object.keys(INTENSITY);
