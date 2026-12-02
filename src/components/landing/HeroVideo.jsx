import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { AnimatePresence, motion } from 'framer-motion';
import { ArrowRight, Gamepad2, Heart, Maximize, Megaphone, Pause, Play, PlayCircle, Star as StarIcon, Trophy as TrophyIcon, Volume2, VolumeX, Zap, Compass } from 'lucide-react';
import AnimatedBackground from '@/components/animations/backgrounds/AnimatedBackground';
import { useMotion } from '@/components/animations/AnimationProvider';
import { Magnetic, TiltCard } from '@/components/animations/interactive';
import ChallengeLink from '@/components/challenges/ChallengeLink';
import { categoryMeta } from '@/lib/challenges-data';
import { isOpen } from '@/components/landing/useHomeData';
import { pickFeatured } from '@/components/landing/FeaturedChallenges';
import { Blobs, Bubble, Ribbon, Star, Trophy, Wave } from '@/components/landing/PlayDecor';
import SmartImg from '@/components/SmartImg';
import { resized } from '@/lib/img';
import CoverMedia, { coverVideoOf } from '@/components/challenges/CoverMedia';

/** The challenge's video cover, but only when its own poster is the one shown. */
const ownCoverVideo = (c, poster) => (c && poster === c.cover_image ? coverVideoOf(c) : '');

const STATUS = {
  submit: ['Open', 'bg-brand-mint text-brand-indigo'],
  vote: ['Voting', 'bg-brand-violet text-white'],
  upcoming: ['Soon', 'bg-brand-blue text-white'],
};
const isVideoFile = (u) => /^https:\/\/.+\.(mp4|webm|mov|m4v)(\?|$)/i.test(String(u || ''));
const saveData = () => typeof navigator !== 'undefined' && !!navigator.connection?.saveData;

/** READY. SET. PLAY! Each word in its colour; letters bounce in without ever being invisible. */
function Headline({ still }) {
  const words = [
    { t: 'READY.', cls: 'text-brand-blue', line: '#2357D9' },
    { t: 'SET.', cls: 'text-brand-pink', line: '#FF4F81' },
    { t: 'PLAY!', cls: 'text-brand-violet', line: '#FFD43B', star: true },
  ];
  return (
    <h1 id="hero-heading" className="mt-3 font-heading text-[3.1rem] font-black leading-[0.95] tracking-tight sm:text-7xl xl:text-[5.6rem]" aria-label="Ready. Set. Play!">
      {words.map((w, wi) => (
        <span key={w.t} aria-hidden="true" className="relative mr-3 inline-block whitespace-nowrap last:mr-0">
          {w.star && (
            <svg viewBox="0 0 100 100" className="spin-slow pointer-events-none absolute -right-9 -top-9 -z-10 h-12 w-12 sm:-right-12 sm:-top-11 sm:h-20 sm:w-20" aria-hidden="true">
              <path d="M50 0 L58 34 L92 22 L66 48 L100 60 L62 64 L70 100 L50 72 L30 100 L38 64 L0 60 L34 48 L8 22 L42 34 Z" fill="#FFD43B" opacity=".9" />
            </svg>
          )}
          {Array.from(w.t).map((ch, i) => (
            <motion.span
              key={i}
              className={`c53-letter relative inline-block ${w.cls} ${w.star && ch === '!' ? 'drop-shadow-[0_3px_0_#FFD43B]' : ''}`}
              initial={still ? false : { y: 46, scale: 0.6, rotate: -8 }}
              animate={{ y: 0, scale: 1, rotate: 0 }}
              transition={{ type: 'spring', stiffness: 520, damping: 16, delay: 0.12 + wi * 0.28 + i * 0.04 }}
            >
              {ch}
            </motion.span>
          ))}
          <svg viewBox="0 0 100 10" preserveAspectRatio="none" aria-hidden="true" className="c53-underline absolute -bottom-1 left-0 h-2.5 w-full sm:h-3">
            <path d="M2 7 C 30 1, 70 1, 98 6" fill="none" stroke={w.line} strokeWidth="4" strokeLinecap="round" style={{ animationDelay: `${0.5 + wi * 0.28}s` }} />
          </svg>
        </span>
      ))}
    </h1>
  );
}

/** One short phrase at a time in a fixed-height slot, so nothing moves around it. */
function RotatingPhrase({ phrases, still }) {
  const ref = useRef(null);
  const [i, setI] = useState(0);
  const [visible, setVisible] = useState(true);
  useEffect(() => {
    const el = ref.current;
    if (!el || typeof IntersectionObserver === 'undefined') return undefined;
    const io = new IntersectionObserver(([e]) => setVisible(e.isIntersecting));
    io.observe(el);
    return () => io.disconnect();
  }, []);
  useEffect(() => {
    if (!visible || phrases.length < 2) return undefined;
    const id = setInterval(() => setI((x) => (x + 1) % phrases.length), still ? 4000 : 2600);
    return () => clearInterval(id);
  }, [visible, phrases.length, still]);
  const colors = ['text-brand-pink', 'text-brand-blue', 'text-brand-orange', 'text-brand-violet', 'text-emerald-600', 'text-brand-pink'];
  return (
    <div ref={ref} className="relative mt-4 h-9 overflow-hidden sm:h-10">
      <span className="sr-only">{phrases.join(', ')}</span>
      <AnimatePresence mode="wait" initial={false}>
        <motion.p
          key={i}
          aria-hidden="true"
          className={`absolute inset-x-0 top-0 font-heading text-2xl font-extrabold sm:text-3xl ${colors[i % colors.length]}`}
          initial={still ? { opacity: 0 } : { y: '100%', opacity: 0 }}
          animate={{ y: 0, opacity: 1 }}
          exit={still ? { opacity: 0 } : { y: '-100%', opacity: 0 }}
          transition={{ duration: 0.45, ease: [0.16, 1, 0.3, 1] }}
        >
          ✦ {phrases[i % phrases.length]}
        </motion.p>
      </AnimatePresence>
    </div>
  );
}

/** A real challenge as a small floating card. */
function MiniCard({ c, onPlay, className = '', style }) {
  const cat = categoryMeta(c.category);
  const [label, cls] = STATUS[c.phase] || ['', ''];
  const video = isVideoFile(c.intro?.video_url) ? c.intro.video_url : '';
  const name = c.theme || c.title;
  // A compact chip that is clickable all over: picture, status and title open
  // the challenge; the play button (when it has a video) previews it here.
  return (
    <div className={`absolute z-20 w-[230px] ${className}`} style={style}>
      <TiltCard max={6}>
        <div className="group flex items-center gap-2.5 rounded-2xl bg-white p-2 pr-2.5 shadow-[0_18px_40px_-16px_rgba(23,32,68,0.55)] ring-1 ring-brand-indigo/5 transition hover:-translate-y-0.5">
          <ChallengeLink challengeId={c.id} className="flex min-w-0 flex-1 items-center gap-2.5" aria-label={`Open challenge: ${name}`}>
            <span className="relative h-12 w-12 shrink-0 overflow-hidden rounded-xl" style={{ backgroundColor: cat.color }}>
              {c.cover_image
                ? <SmartImg width={120} src={c.cover_image} alt="" className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-110" />
                : <span className="grid h-full place-items-center text-xl" aria-hidden="true">{cat.icon}</span>}
            </span>
            <span className="min-w-0">
              {label && <span className={`inline-block rounded-full px-2 py-0.5 text-[10px] font-extrabold ${cls}`}>{label}</span>}
              <span className="mt-0.5 block truncate text-xs font-extrabold text-brand-indigo group-hover:underline">{name}</span>
            </span>
          </ChallengeLink>
          {video ? (
            <button type="button" onClick={() => onPlay(video)} className="grid h-8 w-8 shrink-0 place-items-center rounded-full bg-brand-pink text-white" aria-label={`Play the ${name} preview`}><Play className="ml-0.5 h-3.5 w-3.5" /></button>
          ) : (
            <ChallengeLink challengeId={c.id} className="grid h-8 w-8 shrink-0 place-items-center rounded-full bg-brand-blue text-white" aria-label={`Explore ${name}`} tabIndex={-1}><Compass className="h-3.5 w-3.5" /></ChallengeLink>
          )}
        </div>
      </TiltCard>
    </div>
  );
}

/**
 * The poster as a link: a challenge's photo opens that challenge; an admin
 * photo opens the challenge list. A visible label says so.
 */
function PosterLink({ challenge, children }) {
  const label = challenge ? `View challenge: ${challenge.theme || challenge.title}` : 'Explore all challenges';
  const chip = (
    <span className="pointer-events-none absolute left-3 top-3 inline-flex items-center gap-1.5 rounded-full bg-white/95 px-3 py-1.5 text-xs font-extrabold text-brand-indigo shadow-lg transition group-hover:bg-brand-pink group-hover:text-white">
      {challenge ? 'View challenge' : 'Explore challenges'} <ArrowRight className="h-3.5 w-3.5" />
    </span>
  );
  return challenge ? (
    <ChallengeLink challengeId={challenge.id} className="group absolute inset-0 block" aria-label={label}>{children}{chip}</ChallengeLink>
  ) : (
    <Link to="/challenges" className="group absolute inset-0 block" aria-label={label}>{children}{chip}</Link>
  );
}

/** The cinematic frame: gradient border, video with play/pause, sound and full screen. */
function VideoFrame({ src, poster, posterChallenge, captions, autoplay, loop, still, title }) {
  const box = useRef(null);
  const vid = useRef(null);
  const [playing, setPlaying] = useState(false);
  const [muted, setMuted] = useState(true);
  const [onScreen, setOnScreen] = useState(true);
  const wantAuto = autoplay && !still && !saveData();
  const [userPaused, setUserPaused] = useState(false);

  useEffect(() => {
    const el = box.current;
    if (!el || typeof IntersectionObserver === 'undefined') return undefined;
    const io = new IntersectionObserver(([e]) => setOnScreen(e.isIntersecting), { threshold: 0.25 });
    io.observe(el);
    return () => io.disconnect();
  }, []);

  // Autoplay (muted) only while on screen; never when paused by the visitor.
  useEffect(() => {
    const v = vid.current;
    if (!v || !src) return;
    if (onScreen && wantAuto && !userPaused) v.play().catch(() => {});
    else if (!onScreen) v.pause();
  }, [src, onScreen, wantAuto, userPaused]);

  const toggle = () => {
    const v = vid.current;
    if (!v) return;
    if (v.paused) { setUserPaused(false); v.play().catch(() => {}); } else { setUserPaused(true); v.pause(); }
  };
  const full = () => {
    const v = vid.current;
    if (!v) return;
    (v.requestFullscreen || v.webkitEnterFullscreen || v.webkitRequestFullscreen)?.call(v);
  };

  return (
    <div ref={box} className="relative h-full rounded-[2rem] p-[3px] shadow-[0_34px_80px_-30px_rgba(116,61,224,0.7)]">
      <span aria-hidden="true" className="c53-frame-border absolute inset-0 rounded-[2rem]" />
      <div className="relative h-full overflow-hidden rounded-[calc(2rem-3px)] bg-brand-indigo">
        {src ? (
          <video
            key={src}
            ref={vid}
            src={src}
            poster={poster ? resized(poster, 960) : undefined}
            muted={muted}
            loop={loop}
            playsInline
            preload={wantAuto ? 'auto' : 'none'}
            onPlay={() => setPlaying(true)}
            onPause={() => setPlaying(false)}
            className="h-full w-full object-cover"
            aria-label={title}
          >
            {captions && <track kind="captions" src={captions} srcLang="en" label="English" default />}
          </video>
        ) : poster ? (
          <PosterLink challenge={posterChallenge}>
          <CoverMedia width={960} eager loading="eager" image={poster} video={ownCoverVideo(posterChallenge, poster)} alt={posterChallenge ? (posterChallenge.theme || posterChallenge.title) : title} className={`h-full w-full object-cover ${still ? '' : 'c53-kenburns'}`} />
          </PosterLink>
        ) : (
          <PosterLink challenge={posterChallenge}>
            <span className="grid h-full place-items-center bg-gradient-to-br from-brand-blue via-brand-violet to-brand-pink" aria-hidden="true"><Trophy className="h-32 w-32" /></span>
          </PosterLink>
        )}
        <span aria-hidden="true" className="pointer-events-none absolute inset-x-0 bottom-0 h-1/3 bg-gradient-to-t from-brand-indigo/70 to-transparent" />
        {src && (
          <div className="absolute bottom-3 left-1/2 flex -translate-x-1/2 items-center gap-1 rounded-full bg-white/90 p-1 shadow-lg backdrop-blur">
            <button type="button" onClick={toggle} className="grid h-9 w-9 place-items-center rounded-full bg-gradient-to-r from-brand-pink to-brand-orange text-white" aria-label={playing ? 'Pause video' : 'Play video'}>
              {playing ? <Pause className="h-4 w-4" /> : <Play className="ml-0.5 h-4 w-4" />}
            </button>
            <button type="button" onClick={() => setMuted((m) => !m)} className="grid h-9 w-9 place-items-center rounded-full text-brand-indigo hover:bg-brand-cloud" aria-label={muted ? 'Turn sound on' : 'Turn sound off'} aria-pressed={!muted}>
              {muted ? <VolumeX className="h-4 w-4" /> : <Volume2 className="h-4 w-4" />}
            </button>
            <button type="button" onClick={full} className="grid h-9 w-9 place-items-center rounded-full text-brand-indigo hover:bg-brand-cloud" aria-label="Watch full screen">
              <Maximize className="h-4 w-4" />
            </button>
          </div>
        )}
      </div>
    </div>
  );
}

/**
 * The video-led hero: a short, bold headline and actions on the left; on the
 * right a cinematic video (admin-uploaded, or a chosen challenge's own
 * video, else a real challenge image) with real challenges floating around
 * it. Nothing in it is invented: cards are live challenge records and the
 * only number shown is the real count of open challenges.
 */
export default function HeroVideo({ settings, challenges }) {
  const { reduced, gentle, small } = useMotion();
  const still = reduced || gentle;
  const effects = settings.effects;

  const cards = useMemo(() => {
    const byId = new Map(challenges.map((c) => [c.id, c]));
    const chosen = settings.cards.map((id) => byId.get(id)).filter(Boolean);
    const rest = pickFeatured(challenges, 6).filter((c) => !chosen.some((x) => x.id === c.id));
    return [...chosen, ...rest].slice(0, 3);
  }, [challenges, settings.cards]);

  const challengeVideo = useMemo(() => {
    const c = challenges.find((x) => x.id === settings.challengeVideo);
    return c && isVideoFile(c.intro?.video_url) ? c.intro.video_url : '';
  }, [challenges, settings.challengeVideo]);

  const [override, setOverride] = useState('');
  const src = override || (small && settings.videoMobile) || settings.video || settings.videoMobile || challengeVideo;
  // The poster is the first featured challenge with a video cover, else the
  // first with a photo (and links to it).
  const posterChallenge = settings.image ? null : (cards.find((c) => c.cover_image && coverVideoOf(c)) || cards.find((c) => c.cover_image) || challenges.find((c) => c.cover_image && (c.phase === 'submit' || c.phase === 'vote')) || cards[0] || null);
  const poster = settings.image || posterChallenge?.cover_image || '';
  const active = challenges.filter(isOpen).length;

  const BENEFITS = [
    { icon: Gamepad2, t: 'Play & Have Fun', cls: 'bg-brand-blue/10 text-brand-blue' },
    { icon: Heart, t: 'Challenge Your Friends', cls: 'bg-brand-pink/10 text-brand-pink' },
    { icon: TrophyIcon, t: 'Compete for Prizes', cls: 'bg-brand-yellow/30 text-brand-orange' },
    { icon: StarIcon, t: 'Become a Champion', cls: 'bg-brand-violet/10 text-brand-violet' },
  ];

  return (
    <section className="relative isolate overflow-hidden text-brand-indigo" aria-labelledby="hero-heading">
      {/* Festival background: moving mesh, aurora, orbs, sparkles. */}
      <div aria-hidden="true" className="c53-mesh absolute inset-0 -z-20" />
      {effects && <AnimatedBackground effect="SoftAurora" colors={['#743DE0', '#FF4F81']} tone="light" />}
      {effects && <Blobs colors={['#2357D9', '#FF4F81', '#20D9B5', '#FFD43B']} />}
      {effects && (
        <div aria-hidden="true" className="pointer-events-none absolute inset-0 -z-10">
          {[[8, 18, '#FFD43B'], [22, 80, '#FF4F81'], [46, 10, '#20D9B5'], [64, 88, '#743DE0'], [88, 26, '#FF9F43'], [94, 70, '#2357D9'], [36, 52, '#FFD43B']].map(([x, y, c], i) => (
            <span key={i} className="c53-sparkle absolute h-2 w-2 rounded-full" style={{ left: `${x}%`, top: `${y}%`, background: c, boxShadow: `0 0 12px ${c}`, animationDelay: `${i * -0.7}s` }} />
          ))}
        </div>
      )}

      <div className="container-wide relative z-10 grid items-center gap-8 pb-6 pt-4 sm:pt-6 lg:min-h-[min(calc(100vh-190px),600px)] lg:grid-cols-[minmax(0,0.9fr)_minmax(0,1.1fr)] lg:gap-12">
        <div className="text-center lg:text-left">
          <p className="inline-flex items-center gap-2 rounded-full bg-white px-4 py-1.5 text-sm font-extrabold text-brand-orange shadow-[0_8px_20px_-10px_rgba(255,159,67,0.7)] ring-1 ring-brand-orange/15">
            <Star className={still ? 'h-4 w-4' : 'c53-twirl h-4 w-4'} color="#FF9F43" /> {settings.label}
          </p>
          <Headline still={still} />
          <RotatingPhrase phrases={settings.phrases} still={still} />
          <p className="mt-2 text-lg font-semibold text-brand-indigo/70">{settings.sentence}</p>

          <div className="mt-6 flex flex-wrap items-center justify-center gap-3 lg:justify-start">
            <Magnetic>
              <Link to="/challenges" className="btn-sweep arrow-nudge group inline-flex items-center gap-2 rounded-2xl bg-gradient-to-r from-brand-pink via-brand-orange to-brand-yellow px-6 py-3.5 text-base font-black text-white shadow-[0_16px_34px_-12px_rgba(255,79,129,0.75)] transition hover:-translate-y-0.5">
                <Gamepad2 className="h-5 w-5 transition-transform duration-300 group-hover:-rotate-12 group-hover:scale-125" /> Find My Challenge <ArrowRight className="h-5 w-5" />
              </Link>
            </Magnetic>
            <Link to="/challenges?phase=vote" className="glass-light group inline-flex items-center gap-2 rounded-2xl px-6 py-3.5 text-base font-black text-brand-indigo shadow-[0_14px_30px_-16px_rgba(23,32,68,0.45)] transition hover:-translate-y-0.5">
              <PlayCircle className="h-5 w-5 text-brand-violet transition-transform group-hover:scale-125" /> Watch the Fun
            </Link>
          </div>
          <Link to="/host-a-challenge" className="arrow-nudge group mt-4 inline-flex items-center gap-1.5 text-sm font-bold text-brand-violet hover:underline">
            <Megaphone className="h-4 w-4" /> Host Your Own Challenge <ArrowRight className="h-4 w-4" />
          </Link>

          <ul className="mt-6 grid grid-cols-2 gap-2 sm:grid-cols-4 lg:max-w-xl">
            {BENEFITS.map((b) => (
              <li key={b.t} className="group flex flex-col items-center gap-1.5 rounded-2xl bg-white/80 px-2 py-3 text-center shadow-[0_8px_22px_-14px_rgba(23,32,68,0.4)] ring-1 ring-white backdrop-blur transition hover:-translate-y-1">
                <span className={`grid h-10 w-10 place-items-center rounded-xl transition-transform duration-300 group-hover:scale-110 group-hover:-rotate-6 ${b.cls}`}><b.icon className="h-5 w-5" aria-hidden="true" /></span>
                <span className="text-xs font-extrabold leading-tight">{b.t}</span>
              </li>
            ))}
          </ul>
          {active > 0 && (
            <Link to="/challenges" className="mt-3 inline-flex items-center gap-2 rounded-full bg-brand-indigo px-3.5 py-1.5 text-xs font-extrabold text-white">
              <Zap className="h-3.5 w-3.5 text-brand-yellow" aria-hidden="true" /> {active} challenge{active === 1 ? '' : 's'} open now
            </Link>
          )}
        </div>

        {/* Video stage. Fixed aspect: nothing shifts while the video loads. */}
        <div className="relative mx-auto w-full max-w-[620px] lg:max-w-none lg:pb-8 lg:pt-12">
          <div className="relative aspect-video">
            <div className="c53-parallax absolute inset-0 z-10" data-depth="6">
              <VideoFrame src={src} poster={poster} posterChallenge={posterChallenge} captions={settings.captions} autoplay={settings.autoplay} loop={settings.loop} still={still} title="53 Challenges: people playing, laughing and celebrating" />
            </div>
            {effects && (
              <>
                <Trophy className={`c53-parallax pointer-events-none absolute -bottom-8 -right-4 z-20 h-24 w-24 sm:h-28 sm:w-28 ${still ? '' : 'c53-bob'}`} style={{ '--r': '6deg' }} />
                <Star className="c53-twirl absolute -left-3 -top-4 z-20 h-8 w-8" color="#FFD43B" />
                <Star className="c53-twirl absolute -top-6 right-[30%] z-20 h-6 w-6" color="#20D9B5" style={{ animationDelay: '-2s' }} />
                <Ribbon className="c53-bob absolute -right-6 top-[38%] z-20 hidden h-8 w-20 sm:block" color="#FF4F81" style={{ '--r': '-14deg' }} />
                <Bubble className="c53-bob absolute -left-4 bottom-[18%] z-20 hidden sm:grid" style={{ animationDelay: '-1.2s' }}>😂</Bubble>
                <Bubble className="c53-bob absolute right-[18%] -top-5 z-20 hidden sm:grid" style={{ animationDelay: '-2.4s' }}>🎉</Bubble>
              </>
            )}
            {/* Real challenges as compact chips at the frame's corners: fully
                clickable, touching only the edge of the picture, clear of the
                video controls. */}
            {!small && cards[1] && <MiniCard c={cards[1]} onPlay={setOverride} className={`-left-8 -top-5 hidden lg:block ${still ? '' : 'c53-bob'}`} style={{ '--r': '-3deg' }} />}
            {!small && cards[2] && <MiniCard c={cards[2]} onPlay={setOverride} className={`-right-6 -top-6 hidden xl:block ${still ? '' : 'c53-bob'}`} style={{ '--r': '3deg', animationDelay: '-2s' }} />}
            {!small && cards[0] && <MiniCard c={cards[0]} onPlay={setOverride} className={`-bottom-9 -left-10 hidden 2xl:block ${still ? '' : 'c53-bob'}`} style={{ '--r': '2deg', animationDelay: '-3.5s' }} />}
          </div>
          {/* On smaller screens the cards sit in a row beneath, never over the video. */}
          {cards.length > 0 && (
            <div className="mt-5 flex flex-col items-center gap-2 sm:flex-row sm:flex-wrap sm:justify-center lg:hidden">
              {cards.slice(0, 3).map((c) => <MiniCard key={c.id} c={c} onPlay={setOverride} className="!static !w-full max-w-sm" />)}
            </div>
          )}
        </div>
      </div>
      <Wave fill="#F8FAFF" />
    </section>
  );
}
