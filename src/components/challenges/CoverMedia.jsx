import { useEffect, useRef, useState } from 'react';
import SmartImg from '@/components/SmartImg';

/** A challenge's video cover, if it has one we are willing to play. */
export function coverVideoOf(challenge) {
  const v = typeof challenge?.cover_video === 'string' ? challenge.cover_video.trim() : '';
  if (!v) return '';
  if (v.startsWith('/') && !v.startsWith('//')) return v;
  return /^https:\/\//i.test(v) ? v : '';
}

// Visitors who asked to save data get the poster only.
const saveData = () => typeof navigator !== 'undefined' && navigator.connection?.saveData === true;

/**
 * A challenge cover for banners and cards: the poster image straight away
 * and, when the challenge has a video cover, a muted looping video on top
 * that only starts downloading once it is on (or near) the screen. The
 * poster stays visible until the video can actually play, so nothing ever
 * flashes empty while it loads.
 *
 * `className` styles both layers (e.g. "h-full w-full object-cover opacity-70").
 */
export default function CoverMedia({
  image, video, width = 1280, loading = 'lazy', className = '', alt = '', eager = false,
}) {
  const ref = useRef(null);
  const [near, setNear] = useState(eager);
  const [playing, setPlaying] = useState(false);
  const useVideo = !!video && !saveData();

  useEffect(() => { setPlaying(false); }, [video]);

  useEffect(() => {
    if (!useVideo || near) return undefined;
    const el = ref.current;
    if (!el || typeof IntersectionObserver === 'undefined') { setNear(true); return undefined; }
    const io = new IntersectionObserver((entries) => {
      if (entries.some((e) => e.isIntersecting)) { setNear(true); io.disconnect(); }
    }, { rootMargin: '200px' });
    io.observe(el);
    return () => io.disconnect();
  }, [useVideo, near]);

  // Pause off-screen so a page with many covers is not decoding them all.
  useEffect(() => {
    const el = ref.current;
    if (!useVideo || !near || !el || typeof IntersectionObserver === 'undefined') return undefined;
    const io = new IntersectionObserver(([e]) => {
      if (e.isIntersecting) el.play?.().catch(() => {});
      else el.pause?.();
    });
    io.observe(el);
    return () => io.disconnect();
  }, [useVideo, near]);

  if (!useVideo) {
    return image ? <SmartImg width={width} loading={loading} src={image} alt={alt} className={className} /> : null;
  }

  return (
    <>
      {image && (
        <SmartImg
          width={width}
          loading={loading}
          src={image}
          alt={alt}
          className={`${className} transition-opacity duration-500`}
          style={playing ? { opacity: 0 } : undefined}
        />
      )}
      <video
        ref={ref}
        src={near ? video : undefined}
        muted
        loop
        autoPlay
        playsInline
        preload={near ? 'auto' : 'none'}
        aria-hidden="true"
        onPlaying={() => setPlaying(true)}
        className={`${className} ${image ? 'absolute inset-0' : ''} transition-opacity duration-500`}
        style={playing || !image ? undefined : { opacity: 0 }}
      />
    </>
  );
}
