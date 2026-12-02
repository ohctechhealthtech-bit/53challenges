import { appParams } from '@/lib/app-params';

/**
 * A lighter copy of an image for the size it is shown at.
 *
 * Covers are uploaded at 1920px but cards show them at ~320px. Images on
 * the site's media storage go through the server's imageResize (fixed
 * widths, progressive JPEG, cached for 30 days); Unsplash images get their
 * own w/q parameters. Anything else is returned unchanged. Pair it with
 * <SmartImg>, which falls back to the original if the small copy fails.
 */
// Base44's old file store, and this site's own uploads (Phase 7).
const STORAGE = /^https:\/\/(([a-z0-9-]+\.)*(base44\.app|base44\.com)\/|([a-z0-9-]+\.)*53challenges\.com\/api\/apps\/[^/]+\/functions\/files\/)/i;
const WIDTHS = [320, 480, 640, 960, 1280, 1920];
const snap = (w) => WIDTHS.find((s) => w <= s) || 1920;

export function resized(url, width = 640) {
  const u = String(url || '');
  if (!u) return u;
  const w = snap(Math.round(width * Math.min(2, (typeof window !== 'undefined' && window.devicePixelRatio) || 1)));
  if (/^https:\/\/images\.unsplash\.com\//i.test(u)) {
    try {
      const x = new URL(u);
      x.searchParams.set('w', String(w));
      x.searchParams.set('q', '70');
      x.searchParams.set('auto', 'format');
      x.searchParams.set('fit', 'crop');
      return x.toString();
    } catch { return u; }
  }
  if (STORAGE.test(u) && !/\.(gif|svg)(\?|$)/i.test(u) && /\.(jpe?g|png|webp)(\?|$)/i.test(u)) {
    const app = appParams?.appId || '';
    return `/api/apps/${app}/functions/imageResize?w=${w}&src=${encodeURIComponent(u)}`;
  }
  return u;
}
