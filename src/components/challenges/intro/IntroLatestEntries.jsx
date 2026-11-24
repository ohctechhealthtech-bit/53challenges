import { Link } from 'react-router-dom';
import { Heart, ArrowRight, Play, FileText, Music } from 'lucide-react';
import { workKind } from '@/components/challenges/discover/EntryWorkMedia';
import EntryThumb from '@/components/challenges/EntryThumb';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';

/**
 * A real preview of the entry's own work: the photo, the video's own
 * thumbnail (Vimeo, YouTube or a file's first frame), or its text.
 *
 * Vimeo player links used to fall through to the written-entry branch, so a
 * video entry showed its URL as text — most entries are re-hosted on Vimeo.
 */
function EntryPreview({ entry }) {
  const { kind } = workKind(entry);

  if (kind === 'image' || kind === 'video' || kind === 'embed') {
    return (
      <>
        <EntryThumb entry={entry} className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105" />
        {kind !== 'image' && (
          <span className="absolute inset-0 grid place-items-center bg-black/20 transition group-hover:bg-black/35">
            <span className="grid h-11 w-11 place-items-center rounded-full bg-white/90 shadow-lg">
              <Play className="ml-0.5 h-5 w-5 fill-stone-900 text-stone-900" />
            </span>
          </span>
        )}
      </>
    );
  }

  if (kind === 'audio') {
    return (
      <div className="grid h-full w-full place-items-center bg-gradient-to-br from-stone-700 to-stone-900">
        <Music className="h-8 w-8 text-white/80" />
      </div>
    );
  }

  const text = entry.work_text || entry.description || '';
  return (
    <div className="h-full w-full overflow-hidden bg-gradient-to-br from-stone-100 to-stone-200 p-4 text-stone-800">
      <FileText className="mb-2 h-4 w-4 text-stone-500" />
      <p className="line-clamp-5 text-xs leading-relaxed">{text || 'Written entry'}</p>
    </div>
  );
}

/** Social proof: the newest entries, each with a preview, linking to the voting reel. */
export default function IntroLatestEntries({ challengeId, entries }) {
  if (!entries.length) return null;
  const voteUrl = `/challenges/${challengeId}/vote`;

  return (
    <div className="rounded-2xl border border-border bg-card p-5 sm:p-6">
      <FadeUp className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 className="font-heading text-xl font-bold">Latest Entries</h2>
          <p className="text-sm text-muted-foreground">Watch what other creators have made, then cast your vote</p>
        </div>
        <Link to={voteUrl} className="btn-sweep arrow-nudge inline-flex items-center gap-1.5 rounded-full bg-primary px-4 py-2 text-sm font-semibold text-primary-foreground hover:opacity-90">
          Watch &amp; vote <ArrowRight className="h-4 w-4" />
        </Link>
      </FadeUp>
      <Stagger className="mt-5 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {entries.map((e, i) => (
          <StaggerItem key={e.id || i}>
          <Link
            to={voteUrl}
            className="group block h-full overflow-hidden rounded-xl border border-border bg-background/40 transition hover:-translate-y-1 hover:border-primary/40 hover:shadow-lg"
          >
            <div className="relative aspect-video overflow-hidden bg-black">
              <EntryPreview entry={e} />
              {i === 0 && <span className="absolute left-2 top-2 rounded-md bg-emerald-500 px-2 py-0.5 text-[10px] font-bold text-white">NEW</span>}
            </div>
            <div className="flex items-center justify-between gap-3 p-3">
              <div className="min-w-0">
                <p className="truncate text-sm font-bold">{e.title || 'Untitled'}</p>
                <p className="truncate text-xs text-muted-foreground">by {e.creator_name || 'Anonymous'}</p>
              </div>
              <span className="flex shrink-0 items-center gap-1 rounded-full bg-secondary px-2 py-1 text-xs font-semibold">
                <Heart className="h-3.5 w-3.5" /> {e.vote_count || e.community_votes || 0}
              </span>
            </div>
          </Link>
          </StaggerItem>
        ))}
      </Stagger>
    </div>
  );
}
