import { useState } from 'react';
import { Check, Share2 } from 'lucide-react';

/** Native share sheet where the device has one, otherwise copies the link. */
export default function ShareButton({ url, title, text, className = '', label = 'Share' }) {
  const [copied, setCopied] = useState(false);
  const share = async (e) => {
    e.preventDefault();
    e.stopPropagation();
    const full = new URL(url, window.location.origin).toString();
    if (navigator.share) {
      try { await navigator.share({ title, text, url: full }); return; } catch { /* cancelled: fall back */ }
    }
    try {
      await navigator.clipboard.writeText(full);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch { /* no clipboard */ }
  };
  return (
    <button type="button" onClick={share} className={className} aria-label={`${label}: ${title}`}>
      {copied ? <Check className="h-4 w-4" /> : <Share2 className="h-4 w-4" />}
      <span>{copied ? 'Link copied' : label}</span>
    </button>
  );
}
