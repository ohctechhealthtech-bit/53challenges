import { useEffect, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, Maximize, Play } from 'lucide-react';
import SmartImg from '@/components/SmartImg';
import CoverMedia from '@/components/challenges/CoverMedia';
import { resized } from '@/lib/img';

const embedUrl = (url) => {
  const yt = String(url).match(/(?:youtube\.com\/(?:watch\?v=|shorts\/|embed\/)|youtu\.be\/)([\w-]{6,})/);
  if (yt) return `https://www.youtube-nocookie.com/embed/${yt[1]}?autoplay=1`;
  const vim = String(url).match(/vimeo\.com\/(?:video\/)?(\d+)/);
  if (vim) return `https://player.vimeo.com/video/${vim[1]}?autoplay=1`;
  return null;
};

/**
 * The challenge's media: images and videos in one clean viewer. Nothing is
 * drawn across the picture: the animated border sits outside it, the status
 * label is a small corner chip, controls sit at the edge. Images keep their
 * proportions (no stretching; wide images fill, others are shown whole).
 * Videos never autoplay; they play with controls when pressed.
 *
 * An image item may carry `video`: the challenge's video cover, which plays
 * muted and looping over that image (the image is its poster).
 *
 * items: [{ type: 'image'|'video', src, video?, poster?, alt, label?, captions? }]
 */
export default function MediaPlayer({ items, status, selectRef }) {
  const box = useRef(null);
  const [i, setI] = useState(0);
  const [playing, setPlaying] = useState(false);
  const [fit, setFit] = useState('cover');
  const n = items.length;
  const item = items[Math.min(i, n - 1)];

  useEffect(() => { setPlaying(false); setFit('cover'); }, [i]);
  // Lets the page's "Watch How to Play" button jump straight to the demo video.
  useEffect(() => {
    if (!selectRef) return;
    selectRef.current = (label) => {
      const at = items.findIndex((x) => x.label === label);
      if (at >= 0) { setI(at); setTimeout(() => setPlaying(true), 50); box.current?.scrollIntoView({ behavior: 'smooth', block: 'center' }); }
    };
  }, [items, selectRef]);

  if (!item) return null;
  const go = (d) => setI((x) => (x + d + n) % n);
  const full = () => (box.current?.requestFullscreen || box.current?.webkitRequestFullscreen)?.call(box.current);
  const embed = item.type === 'video' ? embedUrl(item.src) : null;

  return (
    <div>
      <div className="relative rounded-[1.75rem] p-[3px] shadow-[0_30px_70px_-30px_rgba(116,61,224,0.55)]">
      <span aria-hidden="true" className="c53-frame-border absolute inset-0 rounded-[1.75rem]" />
      <div ref={box} className="relative aspect-video overflow-hidden rounded-[calc(1.75rem-3px)] bg-brand-cloud">
        {item.type === 'image' && item.video && (
          <CoverMedia image={item.src} video={item.video} eager loading="eager" alt={item.alt || ''} className="h-full w-full object-cover" />
        )}
        {item.type === 'image' && !item.video && (
          <SmartImg
            width={1280}
            loading="eager"
            src={item.src}
            alt={item.alt || ''}
            decoding="async"
            onLoad={(e) => { const r = e.currentTarget.naturalWidth / e.currentTarget.naturalHeight; setFit(r > 1.6 && r < 1.95 ? 'cover' : 'contain'); }}
            className={`h-full w-full ${fit === 'cover' ? 'object-cover' : 'object-contain'}`}
          />
        )}
        {item.type === 'video' && (playing ? (
          embed
            ? <iframe src={embed} title={item.label || 'Challenge video'} className="h-full w-full" allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowFullScreen />
            : (
              <video src={item.src} poster={item.poster ? resized(item.poster, 1280) : undefined} controls autoPlay playsInline className="h-full w-full bg-black object-contain">
                {item.captions && <track kind="captions" src={item.captions} srcLang="en" label="English" default />}
              </video>
            )
        ) : (
          <button type="button" onClick={() => setPlaying(true)} className="group absolute inset-0 grid place-items-center" aria-label={`Play: ${item.label || 'video'}`}>
            {item.poster ? <SmartImg width={1280} loading="eager" src={item.poster} alt="" className="absolute inset-0 h-full w-full object-cover" /> : <span className="absolute inset-0 bg-gradient-to-br from-brand-blue via-brand-violet to-brand-pink" />}
            <span className="relative grid h-16 w-16 place-items-center rounded-full bg-white text-brand-pink shadow-xl transition-transform group-hover:scale-110"><Play className="ml-1 h-7 w-7" /></span>
          </button>
        ))}

        {status && <span className={`absolute left-3 top-3 rounded-full px-3 py-1 text-xs font-extrabold shadow ${status.cls}`}>{status.text}</span>}
        {item.label && item.type === 'video' && <span className="absolute right-3 top-3 rounded-full bg-white/95 px-3 py-1 text-xs font-bold text-brand-indigo shadow">{item.label}</span>}
        <button type="button" onClick={full} className="absolute bottom-3 right-3 grid h-9 w-9 place-items-center rounded-full bg-white/95 text-brand-indigo shadow" aria-label="View full screen"><Maximize className="h-4 w-4" /></button>
        {n > 1 && (
          <>
            <button type="button" onClick={() => go(-1)} className="absolute left-3 top-1/2 grid h-10 w-10 -translate-y-1/2 place-items-center rounded-full bg-white/95 text-brand-indigo shadow" aria-label="Previous"><ChevronLeft className="h-5 w-5" /></button>
            <button type="button" onClick={() => go(1)} className="absolute right-3 top-1/2 grid h-10 w-10 -translate-y-1/2 place-items-center rounded-full bg-white/95 text-brand-indigo shadow" aria-label="Next"><ChevronRight className="h-5 w-5" /></button>
          </>
        )}
      </div>
      </div>
      {n > 1 && (
        <div className="mt-3 flex gap-2 overflow-x-auto pb-1" role="tablist" aria-label="Challenge media">
          {items.map((x, k) => (
            <button
              key={x.src + k}
              type="button"
              role="tab"
              aria-selected={k === i}
              onClick={() => setI(k)}
              className={`relative h-14 w-20 shrink-0 overflow-hidden rounded-xl ring-2 transition ${k === i ? 'ring-brand-violet' : 'ring-transparent opacity-70 hover:opacity-100'}`}
              aria-label={x.label || x.alt || `Item ${k + 1}`}
            >
              {x.type === 'image' || x.poster ? <SmartImg width={120} src={x.type === 'image' ? x.src : x.poster} alt="" loading="lazy" className="h-full w-full object-cover" /> : <span className="grid h-full place-items-center bg-brand-violet text-white"><Play className="h-4 w-4" /></span>}
              {x.type === 'video' && <span className="absolute inset-0 grid place-items-center bg-black/25 text-white"><Play className="h-4 w-4" /></span>}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
