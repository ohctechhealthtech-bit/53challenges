import { useEffect, useState } from 'react';
import { useParams, Link } from 'react-router-dom';
import { Loader2 } from 'lucide-react';
import { readinessApi, money } from '@/lib/readinessApi';

const fmt = (iso) => (iso ? new Date(iso).toLocaleDateString('en-AU', { day: 'numeric', month: 'long', year: 'numeric' }) : '');

/**
 * The public pre-competition preview (Coming Soon / EOI / Registration
 * Open). The server returns only information a person approved: prizes only
 * once their funding is verified, judges only once they have accepted.
 */
export default function ChallengePreview() {
  const { id } = useParams();
  const [p, setP] = useState(null);
  const [missing, setMissing] = useState(false);
  useEffect(() => {
    readinessApi.publicPreview(id).then(setP).catch(() => setMissing(true));
  }, [id]);
  if (missing) {
    return (
      <div className="mx-auto max-w-xl px-4 py-20 text-center">
        <h1 className="font-heading text-2xl font-bold">Nothing to preview yet</h1>
        <p className="mt-2 text-muted-foreground">This challenge has not been announced. <Link className="font-semibold text-primary" to="/challenges">Browse open challenges</Link>.</p>
      </div>
    );
  }
  if (!p) return <div className="flex justify-center py-24"><Loader2 className="h-6 w-6 animate-spin" /></div>;
  return (
    <div className="mx-auto max-w-4xl px-4 py-10">
      <div className="overflow-hidden rounded-2xl border border-border bg-card">
        {p.cover_video ? (
          <video src={p.cover_video} poster={p.cover_image || undefined} className="aspect-video w-full object-cover" autoPlay muted loop playsInline />
        ) : p.cover_image ? (
          <img src={p.cover_image} alt="" className="aspect-video w-full object-cover" />
        ) : null}
        <div className="p-6 sm:p-8">
          <span className="inline-block rounded-full bg-amber-500/15 px-3 py-1 text-xs font-bold uppercase tracking-wide text-amber-700">{p.stage_label}</span>
          <h1 className="mt-3 font-heading text-3xl font-extrabold sm:text-4xl">{p.headline}</h1>
          {p.blurb && <p className="mt-3 text-lg text-muted-foreground">{p.blurb}</p>}
          <dl className="mt-6 grid gap-3 sm:grid-cols-3">
            {p.opens && <div><dt className="text-xs font-bold uppercase text-muted-foreground">Entries open</dt><dd className="font-semibold">{fmt(p.opens)}</dd></div>}
            {p.closes && <div><dt className="text-xs font-bold uppercase text-muted-foreground">Entries close</dt><dd className="font-semibold">{fmt(p.closes)}</dd></div>}
            {(p.divisions || []).length > 0 && <div><dt className="text-xs font-bold uppercase text-muted-foreground">Who can enter</dt><dd className="font-semibold capitalize">{p.divisions.join(', ')}</dd></div>}
          </dl>
          {(p.prizes || []).length > 0 && (
            <div className="mt-6">
              <h2 className="font-heading text-lg font-bold">Prizes</h2>
              <ul className="mt-1 list-disc pl-5">{p.prizes.map((x) => <li key={x.label}>{x.label}{x.amount_cents ? ` — ${money(x.amount_cents)}` : ''}</li>)}</ul>
            </div>
          )}
          {(p.judges || []).length > 0 && (
            <div className="mt-6"><h2 className="font-heading text-lg font-bold">Judges</h2><p>{p.judges.join(', ')}</p></div>
          )}
          <p className="mt-8 text-xs text-muted-foreground">Details may change before entries open. Full terms are published when registration opens.</p>
        </div>
      </div>
    </div>
  );
}
