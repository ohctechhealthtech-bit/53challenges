import { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowRight, Award, CheckCircle2, Clock, ShieldCheck, Upload, Users, Video, Camera, Share2, Search } from 'lucide-react';
import { viralApi } from '@/lib/viralApi';
import { challengeApi } from '@/lib/challengeApi';
import { formatDate } from '@/lib/viralFormat';
import { withLive, useViralChallenges } from '@/components/viral/useViralChallenges';
import EntryThumb from '@/components/challenges/EntryThumb';
import ShareKit from '@/components/viral/ShareKit';
import ViralCard from '@/components/viral/ViralCard';
import { FadeUp, Stagger, StaggerItem, WordFade } from '@/components/animations/entrance';
import { DrawCheck, Magnetic } from '@/components/animations/interactive';
import { HeroFlare } from '@/components/animations/ambient';
import SmartImg from '@/components/SmartImg';

const JOURNEY = [
  { icon: Search, label: 'Discover' },
  { icon: CheckCircle2, label: 'Join' },
  { icon: Camera, label: 'Record' },
  { icon: Upload, label: 'Upload' },
  { icon: Share2, label: 'Share' },
];

const MODE_LABEL = {
  public: 'Winners are chosen by public vote.',
  judges: 'Winners are chosen by a judging panel.',
  hybrid: 'Winners are chosen by a judging panel together with public votes.',
  peoples_choice: "People's Choice: the most-voted entry wins.",
};

function isApproved(e) {
  return String(e.moderation_state || e.status || '').toLowerCase() === 'approved';
}

function Section({ title, children, id }) {
  return (
    <section id={id} className="mx-auto max-w-5xl px-4 py-10 sm:px-6">
      <FadeUp as="h2" className="font-heading text-2xl font-extrabold sm:text-3xl">{title}</FadeUp>
      <div className="mt-5">{children}</div>
    </section>
  );
}

function VideoEmbed({ url }) {
  const yt = url.match(/(?:youtube\.com\/(?:watch\?v=|shorts\/)|youtu\.be\/)([\w-]{6,})/);
  const vimeo = url.match(/vimeo\.com\/(\d+)/);
  const src = yt ? `https://www.youtube-nocookie.com/embed/${yt[1]}` : vimeo ? `https://player.vimeo.com/video/${vimeo[1]}` : null;
  if (src) {
    return <iframe src={src} title="Example video" className="aspect-video w-full rounded-2xl" loading="lazy" allow="encrypted-media; picture-in-picture" allowFullScreen />;
  }
  return <video src={url} controls preload="metadata" playsInline className="aspect-video w-full rounded-2xl bg-black" />;
}

/** /53-seconds/:slug — one 53 Second Viral challenge. */
export default function ViralChallenge() {
  const { slug } = useParams();
  const [item, setItem] = useState(null);
  const [state, setState] = useState('loading');
  const [entries, setEntries] = useState([]);
  const { items: all } = useViralChallenges();

  useEffect(() => {
    let alive = true;
    setState('loading');
    (async () => {
      try {
        const v = await viralApi.get({ slug });
        let live = null;
        if (v.upstream_challenge_id) {
          const { challenges } = await challengeApi.listChallenges({ status: 'active', limit: 200 }).catch(() => ({ challenges: [] }));
          live = (challenges || []).find((c) => c.id === v.upstream_challenge_id) || null;
        }
        if (!alive) return;
        setItem(withLive(v, live));
        setState('ready');
        document.title = `${v.title} · 53 Second Viral Challenges`;
        if (live) {
          const list = await challengeApi.listEntries(v.upstream_challenge_id, { sort: 'popular' }).catch(() => []);
          if (alive) setEntries(list.filter(isApproved).slice(0, 12));
        }
      } catch {
        if (alive) setState('missing');
      }
    })();
    return () => { alive = false; };
  }, [slug]);

  const related = useMemo(() => all.filter((x) => x.slug !== slug).slice(0, 3), [all, slug]);

  if (state === 'loading') {
    return <div className="mx-auto max-w-5xl animate-pulse px-4 py-16"><div className="aspect-video rounded-3xl bg-muted" /><div className="mt-6 h-10 w-2/3 rounded bg-muted" /></div>;
  }
  if (state === 'missing' || !item) {
    return (
      <div className="mx-auto max-w-xl px-4 py-24 text-center">
        <h1 className="font-heading text-3xl font-extrabold">Challenge not found</h1>
        <p className="mt-2 text-muted-foreground">It may not be published yet.</p>
        <Link to="/challenges#53-seconds" className="mt-6 inline-flex rounded-xl bg-primary px-5 py-2.5 font-bold text-primary-foreground">See all 53 Second Challenges</Link>
      </div>
    );
  }

  const c = item.content || {};
  const up = item.upstream_challenge_id;
  const canJoin = !!item.live && item.phase === 'submit';
  const fee = Number(c.entry_fee) || 0;
  const pageUrl = `/53-seconds/${item.slug}`;

  const JoinButton = ({ big = false }) => (canJoin ? (
    <Magnetic>
      <Link to={`/challenges/${up}/submit`} className={`btn-sweep arrow-nudge inline-flex items-center gap-2 rounded-2xl bg-primary font-extrabold text-primary-foreground shadow-lg ${big ? 'px-8 py-4 text-lg' : 'px-6 py-3'}`}>
        Join Challenge <ArrowRight className="h-5 w-5" />
      </Link>
    </Magnetic>
  ) : (
    <span className={`inline-flex items-center rounded-2xl bg-white/15 font-bold backdrop-blur ${big ? 'px-8 py-4 text-lg' : 'px-6 py-3'}`}>
      {item.phase === 'vote' ? 'Entries closed: voting is open' : item.phase === 'closed' ? 'This challenge has finished' : 'Entries open soon'}
    </span>
  ));

  return (
    <article>
      {/* 1-3. Hero, title, hook, join */}
      <header className="relative isolate overflow-hidden bg-slate-950 text-white">
        {c.images?.hero
          ? <SmartImg src={c.images.hero} alt={c.image_alt || ''} width="1920" height="1080" loading="eager" decoding="async" className="absolute inset-0 -z-10 h-full w-full object-cover" />
          : <div className="absolute inset-0 -z-10 bg-gradient-to-br from-orange-500 via-pink-600 to-purple-700" aria-hidden="true" />}
        <div className="absolute inset-0 -z-10 bg-gradient-to-r from-black/80 via-black/50 to-black/10" aria-hidden="true" />
        <HeroFlare colors={['#F97316', '#8B5CF6']} />
        <div className="relative z-10 mx-auto flex min-h-[60vh] max-w-6xl flex-col justify-end px-4 pb-12 pt-24 sm:px-6">
          <p className="text-xs font-bold uppercase tracking-[0.2em] text-amber-300">53 Second Viral Challenge{c.label ? ` · ${c.label}` : ''}</p>
          <h1 className="mt-3 max-w-3xl font-heading text-4xl font-extrabold leading-tight drop-shadow-lg sm:text-6xl">{item.title}</h1>
          <WordFade as="p" text={c.hook} className="mt-3 block max-w-2xl text-xl font-semibold text-white/90 sm:text-2xl" />
          <div className="mt-6 flex flex-wrap items-center gap-3">
            <JoinButton big />
            {item.closes && <span className="text-sm text-white/80">{item.phase === 'vote' ? 'Voting closes' : 'Entries close'} {formatDate(item.closes)}</span>}
          </div>
        </div>
      </header>

      {/* 4. Introduction + facts */}
      <section className="mx-auto max-w-5xl px-4 pt-10 sm:px-6">
        <FadeUp><p className="text-lg leading-relaxed">{c.description}</p></FadeUp>
        <dl className="mt-6 grid grid-cols-2 gap-3 sm:grid-cols-4">
          {[
            { icon: Users, k: 'Who', v: c.participants },
            { icon: Clock, k: 'Prep time', v: c.prep_time },
            { icon: Video, k: 'Video', v: `Up to ${c.max_seconds || 53} seconds` },
            { icon: Award, k: 'Entry', v: fee ? `A$${fee}` : 'Free' },
          ].filter((f) => f.v).map((f) => (
            <div key={f.k} className="rounded-2xl border border-border bg-card p-4">
              <f.icon className="h-5 w-5 text-primary" aria-hidden="true" />
              <dt className="mt-2 text-xs uppercase tracking-wider text-muted-foreground">{f.k}</dt>
              <dd className="font-bold">{f.v}</dd>
            </div>
          ))}
        </dl>
      </section>

      {/* 5. Visual steps */}
      {c.steps?.length > 0 && (
        <Section title="How to play" id="how-to-play">
          <Stagger as="ol" className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {c.steps.map((s, i) => (
              <StaggerItem as="li" key={i} className="overflow-hidden rounded-2xl border border-border bg-card">
                <div className="relative aspect-square bg-muted">
                  {s.image_url
                    ? <SmartImg width={480} src={s.image_url} alt={`Step ${i + 1}: ${s.text}`} loading="lazy" className="h-full w-full object-cover" />
                    : <div className="grid h-full place-items-center bg-gradient-to-br from-primary/30 to-purple-500/30 font-heading text-6xl font-extrabold text-white/80" aria-hidden="true">{i + 1}</div>}
                  <span className="absolute left-3 top-3 grid h-8 w-8 place-items-center rounded-full bg-primary text-sm font-extrabold text-primary-foreground">{i + 1}</span>
                </div>
                <p className="p-4 text-sm font-medium">{s.text}</p>
              </StaggerItem>
            ))}
          </Stagger>
        </Section>
      )}

      {/* 6. What you need */}
      {c.needs?.length > 0 && (
        <Section title="What you need">
          <ul className="grid gap-2 sm:grid-cols-2">
            {c.needs.map((n) => <li key={n} className="flex items-center gap-3 rounded-xl bg-card p-3"><DrawCheck size={20} /> {n}</li>)}
          </ul>
        </Section>
      )}

      {/* 7. Example video */}
      {c.example_video_url && (
        <Section title="See it in action"><VideoEmbed url={c.example_video_url} /></Section>
      )}

      {/* 8. Rules and safety */}
      {c.rules?.length > 0 && (
        <Section title="Rules and safety">
          {c.involves_children && (
            <p className="mb-4 flex items-start gap-2 rounded-2xl border border-amber-400/50 bg-amber-400/10 p-4 text-sm">
              <ShieldCheck className="mt-0.5 h-5 w-5 shrink-0 text-amber-500" aria-hidden="true" />
              This challenge involves children. A parent or legal guardian must submit the entry, every entry is checked by a person before it appears, and comments are off.
            </p>
          )}
          <ul className="space-y-2">
            {c.rules.map((r) => <li key={r} className="flex gap-3 text-sm"><CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-primary" aria-hidden="true" /> {r}</li>)}
          </ul>
        </Section>
      )}

      {/* 9. Enter */}
      <Section title="Enter in five easy steps" id="enter">
        <ol className="flex flex-wrap items-center gap-2 text-sm font-semibold">
          {JOURNEY.map((j, i) => (
            <li key={j.label} className="flex items-center gap-2">
              <span className="inline-flex items-center gap-2 rounded-full bg-card px-4 py-2"><j.icon className="h-4 w-4 text-primary" aria-hidden="true" /> {j.label}</span>
              {i < JOURNEY.length - 1 && <ArrowRight className="h-4 w-4 text-muted-foreground" aria-hidden="true" />}
            </li>
          ))}
        </ol>
        <p className="mt-4 max-w-2xl text-sm text-muted-foreground">
          Sign in, record on your phone or upload a video you already have (up to {c.max_seconds || 53} seconds, MP4 or MOV), add a short caption, confirm everyone agreed to appear, preview and submit. You can follow your entry's review in My entries.
        </p>
        <div className="mt-5"><JoinButton /></div>
      </Section>

      {/* 10. Awards and judging */}
      {(c.awards?.length > 0 || c.judging?.length > 0) && (
        <Section title="Awards and judging">
          {c.awards?.length > 0 && (
            <Stagger className="grid gap-3 sm:grid-cols-3">
              {c.awards.map((a) => (
                <StaggerItem key={a} className="rounded-2xl border border-amber-400/40 bg-gradient-to-br from-amber-400/15 to-transparent p-5">
                  <Award className="h-6 w-6 text-amber-400" aria-hidden="true" />
                  <p className="mt-2 font-heading font-bold">{a}</p>
                </StaggerItem>
              ))}
            </Stagger>
          )}
          <p className="mt-5 text-sm text-muted-foreground">
            {MODE_LABEL[c.judging_mode] || MODE_LABEL.hybrid} Entries are judged on {(c.judging || []).join(', ').toLowerCase() || 'entertainment, creativity and originality'}.
            {c.involves_children ? ' Children are never judged on appearance or on which person they choose.' : ''}
          </p>
        </Section>
      )}

      {/* 11. Community entries (approved only) */}
      {item.live && (
        <Section title="Community entries">
          {entries.length === 0 ? (
            <p className="text-sm text-muted-foreground">No entries yet. Be the first!</p>
          ) : (
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4">
              {entries.map((e) => (
                <Link key={e.id} to={`/challenges/${up}/vote?entry=${e.id}`} className="card-lift group overflow-hidden rounded-2xl border border-border bg-card">
                  <div className="aspect-[9/16] overflow-hidden bg-muted"><EntryThumb entry={e} className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105" /></div>
                  <p className="truncate p-3 text-sm font-semibold">{e.title || 'Entry'}</p>
                </Link>
              ))}
            </div>
          )}
          <Link to={`/challenges/${up}/vote`} className="arrow-nudge mt-4 inline-flex items-center gap-1.5 text-sm font-bold text-primary">Watch and vote <ArrowRight className="h-4 w-4" /></Link>
        </Section>
      )}

      {/* 12. Share and invite */}
      <Section title="Share and invite friends">
        <ShareKit url={pageUrl} title={item.title} caption={c.caption} hashtags={c.hashtags} images={c.images} />
      </Section>

      {/* 13. Related */}
      {related.length > 0 && (
        <Section title="More 53 Second Challenges">
          <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
            {related.map((r, i) => <ViralCard key={r.id} item={r} all={all} index={i} />)}
          </div>
        </Section>
      )}
    </article>
  );
}
