import { useEffect, useRef, useState } from 'react';
import { resized } from '@/lib/img';

// A small square thumbnail for an entry, from the entry's own media.
//
// Entries are mostly videos the main site re-hosts on Vimeo, with work_url
// rewritten to https://player.vimeo.com/video/<id>. The banner only knew
// YouTube links and image files, so every Vimeo entry got the same stock
// photo. Vimeo's thumbnail is looked up through its public oEmbed API (once
// per video, cached for the page) — vimeo.com is allowed in connect-src for
// this, and the image itself comes from i.vimeocdn.com under img-src https:.

const FALLBACK =
  'https://images.unsplash.com/photo-1517457373958-b7bdd4587205?auto=format&fit=crop&w=200&q=80';

const vimeoCache = new Map(); // id -> Promise<string|null>

function youtubeId(url) {
  const m = String(url || '').match(/(?:youtu\.be\/|youtube\.com\/(?:watch\?v=|embed\/|shorts\/))([\w-]{11})/);
  return m ? m[1] : '';
}

function vimeoId(url) {
  const m = String(url || '').match(/vimeo\.com\/(?:video\/)?(\d+)/i);
  return m ? m[1] : '';
}

const isImage = (url) => /\.(png|jpe?g|webp|gif|avif)(\?|#|$)/i.test(String(url || ''));
const isVideoFile = (url) => /\.(mp4|webm|mov|m4v)(\?|#|$)/i.test(String(url || ''));

function vimeoThumb(id) {
  if (!vimeoCache.has(id)) {
    vimeoCache.set(id, fetch(`https://vimeo.com/api/oembed.json?url=${encodeURIComponent(`https://vimeo.com/${id}`)}&width=320`)
      .then((r) => (r.ok ? r.json() : null))
      .then((d) => d?.thumbnail_url || null)
      .catch(() => null));
  }
  return vimeoCache.get(id);
}

/** What to show for an entry: an image URL, or a video file to show the first frame of. */
function sourceFor(entry) {
  const urls = [entry?.thumbnail_url, entry?.image_url, entry?.work_url, entry?.media_source, entry?.file_url].filter(Boolean);
  for (const u of urls) if (isImage(u)) return { image: u };
  for (const u of urls) {
    const yt = youtubeId(u);
    if (yt) return { image: `https://img.youtube.com/vi/${yt}/mqdefault.jpg` };
  }
  for (const u of urls) {
    const vm = vimeoId(u);
    if (vm) return { vimeo: vm, video: urls.find(isVideoFile) || '' };
  }
  const file = urls.find(isVideoFile);
  return file ? { video: file } : { image: FALLBACK };
}

export default function EntryThumb({ entry, className = '' }) {
  const src = sourceFor(entry);
  const [vimeoImage, setVimeoImage] = useState(null);
  const [failed, setFailed] = useState(false);
  const [small, setSmall] = useState(true); // try the lighter copy first
  // Video previews (first frame) are only fetched once the card is near the
  // screen, so a page of entries does not start downloading every video.
  const holder = useRef(null);
  const [near, setNear] = useState(false);
  useEffect(() => {
    if (!src.video || near) return undefined;
    const el = holder.current;
    if (!el || typeof IntersectionObserver === 'undefined') { setNear(true); return undefined; }
    const io = new IntersectionObserver(([e]) => { if (e.isIntersecting) { setNear(true); io.disconnect(); } }, { rootMargin: '300px' });
    io.observe(el);
    return () => io.disconnect();
  }, [src.video, near]);

  useEffect(() => {
    let active = true;
    setVimeoImage(null);
    setFailed(false);
    if (src.vimeo) vimeoThumb(src.vimeo).then((u) => { if (active) setVimeoImage(u || ''); });
    return () => { active = false; };
  }, [src.vimeo]);

  const image = src.image || vimeoImage;
  if (image && !failed) {
    return <img src={small ? resized(image, 480) : image} alt="" className={className} loading="lazy" decoding="async" onError={() => (small ? setSmall(false) : setFailed(true))} />;
  }
  // A Vimeo video Vimeo would not describe (private, or not found), or an
  // uploaded file: show the video's first frame.
  if (src.video && !(src.vimeo && vimeoImage === null)) {
    return near
      ? <video src={`${src.video}#t=0.5`} className={className} muted playsInline preload="metadata" aria-hidden="true" />
      : <div ref={holder} className={`${className} bg-black/20`} aria-hidden="true" />;
  }
  if (src.vimeo && vimeoImage === null) {
    return <div className={`${className} animate-pulse bg-white/10`} aria-hidden="true" />;
  }
  return <img src={FALLBACK} alt="" className={className} loading="lazy" />;
}
