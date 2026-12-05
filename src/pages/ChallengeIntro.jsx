import { useEffect, useMemo, useRef, useState } from 'react';
import { weightPct } from '@/lib/weights';
import { useParams, Link } from 'react-router-dom';
import { ArrowRight, CalendarClock, Clock, Gift, PlayCircle, Ticket, Upload, Users, Vote as VoteIcon, Eye, Hourglass } from 'lucide-react';
import { challengeApi } from '@/lib/challengeApi';
import { useAuth } from '@/lib/AuthContext';
import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';
import { getPanelForCompetition } from '@/lib/votes';
import { categoryMeta, challengePhase, isVotingOpen, votingStartsAt } from '@/lib/challenges-data';
import { fetchChallengeDomainMap, challengeTarget } from '@/lib/challengeDomains';
import { introContentFor } from '@/lib/challengeIntroContent';
import { challengeMediaApi } from '@/lib/challengeMediaApi';
import { viralApi } from '@/lib/viralApi';
import { formatDate, formatDateTime } from '@/lib/viralFormat';
import { ENTRY_TYPE_OPTIONS } from '@/components/challenges/entryTypes';
import ChallengeLink from '@/components/challenges/ChallengeLink';
import ShareButton from '@/components/viral/ShareButton';
import AnimatedBackground from '@/components/animations/backgrounds/AnimatedBackground';
import { FadeUp } from '@/components/animations/entrance';
import { Magnetic } from '@/components/animations/interactive';
import { useMotion } from '@/components/animations/AnimationProvider';
import FlipCountdown from '@/components/landing/FlipCountdown';
import MediaPlayer from '@/components/challenges/detail/MediaPlayer';
import JudgeConflictNote from '@/components/challenges/JudgeConflictNote';
import { coverVideoOf } from '@/components/challenges/CoverMedia';
import {
  InfoStrip, PlaySteps, PrizeSection, Journey, EntriesSection, RulesAccordion, ShareTogether, RelatedChallenges, StickyBar,
} from '@/components/challenges/detail/DetailSections';

const prettify = (s) => String(s).replace(/_/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase());
const STATUS = {
  submit: { text: 'Entries open', cls: 'bg-brand-mint text-brand-indigo' },
  vote: { text: 'Voting open', cls: 'bg-brand-violet text-white' },
  upcoming: { text: 'Coming soon', cls: 'bg-brand-blue text-white' },
  closed: { text: 'Completed', cls: 'bg-brand-indigo text-white' },
};
const firstSentence = (t) => {
  const s = String(t || '').replace(/\s+/g, ' ').trim();
  const m = s.match(/^.{20,180}?[.!?](\s|$)/);
  return m ? m[0].trim() : s.slice(0, 160) + (s.length > 160 ? '…' : '');
};

/** Builds 3–4 steps from this challenge's own entry types, dates and voting. */
function derivedSteps(challenge, phaseHasVoting, typesLabel) {
  const steps = [
    { title: 'Get Ready', text: `Read the brief and plan your ${typesLabel || 'entry'}.` },
    { title: 'Create', text: challenge.intro?.requirements?.[0] || firstSentence(challenge.brief || challenge.description) || 'Create your original entry.' },
    { title: 'Submit Your Entry', text: challenge.submission_ends_at ? `Upload it before ${formatDate(challenge.submission_ends_at)}.` : 'Upload it before entries close.' },
  ];
  if (phaseHasVoting) steps.push({ title: 'Rally Your Votes', text: challenge.voting_ends_at ? `Share it so friends can vote by ${formatDate(challenge.voting_ends_at)}.` : 'Share it so friends can vote for you.' });
  return steps;
}

export default function ChallengeIntro({ challengeId }) {
  const { id: routeId } = useParams();
  const id = challengeId || routeId;
  const { user } = useAuth();
  const { small } = useMotion();
  const isAdmin = user?.role === 'admin' || user?.is_admin === true;
  const [challenge, setChallenge] = useState(null);
  const [entries, setEntries] = useState([]);
  const [voteCounts, setVoteCounts] = useState({});
  const [panel, setPanel] = useState(null);
  const [media, setMedia] = useState({});
  const [viral, setViral] = useState(null);
  const [related, setRelated] = useState([]);
  const [entered, setEntered] = useState(false);
  // The signed-in account judges this challenge: no Enter, no Vote (the server refuses both).
  const [judging, setJudging] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [leaving, setLeaving] = useState(false);
  const [heroVisible, setHeroVisible] = useState(true);
  const heroRef = useRef(null);
  const selectMedia = useRef(null);

  // A challenge with its own domain is served from there (see git history for
  // the reasoning); not applied when rendering on that subdomain itself.
  useEffect(() => {
    if (!id || challengeId) return undefined;
    let cancelled = false;
    fetchChallengeDomainMap().then((map) => {
      if (cancelled) return;
      const target = challengeTarget(id, map);
      if (target.href) { setLeaving(true); window.location.replace(target.href); }
    });
    return () => { cancelled = true; };
  }, [id, challengeId]);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      setLoading(true); setError('');
      try {
        const [fetched, ents, votes, p, med, vir, all] = await Promise.all([
          challengeApi.getChallenge(id),
          challengeApi.listEntries(id, { sort: '-community_votes' }).catch(() => []),
          challengeApi.getChallengeVotes(id).catch(() => null),
          getPanelForCompetition(id).catch(() => null),
          challengeMediaApi.get(id).catch(() => ({})),
          viralApi.get({ upstream_challenge_id: id }).catch(() => null),
          challengeApi.listChallenges({ status: 'active', limit: 200 }).then((r) => r?.challenges || []).catch(() => []),
        ]);
        if (cancelled) return;
        let ch = fetched;
        if (!ch) {
          try { ch = await base44.entities.Challenge.get(id); } catch { /* not found locally either */ }
          if (cancelled) return;
        }
        // Not public (e.g. a draft): admins can still preview the page.
        if (!ch && isAdmin) {
          try { ch = await challengeApi.getChallengePreview(id); } catch { /* not found */ }
          if (cancelled) return;
        }
        setChallenge(ch);
        setEntries(ents || []);
        setVoteCounts(votes?.counts || {});
        setPanel(p);
        setMedia(med || {});
        setViral(vir);
        if (ch) {
          const withPhase = all.filter((c) => c.id !== ch.id).map((c) => ({ ...c, phase: challengePhase(c) })).filter((c) => c.phase !== 'closed');
          const same = withPhase.filter((c) => c.category === ch.category);
          setRelated([...same, ...withPhase.filter((c) => c.category !== ch.category)].slice(0, 4));
        }
      } catch (e) {
        if (!cancelled) setError(e?.message || 'Could not load this challenge.');
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => { cancelled = true; };
  }, [id, isAdmin]);

  // "Already entered" for the signed-in account (the server answers for that account only).
  useEffect(() => {
    if (!user?.email || !challenge?.id) return;
    base44.functions.invoke('submitChallengeEntry', { action: 'check', challenge_id: challenge.id, email: user.email, session_token: getSessionToken() })
      .then((r) => { setEntered(!!r.data?.duplicate); setJudging(!!r.data?.judge_conflict); }).catch(() => {});
  }, [user?.email, challenge?.id]);

  // Sticky bar once the hero has scrolled away.
  useEffect(() => {
    const el = heroRef.current;
    if (!el || typeof IntersectionObserver === 'undefined') return undefined;
    const io = new IntersectionObserver(([e]) => setHeroVisible(e.isIntersecting), { threshold: 0.1 });
    io.observe(el);
    return () => io.disconnect();
  }, [challenge]);

  const derived = useMemo(() => {
    if (!challenge) return null;
    const intro = { ...(challenge.intro || {}), ...(introContentFor(challenge.id) || {}) };
    const vc = viral?.content || {};
    const cat = { ...categoryMeta(challenge.category), name: challenge.category_label || categoryMeta(challenge.category).name };
    const phase = challengePhase(challenge);
    const deadline = phase === 'vote' ? challenge.voting_ends_at : phase === 'upcoming' ? challenge.starts_at : challenge.submission_ends_at;
    const fee = Number(challenge.entry_fee) || 0;
    const rawPrize = intro.prize || challenge.prize_summary || challenge.prize || challenge.prize_pool || challenge.prize_amount;
    const prize = rawPrize ? (typeof rawPrize === 'number' || /^\d+(\.\d+)?$/.test(String(rawPrize)) ? `A$${rawPrize}` : String(rawPrize)) : '';
    const divisions = challenge.divisions?.length ? challenge.divisions.map(prettify) : [...new Set(entries.map((e) => e.division_name).filter(Boolean))];
    const eligibility = media.eligibility || (divisions.length ? `Open to ${divisions.join(', ')}` : 'Open to everyone in Australia');
    const types = (challenge.accepted_entry_types || []).map((t) => ENTRY_TYPE_OPTIONS.find((o) => o.value === t)?.label || t);
    const typesLabel = types.length ? types.join(' or ').toLowerCase() : '';
    const judgeW = panel ? weightPct(panel.judge_weight, 0) : null;
    const publicW = panel ? weightPct(panel.public_weight, 0) : null;
    const hasVoting = panel ? publicW > 0 : !!challenge.voting_ends_at;
    const hasJudging = panel ? judgeW > 0 : false;

    const heroImage = (small && media.mobile_image) || media.hero_image || vc.images?.hero || intro.hero_image || challenge.cover_image;
    const items = [];
    const coverVideo = coverVideoOf(challenge);
    if (heroImage || coverVideo) items.push({ type: 'image', src: heroImage || '', video: coverVideo || undefined, alt: media.image_alt || vc.image_alt || challenge.theme || challenge.title });
    const demo = media.demo_video || vc.example_video_url;
    if (demo) items.push({ type: 'video', src: demo, poster: media.poster || heroImage, label: 'How to Play', captions: media.captions });
    const promo = media.promo_video || intro.video_url;
    if (promo && promo !== demo) items.push({ type: 'video', src: promo, poster: media.poster || heroImage, label: 'Promo video', captions: media.captions });
    for (const g of media.gallery || []) items.push({ type: 'image', src: g.url, alt: g.alt });
    for (const g of intro.gallery || []) { const u = typeof g === 'string' ? g : g?.url || g?.image_url; if (u) items.push({ type: 'image', src: u, alt: g?.caption || '' }); }

    const steps = media.steps?.length ? media.steps
      : vc.steps?.length ? vc.steps.slice(0, 5).map((s) => ({ title: '', text: s.text, image_url: s.image_url }))
        : derivedSteps(challenge, hasVoting, typesLabel);

    const stages = [
      { key: 'create', label: 'Create', icon: Journey.ICONS.create, date: challenge.starts_at ? `Opens ${formatDate(challenge.starts_at)}` : '' },
      { key: 'submit', label: 'Submit', icon: Journey.ICONS.submit, date: challenge.submission_ends_at ? `By ${formatDate(challenge.submission_ends_at)}` : '' },
      ...(hasVoting ? [{ key: 'vote', label: 'Vote', icon: Journey.ICONS.vote, date: [votingStartsAt(challenge) && `From ${formatDate(votingStartsAt(challenge))}`, challenge.voting_ends_at && `until ${formatDate(challenge.voting_ends_at)}`].filter(Boolean).join(' ') }] : []),
      ...(hasJudging ? [{ key: 'judging', label: 'Judging', icon: Journey.ICONS.judging, date: '' }] : []),
      { key: 'celebrate', label: 'Celebrate', icon: Journey.ICONS.celebrate, date: '' },
    ];
    const current = phase === 'upcoming' ? 'create' : phase === 'submit' ? 'submit' : phase === 'vote' ? 'vote' : 'celebrate';

    const R = RulesAccordion.ICONS;
    const rules = [
      { key: 'rules', title: 'Challenge rules', icon: R.rules, body: vc.rules?.length ? vc.rules : (intro.requirements?.length ? intro.requirements : ['Entries must be your own original work.', 'Entries are reviewed before they appear publicly.']), links: [{ to: '/competition-rules', label: 'Full competition rules' }] },
      { key: 'eligibility', title: 'Who can enter', icon: R.eligibility, body: eligibility },
      { key: 'submission', title: 'What to submit', icon: R.submission, body: [types.length ? `Accepted: ${types.join(', ')}` : null, vc.max_seconds ? `Videos up to ${vc.max_seconds} seconds` : null, challenge.submission_ends_at ? `Entries close ${formatDate(challenge.submission_ends_at)}` : null, fee ? `Entry fee A$${fee} (paid securely when you enter)` : 'Free to enter'].filter(Boolean) },
      // The challenge's own published competition rules (winners, awards,
      // tie-breaks, joint winners), from the server, before anyone enters.
      { key: 'winners', title: 'How winners are selected', icon: R.winners, body: [
        ...(judgeW && publicW ? [`Judges' scores count for ${judgeW}% and public votes for ${publicW}%.`] : []),
        ...(Array.isArray(challenge.results_rules_text) && challenge.results_rules_text.length
          ? challenge.results_rules_text
          : [hasVoting ? 'Winners are decided under the competition rules, including public voting.' : 'Winners are decided under the competition rules.']),
        ...(challenge.rules_version ? [`Rules version ${challenge.rules_version}.`] : []),
      ] },
      ...(hasVoting ? [{ key: 'voting', title: 'Public voting', icon: R.voting, body: [votingStartsAt(challenge) ? `Voting opens ${formatDate(votingStartsAt(challenge))}.` : null, challenge.voting_ends_at ? `Voting closes ${formatDate(challenge.voting_ends_at)}.` : null, 'One vote per person for each entry. Votes are checked for fairness.'].filter(Boolean) }] : []),
      ...(vc.judging?.length ? [{ key: 'judging', title: 'Judging criteria', icon: R.judging, body: vc.judging }] : []),
      ...(prize || media.prize_note ? [{ key: 'prize', title: 'Prize conditions', icon: R.prize, body: media.prize_note || 'Prizes are awarded under the competition rules. Not every entry wins a prize.' }] : []),
      { key: 'dates', title: 'Important dates', icon: R.dates, body: [challenge.starts_at && `Opens ${formatDate(challenge.starts_at)}`, challenge.submission_ends_at && `Entries close ${formatDate(challenge.submission_ends_at)}`, challenge.voting_ends_at && hasVoting && `Voting closes ${formatDate(challenge.voting_ends_at)}`].filter(Boolean) },
      { key: 'safety', title: 'Safety', icon: R.safety, body: vc.involves_children ? ['A parent or legal guardian must submit entries showing children and confirm permission.', 'Children must be safe, supervised and happy throughout; stop if they become unsure or upset.', 'Children are never judged on appearance or on which person they choose.'] : ['Never put yourself or anyone else at risk to create an entry.', 'Everyone identifiable in your entry must agree to appear in it.'] },
      { key: 'terms', title: 'Terms and conditions', icon: R.terms, body: 'Entering means you agree to the competition rules and terms of use.', links: [{ to: '/competition-rules', label: 'Competition rules' }, { to: '/terms-of-use', label: 'Terms of use' }, { to: '/privacy-policy', label: 'Privacy policy' }] },
    ];

    return {
      intro, vc, cat, phase, deadline, fee, prize, eligibility, types, items, steps, stages, current, rules, hasVoting,
      title: challenge.theme || challenge.title,
      blurb: intro.tagline || vc.hook || firstSentence(intro.body || challenge.brief || challenge.description),
      duration: media.duration || (vc.max_seconds ? `Up to ${vc.max_seconds}-second video` : ''),
      sponsor: challenge.sponsor_name || '',
    };
  }, [challenge, entries, panel, media, viral, small]);

  useEffect(() => {
    if (derived?.title) document.title = `${derived.title} · 53 Challenges`;
  }, [derived?.title]);

  if (leaving) return <div className="container-wide py-24 text-center text-brand-indigo/60">Taking you to the challenge…</div>;
  if (loading) {
    return (
      <div className="min-h-screen bg-brand-cloud">
        <div className="container-wide grid gap-8 py-10 lg:grid-cols-[3fr_2fr]">
          <div className="aspect-video animate-pulse rounded-[1.75rem] bg-brand-indigo/5" />
          <div className="space-y-4"><div className="h-6 w-32 animate-pulse rounded bg-brand-indigo/5" /><div className="h-12 w-3/4 animate-pulse rounded bg-brand-indigo/5" /><div className="h-24 animate-pulse rounded bg-brand-indigo/5" /></div>
        </div>
      </div>
    );
  }
  if (error) return <div className="container-wide py-24 text-center text-destructive">{error}</div>;
  if (!challenge || !derived) {
    return (
      <div className="container-wide py-24 text-center">
        <p className="text-brand-indigo/60">Challenge not found.</p>
        <Link to="/challenges" className="mt-4 inline-block text-brand-blue hover:underline">← Back to challenges</Link>
      </div>
    );
  }

  const d = derived;
  const blocked = challenge.compliance_blocked && d.phase !== 'closed';
  const status = blocked ? { text: 'Opening soon', cls: 'bg-white text-brand-indigo' } : STATUS[d.phase];
  const feeText = d.fee ? `A$${d.fee} entry` : 'Free entry';
  const pausedReason = challenge.is_native
    ? `Entries open when the host signs it off and it reaches the "entry open" stage (now: ${String(challenge.lifecycle_status || 'not started').replace(/_/g, ' ')}).`
    : "This challenge was made from a host's request. It opens when the host confirms the policy checklist and signs it off from their host dashboard. Changing its dates does not open it.";

  // Voting has its own window ("Voting opens" to "Voting closes"), which may
  // overlap the entry period. No vote button until it has opened.
  const votingOpen = d.hasVoting && isVotingOpen(challenge);
  const votingOpensAt = votingStartsAt(challenge);
  const votingLater = d.hasVoting && !votingOpen && votingOpensAt && Date.now() < new Date(votingOpensAt).getTime();

  // One primary action, by the challenge's real state.
  const action = (() => {
    if (blocked) return { label: 'Opening soon', disabled: true };
    if (judging && (d.phase === 'submit' || d.phase === 'vote')) return { label: 'View Entries', path: '/vote', icon: ArrowRight };
    if (d.phase === 'submit' && entered) return { label: 'View My Entry', to: '/my-entries', icon: Eye };
    if (d.phase === 'submit') return { label: "I'm In — Let's Play!", path: '/submit', icon: ArrowRight };
    if (d.phase === 'vote' && votingLater) return { label: `Voting opens ${formatDate(votingOpensAt)}`, disabled: true, icon: Hourglass };
    if (d.phase === 'vote' && !votingOpen) return { label: 'View Entries', path: '/vote', icon: ArrowRight };
    if (d.phase === 'vote') return { label: 'Vote Now', path: '/vote', icon: VoteIcon };
    if (d.phase === 'upcoming') return { label: challenge.starts_at ? `Opens ${formatDate(challenge.starts_at)}` : 'Opening soon', disabled: true, icon: Hourglass };
    return { label: 'View Results', path: '/vote', icon: ArrowRight };
  })();
  const Cta = ({ compact = false }) => {
    const cls = `btn-sweep arrow-nudge inline-flex items-center justify-center gap-2 rounded-2xl font-black text-white shadow-[0_16px_34px_-14px_rgba(255,79,129,0.8)] transition hover:-translate-y-0.5 bg-gradient-to-r from-brand-pink via-brand-orange to-brand-yellow ${compact ? 'px-4 py-2.5 text-sm' : 'w-full px-6 py-4 text-lg sm:w-auto'}`;
    if (action.disabled) return <span className={`inline-flex items-center justify-center gap-2 rounded-2xl bg-brand-indigo/10 font-extrabold text-brand-indigo/60 ${compact ? 'px-4 py-2.5 text-sm' : 'w-full px-6 py-4 text-lg sm:w-auto'}`}>{action.icon && <action.icon className="h-5 w-5" />}{action.label}</span>;
    const inner = <>{action.label} {action.icon && <action.icon className="h-5 w-5" />}</>;
    return action.to ? <Link to={action.to} className={cls}>{inner}</Link> : <ChallengeLink challengeId={challenge.id} path={action.path} className={cls}>{inner}</ChallengeLink>;
  };
  const demoAvailable = d.items.some((x) => x.label === 'How to Play');
  // The phase in one sentence, with the exact time and timezone.
  const phaseLine = blocked ? 'Not open for entries or votes yet.'
    : d.phase === 'submit' ? `Entries open · close ${formatDateTime(challenge.submission_ends_at)}.${votingOpen ? ' Voting is open now.' : votingLater ? ` Voting opens ${formatDateTime(votingOpensAt)}.` : ''}`
      : d.phase === 'vote' && votingLater ? `Entries are closed. Voting opens ${formatDateTime(votingOpensAt)}.`
      : d.phase === 'vote' ? `Voting open · closes ${formatDateTime(challenge.voting_ends_at)}. Entries are closed.`
        : d.phase === 'upcoming' ? `Opens ${formatDateTime(challenge.starts_at)}.`
          : challenge.status === 'judging' ? 'Voting has closed. The judges are scoring the entries; the winners will be announced here.'
            : 'This challenge has finished.';
  const sampleEntry = entries.find((e) => !['rejected', 'pending', 'blocked'].includes(String(e.moderation_state || e.status || '').toLowerCase()));

  const facts = [
    { label: 'Prize', value: d.prize || media.prize_note || 'See the rules', icon: Gift },
    { label: 'Who can enter', value: d.eligibility, icon: Users },
    { label: d.phase === 'vote' ? 'Voting closes' : d.phase === 'upcoming' ? 'Opens' : 'Deadline', value: d.deadline ? formatDateTime(d.deadline) : 'To be announced', icon: CalendarClock },
    { label: 'Entry fee', value: d.fee ? `A$${d.fee}` : 'Free', icon: Ticket },
    { label: 'Submit', value: d.types.length ? d.types.join(', ') : 'See the rules', icon: Upload },
    ...(d.duration ? [{ label: 'Duration', value: d.duration, icon: Clock }] : []),
  ];

  return (
    <div className="min-h-screen bg-brand-cloud pb-28 text-brand-indigo">
      {/* Hero: clean media (~60%) and the essentials (~40%). */}
      <section ref={heroRef} className="relative isolate overflow-hidden" aria-labelledby="challenge-title">
        <div aria-hidden="true" className="c53-mesh absolute inset-0 -z-20" />
        <AnimatedBackground effect="SoftAurora" colors={['#743DE0', '#FF4F81']} tone="light" />
        <div className="container-wide relative z-10 grid items-start gap-8 py-6 sm:py-8 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)] lg:gap-10">
          {/* Phones: phase, deadline and action first, then the media (UX audit). */}
          <div className="order-2 lg:order-1">
            {d.items.length > 0
              ? <MediaPlayer items={d.items} status={status} selectRef={selectMedia} />
              : <div className="grid aspect-video place-items-center rounded-[1.75rem] bg-gradient-to-br from-brand-blue via-brand-violet to-brand-pink text-7xl" aria-hidden="true">{d.cat.icon}</div>}
          </div>
          <div className="order-1 lg:order-2 lg:pt-2">
            <span className="inline-flex items-center gap-2 rounded-full bg-white px-3 py-1 text-xs font-extrabold shadow-sm ring-1 ring-brand-indigo/5" style={{ color: d.cat.color }}>{d.cat.icon} {d.cat.name}</span>
            <h1 id="challenge-title" className="mt-3 font-heading text-3xl font-black leading-tight tracking-tight sm:text-4xl xl:text-5xl">{d.title}</h1>
            {d.blurb && <p className="mt-3 text-lg text-brand-indigo/70">{d.blurb}</p>}
            <div className="mt-4 flex flex-wrap items-center gap-2 text-sm">
              {status && <span className={`rounded-full px-3 py-1 text-xs font-extrabold ${status.cls}`}>{status.text}</span>}
              <span className={`rounded-full px-3 py-1 text-xs font-extrabold ${d.fee ? 'bg-brand-orange/15 text-brand-orange' : 'bg-brand-mint/15 text-emerald-700'}`}>{feeText}</span>
              {d.prize && <span className="inline-flex items-center gap-1 rounded-full bg-brand-yellow/30 px-3 py-1 text-xs font-extrabold text-brand-indigo"><Gift className="h-3.5 w-3.5 text-brand-orange" /> {d.prize}</span>}
            </div>
            {d.deadline && (d.phase === 'submit' || d.phase === 'vote' || d.phase === 'upcoming') && (
              <div className="mt-5 max-w-xs">
                <FlipCountdown deadline={d.deadline} label={d.phase === 'vote' ? 'Voting closes in' : d.phase === 'upcoming' ? 'Opens in' : 'Entries close in'} />
              </div>
            )}
            <p className="mt-3 text-sm font-semibold text-brand-indigo/75">{phaseLine}</p>
            <div className="mt-6 flex flex-wrap items-center gap-3">
              <Magnetic className="block w-full sm:inline-block sm:w-auto"><Cta /></Magnetic>
              {votingOpen && d.phase === 'submit' && !blocked && !judging && (
                <ChallengeLink challengeId={challenge.id} path="/vote" className="inline-flex items-center gap-2 rounded-2xl bg-white px-5 py-4 text-sm font-extrabold text-brand-pink shadow-[0_12px_26px_-16px_rgba(23,32,68,0.5)] ring-1 ring-brand-indigo/10">
                  <VoteIcon className="h-4 w-4" /> Vote Now
                </ChallengeLink>
              )}
              <ShareButton url={`/challenges/${challenge.id}`} title={d.title} text={d.blurb} label="Share Challenge" className="inline-flex items-center gap-2 rounded-2xl bg-white px-5 py-4 text-sm font-extrabold text-brand-indigo shadow-[0_12px_26px_-16px_rgba(23,32,68,0.5)] ring-1 ring-brand-indigo/10" />
            </div>
            {judging && ['submit', 'vote', 'upcoming'].includes(d.phase) && <JudgeConflictNote className="mt-4 !mx-0" />}
            {demoAvailable && (
              <button type="button" onClick={() => selectMedia.current?.('How to Play')} className="group mt-4 inline-flex items-center gap-2 text-sm font-extrabold text-brand-violet hover:underline">
                <PlayCircle className="h-5 w-5 transition-transform group-hover:scale-125" /> Watch How to Play
              </button>
            )}

            {/* What a valid entry needs, right under the action. */}
            <div className="mt-5 rounded-2xl bg-white/85 p-4 text-sm shadow-[0_10px_26px_-18px_rgba(23,32,68,0.5)] ring-1 ring-brand-indigo/5">
              <p className="font-extrabold">Entry requirements</p>
              <ul className="mt-2 space-y-1 text-brand-indigo/75">
                <li><span className="font-semibold text-brand-indigo">Formats:</span> {d.types.length ? d.types.join(', ') : 'see the rules'}{d.vc.max_seconds ? ` · video up to ${d.vc.max_seconds} s` : ''}</li>
                <li><span className="font-semibold text-brand-indigo">Who:</span> {d.eligibility}</li>
                <li><span className="font-semibold text-brand-indigo">Visibility:</span> entries appear publicly after a quick review{d.vc.involves_children ? '; entries showing children need a parent or guardian' : ''}.</li>
              </ul>
              <div className="mt-3 flex flex-wrap gap-x-4 gap-y-1 font-extrabold">
                {sampleEntry && <ChallengeLink challengeId={challenge.id} path={`/vote?entry=${sampleEntry.id}`} className="text-brand-pink hover:underline">See an example entry →</ChallengeLink>}
                <a href="#rules" className="text-brand-blue hover:underline">Read the rules →</a>
              </div>
            </div>
          </div>
        </div>
      </section>

      {challenge.is_preview && (
        <div className="container-wide mt-2">
          <div className="rounded-2xl bg-brand-violet/10 p-4 text-sm font-semibold text-brand-violet ring-1 ring-brand-violet/30" role="status">
            Preview — this challenge is not public yet (status: {String(challenge.status || 'draft')}). Visitors cannot see this page until it is published.
          </div>
        </div>
      )}

      {blocked && (
        <div className="container-wide mt-2">
          <div className="rounded-2xl bg-brand-yellow/25 p-5 text-sm font-semibold text-brand-indigo ring-1 ring-brand-orange/30">
            This challenge isn't open for entries or votes yet.
            {isAdmin && <p className="mt-2 border-t border-brand-orange/30 pt-2 font-normal"><span className="font-semibold">Admin:</span> {pausedReason}</p>}
          </div>
        </div>
      )}

      <div className="container-wide mt-6 space-y-14 sm:mt-8 sm:space-y-16">
        <InfoStrip facts={facts} />
        <PlaySteps steps={d.steps} />
        <PrizeSection prize={d.prize} prizeNote={media.prize_note} prizeImage={media.prize_image} awards={d.vc.awards || []} sponsor={d.sponsor} />
        <Journey stages={d.stages} current={d.current} />
        <EntriesSection
          challengeId={challenge.id}
          phase={d.phase}
          canVote={d.hasVoting}
          entries={entries.map((e) => ({ ...e, vote_count: voteCounts[e.id] ?? e.vote_count ?? 0 }))}
        />
        <RulesAccordion sections={d.rules} />
        <FadeUp><ShareTogether url={`/challenges/${challenge.id}`} title={d.title} text={d.blurb} /></FadeUp>
        <RelatedChallenges list={related} />
      </div>

      <StickyBar show={!heroVisible} title={d.title} statusText={status?.text} closes={d.phase === 'submit' || d.phase === 'vote' ? d.deadline : null} fee={feeText} cta={<Cta compact />} />
    </div>
  );
}
