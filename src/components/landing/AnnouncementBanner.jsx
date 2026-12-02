import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Megaphone, X } from 'lucide-react';

/** Admin announcement above the hero. Dismissible for the visit; text only. */
export default function AnnouncementBanner({ text, link }) {
  const key = `c53-announce:${text}`;
  const [hidden, setHidden] = useState(() => {
    try { return sessionStorage.getItem(key) === '1'; } catch { return false; }
  });
  if (!text || hidden) return null;
  const inner = (
    <span className="inline-flex items-center gap-2">
      <Megaphone className="h-4 w-4 shrink-0" aria-hidden="true" /> {text}
    </span>
  );
  const external = link && /^https:/i.test(link);
  return (
    <div className="relative bg-gradient-to-r from-brand-coral via-brand-blue to-brand-aqua text-sm font-semibold text-white">
      <div className="container-wide flex items-center justify-center py-2 pr-10 text-center">
        {link ? (external
          ? <a href={link} target="_blank" rel="noopener noreferrer" className="underline-offset-4 hover:underline">{inner}</a>
          : <Link to={link} className="underline-offset-4 hover:underline">{inner}</Link>)
          : inner}
      </div>
      <button
        type="button"
        onClick={() => { setHidden(true); try { sessionStorage.setItem(key, '1'); } catch { /* private mode */ } }}
        className="absolute right-2 top-1/2 grid h-7 w-7 -translate-y-1/2 place-items-center rounded-full hover:bg-white/20"
        aria-label="Dismiss announcement"
      >
        <X className="h-4 w-4" />
      </button>
    </div>
  );
}
