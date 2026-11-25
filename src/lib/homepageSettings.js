/**
 * Admin-editable homepage content, stored as SiteSetting rows (one key per
 * field, each value under 255 characters; see Admin > Branding > Homepage).
 * Everything is read through these helpers so a missing or bad value always
 * falls back to the default.
 */
import { useSiteSettings } from '@/hooks/useSiteSettings';

export const HOME_KEYS = {
  label: 'home_hero_label',
  sentence: 'home_hero_sentence',
  phrases: 'home_hero_phrases',
  image: 'home_hero_image', // poster / fallback image
  video: 'home_hero_video', // desktop video
  videoMobile: 'home_hero_video_mobile',
  captions: 'home_hero_captions', // WebVTT captions for spoken content
  challengeVideo: 'home_hero_challenge_video', // a challenge id whose own video plays
  autoplay: 'home_hero_autoplay', // '0' = off
  loop: 'home_hero_loop', // '0' = off
  cards: 'home_hero_cards', // up to 3 challenge ids for the floating cards
  effects: 'home_hero_effects', // '0' = decorative effects off
  announcement: 'home_announcement',
  announcementLink: 'home_announcement_link',
  sections: 'home_sections',
};

export const HOME_DEFAULTS = {
  label: "Australia, Let's Play!",
  sentence: 'Big laughs. Real challenges. Amazing rewards.',
  phrases: ['Challenge Your Friends', 'Show Your Talent', 'Make Memories', 'Have a Laugh', 'Play Together', 'Win Exciting Prizes'],
  image: '',
  video: '',
  announcement: '',
  announcementLink: '',
};

/** Homepage sections, in default order. */
export const HOME_SECTIONS = [
  { key: 'featured', label: "Trending: What's Everyone Playing?" },
  { key: 'viral', label: '53 Second Viral Challenges' },
  { key: 'categories', label: 'Explore by activity' },
  { key: 'reactions', label: 'Watch. Laugh. React. Vote.' },
  { key: 'rewards', label: 'Rewards and achievements' },
  { key: 'fame', label: 'Hall of Fame' },
  { key: 'how', label: 'How it works' },
  { key: 'host', label: 'Host or sponsor a challenge' },
  { key: 'adventure', label: 'Choose your adventure (cards)', hidden: true },
  { key: 'partner', label: 'State leaderboard & partners', hidden: true },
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
  for (const s of HOME_SECTIONS) if (!seen.has(s.key)) out.push({ key: s.key, visible: !s.hidden });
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

const ids = (v) => String(v || '').split(',').map((x) => x.trim()).filter((x) => /^[A-Za-z0-9_-]{1,64}$/.test(x)).slice(0, 3);

/** Reads raw settings (also used by the admin preview with unsaved values). */
export function resolveHomepage(raw = {}) {
  const get = (k) => String(raw?.[HOME_KEYS[k]] ?? '').trim();
  const phrases = get('phrases').split('|').map((p) => p.trim()).filter(Boolean).slice(0, 8);
  return {
    label: get('label').slice(0, 60) || HOME_DEFAULTS.label,
    sentence: get('sentence').slice(0, 90) || HOME_DEFAULTS.sentence,
    phrases: phrases.length ? phrases : HOME_DEFAULTS.phrases,
    image: safeUrl(get('image')),
    video: safeUrl(get('video')),
    videoMobile: safeUrl(get('videoMobile')),
    captions: safeUrl(get('captions')),
    challengeVideo: ids(get('challengeVideo'))[0] || '',
    autoplay: get('autoplay') !== '0',
    loop: get('loop') !== '0',
    cards: ids(get('cards')),
    effects: get('effects') !== '0',
    announcement: get('announcement'),
    announcementLink: safeLink(get('announcementLink')),
    sections: parseSections(get('sections')),
  };
}

export function useHomepageSettings() {
  const { settings } = useSiteSettings();
  return resolveHomepage(settings);
}
