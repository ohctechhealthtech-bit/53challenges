/**
 * Admin-editable homepage content, stored as SiteSetting rows (one key per
 * field, each value under 255 characters; see Admin > Branding > Homepage).
 * Everything is read through these helpers so a missing or bad value always
 * falls back to the default.
 */
import { useSiteSettings } from '@/hooks/useSiteSettings';

export const HOME_KEYS = {
  headline: 'home_hero_headline',
  subheadline: 'home_hero_subheadline',
  description: 'home_hero_description',
  image: 'home_hero_image',
  video: 'home_hero_video',
  announcement: 'home_announcement',
  announcementLink: 'home_announcement_link',
  sections: 'home_sections',
};

export const HOME_DEFAULTS = {
  headline: 'Life Is More Fun With A Challenge.',
  subheadline: '53 Seconds. Endless Possibilities.',
  description: 'Challenge your friends, bring your family together, discover extraordinary talent and create unforgettable moments with Australia.',
  image: '',
  video: '',
  announcement: '',
  announcementLink: '',
};

/** Homepage sections, in default order. */
export const HOME_SECTIONS = [
  { key: 'stats', label: 'Live challenge activity' },
  { key: 'adventure', label: 'Choose your adventure' },
  { key: 'featured', label: 'Featured challenges' },
  { key: 'viral', label: '53 Second Viral Challenges' },
  { key: 'categories', label: 'Explore by activity' },
  { key: 'reactions', label: 'Watch real reactions' },
  { key: 'how', label: 'How it works' },
  { key: 'fame', label: 'Hall of Fame' },
  { key: 'partner', label: 'State leaderboard & partners' },
];
const KNOWN = new Set(HOME_SECTIONS.map((s) => s.key));

/** "stats,-adventure,featured" -> [{key, visible}] in that order, unknown keys dropped, missing ones appended. */
export function parseSections(raw) {
  const out = [];
  const seen = new Set();
  for (const part of String(raw || '').split(',')) {
    const t = part.trim();
    const key = t.replace(/^-/, '');
    if (!KNOWN.has(key) || seen.has(key)) continue;
    seen.add(key);
    out.push({ key, visible: !t.startsWith('-') });
  }
  for (const s of HOME_SECTIONS) if (!seen.has(s.key)) out.push({ key: s.key, visible: true });
  return out;
}

export function serializeSections(list) {
  return list.map((s) => (s.visible ? s.key : `-${s.key}`)).join(',');
}

const safeUrl = (u) => (/^https:\/\/[^\s"'<>]+$/i.test(String(u || '').trim()) ? String(u).trim() : '');
const safeLink = (u) => {
  const v = String(u || '').trim();
  return v.startsWith('/') && !v.startsWith('//') ? v : safeUrl(v);
};

export function useHomepageSettings() {
  const { settings } = useSiteSettings();
  const get = (k) => String(settings?.[HOME_KEYS[k]] ?? '').trim();
  return {
    headline: get('headline') || HOME_DEFAULTS.headline,
    subheadline: get('subheadline') || HOME_DEFAULTS.subheadline,
    description: get('description') || HOME_DEFAULTS.description,
    image: safeUrl(get('image')),
    video: safeUrl(get('video')),
    announcement: get('announcement'),
    announcementLink: safeLink(get('announcementLink')),
    sections: parseSections(get('sections')),
  };
}
