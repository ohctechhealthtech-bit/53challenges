import { safeExternalUrl } from '@/lib/safeUrl';
// Renders an entry's submitted work: image, video, audio, written text or a link.
import { ExternalLink } from 'lucide-react';
import PausedPlayVideo from '@/components/media/PausedPlayVideo';
import WrittenEntryCard from '@/components/challenges/discover/WrittenEntryCard';

const IMG = /\.(png|jpe?g|gif|webp|avif)(\?|$)/i;
const VID = /\.(mp4|webm|mov|m4v)(\?|$)/i;
const AUD = /\.(mp3|wav|ogg|m4a)(\?|$)/i;

export default function ReelMedia({ entry, framed = false }) {
  const url = entry.work_url || entry.work_link || entry.media_url || entry.external_link || '';
  const mediaType = (entry.media_type || entry.work_type || '').toLowerCase();
  const type = mediaType === 'text' ? 'text'
    : IMG.test(url) || mediaType === 'image' ? 'image'
    : VID.test(url) || mediaType === 'video' ? 'video'
    : AUD.test(url) || mediaType === 'audio' ? 'audio'
    : url ? 'link' : 'text';

  if (type === 'image') {
    return <img src={url} alt={entry.title} className="h-full w-full object-contain" />;
  }
  if (type === 'video') {
    return <PausedPlayVideo src={url} className="h-full w-full" videoClassName="h-full w-full object-contain" />;
  }
  if (type === 'audio') {
    return (
      <div className="flex h-full w-full items-center justify-center p-8">
        <audio src={url} controls className="w-full max-w-md" />
      </div>
    );
  }
  if (type === 'text') {
    // The same paper card the public voting reel shows, so a judge reads a
    // written entry exactly as voters see it. framed: the full-screen reel,
    // where the scoring sheet covers the lower part of the screen.
    return (
      <div className={framed
        ? 'flex h-full w-full items-start justify-center px-3 pb-4 pt-16 sm:px-6'
        : 'flex h-full w-full items-center justify-center p-3'}
      >
        {/* The wrapper scrolls a long piece; the card itself keeps its clipped glows. */}
        <div className={framed ? 'max-h-[55vh] w-full max-w-2xl overflow-y-auto rounded-xl' : 'max-h-full w-full overflow-y-auto rounded-xl'}>
          <WrittenEntryCard entry={entry} className="w-full" />
        </div>
      </div>
    );
  }
  return (
    <a
      href={safeExternalUrl(url)}
      target="_blank"
      rel="noopener noreferrer"
      className="flex h-full w-full items-center justify-center gap-2 text-sm font-semibold text-sky-300 hover:underline"
    >
      <ExternalLink className="h-4 w-4" /> Open submission
    </a>
  );
}