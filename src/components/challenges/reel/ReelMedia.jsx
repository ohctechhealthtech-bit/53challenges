import { useEffect, useRef } from 'react';
import { workKind } from '@/components/challenges/discover/EntryWorkMedia';
import EntryThumb from '@/components/challenges/EntryThumb';
import WrittenEntryCard from '@/components/challenges/discover/WrittenEntryCard';

// An entry's work inside a reel. Only the active reel plays: an inactive
// video is paused, and an inactive embed (Vimeo/YouTube) is not mounted at all
// — its thumbnail shows instead — so scrolling on always stops the previous one.

function withParams(url, params) {
  const u = new URL(url);
  Object.entries(params).forEach(([k, v]) => u.searchParams.set(k, v));
  return u.toString();
}

function autoplayEmbed(url, muted) {
  if (/player\.vimeo\.com/.test(url)) {
    return withParams(url, { autoplay: 1, muted: muted ? 1 : 0, loop: 1, playsinline: 1, title: 0, byline: 0, portrait: 0 });
  }
  if (/youtube\.com\/embed/.test(url)) {
    const id = url.split('/embed/')[1]?.split('?')[0] || '';
    return withParams(url, { autoplay: 1, mute: muted ? 1 : 0, loop: 1, playlist: id, playsinline: 1, rel: 0, modestbranding: 1 });
  }
  return url;
}

export default function ReelMedia({ entry, active, muted }) {
  const { kind, url } = workKind(entry);
  const media = useRef(null);

  // Play when this reel is on screen, pause the moment it is not.
  useEffect(() => {
    const el = media.current;
    if (!el) return;
    if (active) {
      el.muted = kind === 'video' ? muted : false;
      el.play?.().catch(() => { /* autoplay refused; the native controls still work */ });
    } else {
      el.pause?.();
    }
  }, [active, muted, kind]);

  if (kind === 'video') {
    return (
      <video
        ref={media}
        // "#t=0.1" makes browsers show the first frame instead of black while
        // this reel is not the one playing (the fragment is not sent).
        src={url.includes('#') ? url : `${url}#t=0.1`}
        loop
        playsInline
        muted={muted}
        preload={active ? 'auto' : 'metadata'}
        className="h-full w-full bg-black object-contain"
      />
    );
  }

  if (kind === 'embed') {
    return active ? (
      <iframe
        // Remounted when sound is switched on/off, since the player reads it on load.
        key={`${url}:${muted}`}
        src={autoplayEmbed(url, muted)}
        title={entry.title || 'Entry video'}
        className="h-full w-full bg-black"
        allow="autoplay; fullscreen; picture-in-picture; encrypted-media"
        allowFullScreen
      />
    ) : (
      <EntryThumb entry={entry} className="h-full w-full object-cover opacity-80" />
    );
  }

  if (kind === 'image') {
    return <img src={url} alt={entry.title || ''} className="h-full w-full bg-black object-contain" draggable="false" />;
  }

  if (kind === 'audio') {
    return (
      <div className="flex h-full w-full items-center justify-center bg-gradient-to-br from-stone-800 to-black px-8">
        <audio ref={media} src={url} controls loop className="w-full" />
      </div>
    );
  }

  return <WrittenEntryCard entry={entry} className="h-full w-full overflow-auto" />;
}
