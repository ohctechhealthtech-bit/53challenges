import { Gamepad2, Laugh, Palette, Swords, HeartHandshake, PartyPopper } from 'lucide-react';
import { Ticker } from '@/components/animations/ambient';

const WORDS = [
  ['PLAY', Gamepad2, 'text-brand-blue'],
  ['LAUGH', Laugh, 'text-brand-pink'],
  ['CREATE', Palette, 'text-brand-orange'],
  ['COMPETE', Swords, 'text-brand-violet'],
  ['CONNECT', HeartHandshake, 'text-emerald-600'],
  ['CELEBRATE', PartyPopper, 'text-brand-orange'],
];

/** PLAY ✦ LAUGH ✦ CREATE ✦ COMPETE ✦ CONNECT ✦ CELEBRATE — slow, pausable, still with reduced motion. */
export default function KeywordStrip() {
  const items = WORDS.map(([w, Icon, cls]) => (
    <span key={w} className="inline-flex items-center gap-3 font-heading text-xl font-black tracking-wide sm:text-2xl">
      <Icon className={`h-6 w-6 ${cls}`} aria-hidden="true" />
      <span className={cls}>{w}</span>
      <span className="text-brand-yellow" aria-hidden="true">✦</span>
    </span>
  ));
  return (
    <div className="border-y border-brand-indigo/5 bg-white/70 py-3 backdrop-blur">
      <Ticker items={items} label="Play, laugh, create, compete, connect, celebrate" speed={45} gap="gap-8 pr-8" className="container-wide" />
    </div>
  );
}
