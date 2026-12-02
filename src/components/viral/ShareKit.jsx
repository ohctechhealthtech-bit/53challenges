import { useState } from 'react';
import { Check, Copy, Download, Facebook, Link2, MessageCircle, Send } from 'lucide-react';

/**
 * Share and invite: direct links where the platform offers a web share
 * intent (Facebook, WhatsApp), and for Instagram, TikTok and YouTube Shorts,
 * which have none, the ready-made image and caption to post yourself.
 */
export default function ShareKit({ url, title, caption, hashtags = [], images = {} }) {
  const [copied, setCopied] = useState('');
  const full = typeof window === 'undefined' ? url : new URL(url, window.location.origin).toString();
  const text = `${caption || `We took the 53 Second Challenge: ${title}! Can you beat us?`}\n\n${hashtags.join(' ')}`;
  const invite = `I challenge you to "${title}" on 53 Challenges! ${full}`;

  const copy = async (what, value) => {
    try { await navigator.clipboard.writeText(value); setCopied(what); setTimeout(() => setCopied(''), 1800); } catch { /* no clipboard */ }
  };

  const btn = 'inline-flex items-center gap-2 rounded-xl border border-border bg-card px-4 py-2.5 text-sm font-semibold transition hover:border-primary';
  const promo = images.instagram || images.story || images.share || images.card;

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap gap-2">
        <a className={btn} href={`https://www.facebook.com/sharer/sharer.php?u=${encodeURIComponent(full)}`} target="_blank" rel="noopener noreferrer"><Facebook className="h-4 w-4" /> Facebook</a>
        <a className={btn} href={`https://wa.me/?text=${encodeURIComponent(`${caption || title} ${full}`)}`} target="_blank" rel="noopener noreferrer"><MessageCircle className="h-4 w-4" /> WhatsApp</a>
        <button type="button" className={btn} onClick={() => copy('link', full)}>{copied === 'link' ? <Check className="h-4 w-4" /> : <Link2 className="h-4 w-4" />} {copied === 'link' ? 'Copied' : 'Copy link'}</button>
        {promo && <a className={btn} href={promo} download target="_blank" rel="noopener noreferrer"><Download className="h-4 w-4" /> Download promo image</a>}
      </div>

      <div className="rounded-2xl border border-border bg-card p-4">
        <p className="text-sm font-semibold">Instagram, TikTok or YouTube Shorts</p>
        <p className="mt-1 text-xs text-muted-foreground">These apps don't accept posts from websites. Download the image (or your own video), copy the caption below, and post it from the app.</p>
        <pre className="mt-3 whitespace-pre-wrap rounded-lg bg-muted p-3 text-xs">{text}</pre>
        <button type="button" className="mt-2 inline-flex items-center gap-1.5 text-xs font-semibold text-primary" onClick={() => copy('caption', text)}>
          {copied === 'caption' ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />} {copied === 'caption' ? 'Caption copied' : 'Copy caption and hashtags'}
        </button>
      </div>

      <div className="rounded-2xl border border-primary/40 bg-primary/5 p-4">
        <p className="font-heading font-bold">Challenge your friends</p>
        <p className="mt-1 text-xs text-muted-foreground">Send them the challenge and see who gets the best reaction.</p>
        <div className="mt-3 flex flex-wrap gap-2">
          <a className={btn} href={`https://wa.me/?text=${encodeURIComponent(invite)}`} target="_blank" rel="noopener noreferrer"><Send className="h-4 w-4" /> Invite on WhatsApp</a>
          <a className={btn} href={`sms:?&body=${encodeURIComponent(invite)}`}><MessageCircle className="h-4 w-4" /> Text message</a>
          <button type="button" className={btn} onClick={() => copy('invite', invite)}>{copied === 'invite' ? <Check className="h-4 w-4" /> : <Copy className="h-4 w-4" />} {copied === 'invite' ? 'Copied' : 'Copy invite'}</button>
        </div>
      </div>
    </div>
  );
}
