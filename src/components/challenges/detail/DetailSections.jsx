import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, Award, CalendarClock, Check, Clock, Copy, Facebook, Gift, Heart, Mail, MessageCircle, Send, Share2, ShieldCheck, Sparkles, Ticket, Upload, Users, Vote, Wand2, Gavel, PartyPopper, PenLine } from 'lucide-react';
import ChallengeLink from '@/components/challenges/ChallengeLink';
import EntryThumb from '@/components/challenges/EntryThumb';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';
import { Ribbon, Star, Trophy } from '@/components/landing/PlayDecor';
import { Card as ChallengeCard } from '@/components/landing/FeaturedChallenges';
import { formatDate } from '@/lib/viralFormat';
import SmartImg from '@/components/SmartImg';

/* ------------------------------------------------------------------ */

export function SectionTitle({ children, sub, center = false }) {
  return (
    <FadeUp className={center ? 'text-center' : ''}>
      <h2 className="font-heading text-2xl font-extrabold tracking-tight text-brand-indigo sm:text-3xl">{children}</h2>
      {sub && <p className="mt-1 text-brand-indigo/60">{sub}</p>}
    </FadeUp>
  );
}

/** Compact facts: prize, eligibility, deadline, fee, submission type, duration. */
export function InfoStrip({ facts }) {
  const tones = ['bg-brand-yellow/25 text-brand-orange', 'bg-brand-mint/15 text-emerald-700', 'bg-brand-pink/10 text-brand-pink', 'bg-brand-blue/10 text-brand-blue', 'bg-brand-violet/10 text-brand-violet', 'bg-brand-orange/15 text-brand-orange'];
  return (
    <Stagger className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
      {facts.map((f, i) => (
        <StaggerItem key={f.label} className="group rounded-2xl bg-white p-4 shadow-[0_12px_30px_-22px_rgba(23,32,68,0.55)] ring-1 ring-brand-indigo/5 transition hover:-translate-y-1">
          <span className={`grid h-10 w-10 place-items-center rounded-xl transition-transform duration-300 group-hover:-rotate-6 group-hover:scale-110 ${tones[i % tones.length]}`}><f.icon className="h-5 w-5" aria-hidden="true" /></span>
          <p className="mt-3 text-[11px] font-bold uppercase tracking-wider text-brand-indigo/50">{f.label}</p>
          <p className="mt-0.5 text-sm font-extrabold leading-snug text-brand-indigo">{f.value}</p>
        </StaggerItem>
      ))}
    </Stagger>
  );
}

const STEP_ICONS = [Sparkles, PenLine, Upload, Heart, PartyPopper];
const STEP_COLORS = ['from-brand-blue to-brand-violet', 'from-brand-pink to-brand-orange', 'from-brand-mint to-brand-blue', 'from-brand-yellow to-brand-orange', 'from-brand-violet to-brand-pink'];

/** "Ready to Play? Here's How!" — 3 to 5 illustrated steps. */
export function PlaySteps({ steps }) {
  if (!steps.length) return null;
  return (
    <section aria-labelledby="play-heading">
      <SectionTitle sub="Quick and easy. You've got this!"><span id="play-heading">Ready to Play? Here's How!</span></SectionTitle>
      <Stagger as="ol" className={`mt-6 grid gap-4 sm:grid-cols-2 ${steps.length >= 4 ? 'lg:grid-cols-4' : 'lg:grid-cols-3'}`}>
        {steps.map((s, i) => {
          const Icon = STEP_ICONS[i % STEP_ICONS.length];
          return (
            <StaggerItem as="li" key={i} className="overflow-hidden rounded-3xl bg-white shadow-[0_16px_40px_-26px_rgba(23,32,68,0.55)] ring-1 ring-brand-indigo/5">
              {s.image_url ? (
                <div className="relative aspect-[4/3]">
                  <SmartImg width={480} src={s.image_url} alt={`Step ${i + 1}: ${s.title || s.text}`} loading="lazy" decoding="async" className="h-full w-full object-cover" />
                  <span className={`absolute left-3 top-3 grid h-9 w-9 place-items-center rounded-full bg-gradient-to-br ${STEP_COLORS[i % 5]} font-heading font-black text-white shadow`}>{i + 1}</span>
                </div>
              ) : (
                <div className={`grid aspect-[4/3] place-items-center bg-gradient-to-br ${STEP_COLORS[i % 5]}`}>
                  <span className="relative grid h-20 w-20 place-items-center rounded-3xl bg-white/20 text-white backdrop-blur">
                    <Icon className="h-10 w-10" aria-hidden="true" />
                    <span className="absolute -right-2 -top-2 grid h-8 w-8 place-items-center rounded-full bg-white font-heading font-black text-brand-indigo shadow">{i + 1}</span>
                  </span>
                </div>
              )}
              <div className="p-4">
                <p className="font-heading font-extrabold text-brand-indigo">Step {i + 1}{s.title ? ` · ${s.title}` : ''}</p>
                <p className="mt-1 text-sm text-brand-indigo/70">{s.text}</p>
              </div>
            </StaggerItem>
          );
        })}
      </Stagger>
    </section>
  );
}

/** Prizes and awards, only what the record confirms. */
export function PrizeSection({ prize, prizeNote, prizeImage, awards, sponsor }) {
  const hasPrize = !!(prize || prizeNote || prizeImage);
  if (!hasPrize && !awards.length) return null;
  return (
    <section aria-labelledby="prize-heading" className="relative isolate overflow-hidden rounded-[2rem] bg-[linear-gradient(135deg,#FFF3CF_0%,#FFE6D8_55%,#F3EEFF_100%)] p-6 sm:p-10">
      <Trophy className="c53-bob pointer-events-none absolute -right-4 -top-2 hidden h-32 w-32 sm:block" />
      <Star className="c53-twirl pointer-events-none absolute left-6 top-6 h-6 w-6" color="#FF9F43" />
      <Ribbon className="c53-bob pointer-events-none absolute bottom-6 right-[28%] h-6 w-20" color="#FF4F81" style={{ '--r': '8deg' }} />
      <SectionTitle sub="Winners are decided under this challenge's rules. Not every entry wins a prize."><span id="prize-heading" className="gradient-text-live">Play. Compete. Celebrate!</span></SectionTitle>
      <div className={`mt-6 grid gap-5 ${prizeImage ? 'lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]' : ''}`}>
        {prizeImage && <SmartImg width={640} src={prizeImage} alt="The prize" loading="lazy" className="w-full rounded-3xl object-cover shadow-lg" />}
        <div className="space-y-4">
          {hasPrize && (
            <div className="card-lift rounded-3xl bg-white p-5 shadow-[0_18px_40px_-24px_rgba(255,159,67,0.7)]">
              <p className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-brand-orange"><Gift className="h-4 w-4" /> Prize</p>
              {prize && <p className="mt-1 font-heading text-2xl font-black text-brand-indigo">{prize}</p>}
              {prizeNote && <p className="mt-1 text-brand-indigo/70">{prizeNote}</p>}
              {sponsor && <p className="mt-2 text-sm font-semibold text-brand-violet">Sponsored by {sponsor}</p>}
            </div>
          )}
          {awards.length > 0 && (
            <div className="grid gap-3 sm:grid-cols-3">
              {awards.map((a) => (
                <div key={a} className="card-lift rounded-2xl bg-white p-4 text-center shadow-[0_12px_30px_-22px_rgba(23,32,68,0.5)]">
                  <Award className="mx-auto h-7 w-7 text-brand-orange" aria-hidden="true" />
                  <p className="mt-2 text-sm font-extrabold text-brand-indigo">{a}</p>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </section>
  );
}

/** Create -> Submit -> Vote -> Judging -> Celebrate, adapted to this challenge. */
export function Journey({ stages, current }) {
  const at = stages.findIndex((s) => s.key === current);
  return (
    <section aria-labelledby="journey-heading">
      <SectionTitle center sub="Where this challenge is up to."><span id="journey-heading">Your Challenge Journey</span></SectionTitle>
      <ol className="relative mt-8 grid gap-6" style={{ gridTemplateColumns: `repeat(${stages.length}, minmax(0, 1fr))` }}>
        <span aria-hidden="true" className="absolute left-[10%] right-[10%] top-7 h-1.5 rounded-full bg-brand-indigo/10" />
        <span aria-hidden="true" className="absolute left-[10%] top-7 h-1.5 rounded-full bg-gradient-to-r from-brand-blue via-brand-pink to-brand-yellow transition-all duration-1000" style={{ width: at < 0 ? '0%' : `${(at / Math.max(1, stages.length - 1)) * 80}%` }} />
        {stages.map((s, i) => {
          const done = at >= 0 && i < at;
          const now = i === at;
          return (
            <li key={s.key} className="relative z-10 flex flex-col items-center text-center" aria-current={now ? 'step' : undefined}>
              <span className={`grid h-14 w-14 place-items-center rounded-2xl text-white shadow-lg transition ${now ? 'scale-110 bg-gradient-to-br from-brand-pink to-brand-orange ring-4 ring-brand-pink/25' : done ? 'bg-brand-mint' : 'bg-white text-brand-indigo/40 ring-1 ring-brand-indigo/10'}`}>
                {done ? <Check className="h-6 w-6" /> : <s.icon className="h-6 w-6" aria-hidden="true" />}
              </span>
              <p className={`mt-3 text-sm font-extrabold ${now ? 'text-brand-pink' : 'text-brand-indigo'}`}>{s.label}{now ? ' · now' : ''}</p>
              {s.date && <p className="text-xs text-brand-indigo/55">{s.date}</p>}
            </li>
          );
        })}
      </ol>
    </section>
  );
}
Journey.ICONS = { create: Wand2, submit: Upload, vote: Vote, judging: Gavel, celebrate: PartyPopper };

/** See the Fun in Action: approved public entries. */
export function EntriesSection({ challengeId, entries, phase, canVote }) {
  const shown = entries.filter((e) => !['rejected', 'pending', 'blocked'].includes(String(e.moderation_state || e.status || '').toLowerCase())).slice(0, 8);
  if (!shown.length && phase !== 'submit') return null;
  return (
    <section aria-labelledby="fun-heading">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <SectionTitle><span id="fun-heading">See the Fun in Action</span></SectionTitle>
        {shown.length > 0 && <ChallengeLink challengeId={challengeId} path="/vote" className="arrow-nudge inline-flex items-center gap-1.5 rounded-full bg-white px-4 py-2 text-sm font-extrabold text-brand-blue shadow-sm ring-1 ring-brand-indigo/10">See all entries <ArrowRight className="h-4 w-4" /></ChallengeLink>}
      </div>
      {shown.length === 0 ? (
        <FadeUp className="mt-5 rounded-3xl border-2 border-dashed border-brand-violet/30 bg-white/70 p-8 text-center">
          <Sparkles className="mx-auto h-8 w-8 text-brand-violet" aria-hidden="true" />
          <p className="mt-2 font-heading text-xl font-extrabold text-brand-indigo">Be the first to take on this challenge!</p>
        </FadeUp>
      ) : (
        <Stagger className="mt-5 grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4">
          {shown.map((e) => (
            <StaggerItem key={e.id}>
              <div className="card-lift group flex h-full flex-col overflow-hidden rounded-2xl bg-white shadow-[0_12px_30px_-22px_rgba(23,32,68,0.55)] ring-1 ring-brand-indigo/5">
                <ChallengeLink challengeId={challengeId} path={`/vote?entry=${e.id}`} className="block aspect-[4/5] overflow-hidden bg-brand-cloud" tabIndex={-1} aria-hidden="true">
                  <EntryThumb entry={e} className="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105" />
                </ChallengeLink>
                <div className="flex flex-1 flex-col p-3">
                  <p className="truncate text-sm font-extrabold text-brand-indigo">{e.title || 'Untitled entry'}</p>
                  <p className="mt-0.5 line-clamp-2 text-xs text-brand-indigo/60">{e.description || [e.creator_name && `By ${e.creator_name}`, e.state].filter(Boolean).join(' · ') || 'A community entry'}</p>
                  <div className="mt-auto flex items-center justify-between gap-2 pt-3">
                    <ChallengeLink challengeId={challengeId} path={`/vote?entry=${e.id}`} className="inline-flex items-center gap-1 rounded-full bg-brand-indigo px-3 py-1.5 text-xs font-extrabold text-white" aria-label={`View entry: ${e.title || 'untitled entry'}`}>View entry</ChallengeLink>
                    {canVote && <span className="inline-flex shrink-0 items-center gap-1 rounded-full bg-brand-pink/10 px-2 py-1 text-xs font-bold text-brand-pink"><Heart className="h-3.5 w-3.5" /> {Number(e.vote_count) || 0}</span>}
                  </div>
                </div>
              </div>
            </StaggerItem>
          ))}
        </Stagger>
      )}
    </section>
  );
}

/** Rules, eligibility, selection, dates and safety in accessible accordions. */
export function RulesAccordion({ sections }) {
  const list = sections.filter((s) => s.body && (!Array.isArray(s.body) || s.body.length));
  if (!list.length) return null;
  return (
    <section aria-labelledby="rules-heading" id="rules">
      <SectionTitle sub="Please read these before you enter."><span id="rules-heading">Rules, Judging &amp; Safety</span></SectionTitle>
      <Accordion type="multiple" defaultValue={['rules']} className="mt-5 overflow-hidden rounded-3xl bg-white px-5 shadow-[0_16px_40px_-28px_rgba(23,32,68,0.5)] ring-1 ring-brand-indigo/5">
        {list.map((s) => (
          <AccordionItem key={s.key} value={s.key} className="border-brand-indigo/10">
            <AccordionTrigger className="text-left font-heading text-base font-extrabold text-brand-indigo hover:no-underline">
              <span className="flex items-center gap-2"><s.icon className="h-4 w-4 text-brand-violet" aria-hidden="true" /> {s.title}</span>
            </AccordionTrigger>
            <AccordionContent className="text-sm text-brand-indigo/75">
              {Array.isArray(s.body)
                ? <ul className="space-y-1.5">{s.body.map((b) => <li key={b} className="flex gap-2"><Check className="mt-0.5 h-4 w-4 shrink-0 text-brand-mint" /> <span>{b}</span></li>)}</ul>
                : <p>{s.body}</p>}
              {s.links && <p className="mt-2 flex flex-wrap gap-3">{s.links.map((l) => <Link key={l.to} to={l.to} className="font-semibold text-brand-blue hover:underline">{l.label}</Link>)}</p>}
            </AccordionContent>
          </AccordionItem>
        ))}
      </Accordion>
    </section>
  );
}
RulesAccordion.ICONS = { rules: ShieldCheck, eligibility: Users, submission: Upload, winners: Award, voting: Vote, judging: Gavel, prize: Gift, dates: CalendarClock, terms: Ticket, safety: ShieldCheck, clock: Clock };

/** It's More Fun Together! Only share targets that work from a website. */
export function ShareTogether({ url, title, text }) {
  const [copied, setCopied] = useState(false);
  const [canNative, setCanNative] = useState(false);
  const [mobile, setMobile] = useState(false);
  useEffect(() => {
    setCanNative(typeof navigator !== 'undefined' && !!navigator.share);
    setMobile(typeof window !== 'undefined' && window.matchMedia?.('(pointer: coarse)').matches);
  }, []);
  const full = typeof window === 'undefined' ? url : new URL(url, window.location.origin).toString();
  const msg = `${text || `Join me in "${title}" on 53 Challenges!`} ${full}`;
  const btn = 'inline-flex items-center gap-2 rounded-2xl bg-white px-4 py-3 text-sm font-extrabold text-brand-indigo shadow-[0_10px_24px_-16px_rgba(23,32,68,0.5)] ring-1 ring-brand-indigo/5 transition hover:-translate-y-0.5';
  return (
    <section aria-labelledby="share-heading" className="rounded-[2rem] bg-gradient-to-br from-brand-blue to-brand-violet p-6 text-white sm:p-8">
      <h2 id="share-heading" className="font-heading text-2xl font-extrabold sm:text-3xl">It's More Fun Together!</h2>
      <p className="mt-1 text-white/80">Invite your friends and family to play along or cheer you on.</p>
      <div className="mt-5 flex flex-wrap gap-2">
        <a className={btn} href={`https://wa.me/?text=${encodeURIComponent(msg)}`} target="_blank" rel="noopener noreferrer"><MessageCircle className="h-4 w-4 text-emerald-600" /> WhatsApp</a>
        <a className={btn} href={`https://www.facebook.com/sharer/sharer.php?u=${encodeURIComponent(full)}`} target="_blank" rel="noopener noreferrer"><Facebook className="h-4 w-4 text-brand-blue" /> Facebook</a>
        {mobile && <a className={btn} href={`fb-messenger://share/?link=${encodeURIComponent(full)}`}><Send className="h-4 w-4 text-brand-violet" /> Messenger</a>}
        <a className={btn} href={`mailto:?subject=${encodeURIComponent(`Try this: ${title}`)}&body=${encodeURIComponent(msg)}`}><Mail className="h-4 w-4 text-brand-orange" /> Email</a>
        <button type="button" className={btn} onClick={async () => { try { await navigator.clipboard.writeText(full); setCopied(true); setTimeout(() => setCopied(false), 1800); } catch { /* no clipboard */ } }}>
          {copied ? <Check className="h-4 w-4 text-brand-mint" /> : <Copy className="h-4 w-4 text-brand-pink" />} {copied ? 'Link copied' : 'Copy link'}
        </button>
        {canNative && <button type="button" className={btn} onClick={() => navigator.share({ title, text, url: full }).catch(() => {})}><Share2 className="h-4 w-4" /> More…</button>}
      </div>
    </section>
  );
}

/** What's Your Next Challenge? */
export function RelatedChallenges({ list }) {
  if (!list.length) return null;
  return (
    <section aria-labelledby="next-heading">
      <SectionTitle sub="More fun is waiting."><span id="next-heading">What's Your Next Challenge?</span></SectionTitle>
      <Stagger className="mt-6 grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
        {list.map((c) => <StaggerItem key={c.id} className="h-full"><ChallengeCard c={c} /></StaggerItem>)}
      </Stagger>
    </section>
  );
}

/** Compact action bar once the hero is scrolled past. */
export function StickyBar({ show, title, statusText, closes, fee, cta }) {
  return (
    <div aria-hidden={!show} className={`fixed inset-x-0 bottom-0 z-40 transition-transform duration-300 ${show ? 'translate-y-0' : 'translate-y-full'}`}>
      <div className="mx-auto mb-0 flex max-w-[1440px] items-center gap-3 border-t border-brand-indigo/10 bg-white/95 px-4 py-2.5 shadow-[0_-12px_30px_-18px_rgba(23,32,68,0.5)] backdrop-blur sm:mb-3 sm:rounded-2xl sm:border sm:px-5">
        <div className="hidden min-w-0 flex-1 sm:block">
          <p className="truncate font-heading font-extrabold text-brand-indigo">{title}</p>
          <p className="truncate text-xs text-brand-indigo/60">{[statusText, closes && `Closes ${formatDate(closes)}`, fee].filter(Boolean).join(' · ')}</p>
        </div>
        <p className="flex-1 truncate text-xs font-bold text-brand-indigo sm:hidden">{statusText}{closes ? ` · ${formatDate(closes)}` : ''}</p>
        {cta}
      </div>
    </div>
  );
}
