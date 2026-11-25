import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { challengeApi } from '@/lib/challengeApi';
import { Ticker } from '@/components/animations/ambient';
import SmartImg from '@/components/SmartImg';

const isImage = (u) => /\.(jpe?g|png|webp|avif|gif)(\?|$)/i.test(String(u || '')) || /\/files\/mp\/public\//.test(String(u || ''));

/**
 * Infinite photo marquee: real challenge cover photos and approved image
 * entries, slowly scrolling. Pausable (button), pauses off screen, and a
 * still swipeable row for reduced-motion visitors. Hidden with fewer than
 * six photos so it never repeats a handful of images to fill space.
 */
export default function CommunityMarquee({ challenges = [] }) {
  const [photos, setPhotos] = useState([]);
  useEffect(() => {
    let alive = true;
    challengeApi.latestEntries(40).then((d) => {
      const seen = new Set();
      const out = [];
      const add = (src, to, alt) => { if (src && !seen.has(src)) { seen.add(src); out.push({ src, to, alt }); } };
      for (const c of challenges) add(c.cover_image, `/challenges/${c.id}`, c.theme || c.title || 'Challenge');
      for (const e of d?.entries || []) {
        const src = [e.thumbnail_url, e.image_url, e.work_url].find(isImage);
        add(src, `/challenges/${e.challenge_id}/vote?entry=${e.id}`, e.title || 'Community entry');
      }
      if (alive) setPhotos(out.slice(0, 24));
    }).catch(() => {});
    return () => { alive = false; };
  }, [challenges]);

  if (photos.length < 6) return null;
  const items = photos.map((p) => (
    <Link key={p.src} to={p.to} className="block h-40 w-60 overflow-hidden rounded-2xl ring-1 ring-white/10 transition-transform hover:scale-[1.03] sm:h-48 sm:w-72">
      <SmartImg width={300} src={p.src} alt={p.alt} loading="lazy" decoding="async" className="h-full w-full object-cover" />
    </Link>
  ));
  return <Ticker items={items} label="Community photos" staticScroll gap="gap-4 pr-4" speed={70} className="mt-8" />;
}
