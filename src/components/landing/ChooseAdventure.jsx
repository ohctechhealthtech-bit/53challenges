import { Link } from 'react-router-dom';
import { ArrowRight, Trophy, Heart, Megaphone, Handshake } from 'lucide-react';
import { FadeUp, Stagger, StaggerItem } from '@/components/animations/entrance';
import { TiltCard } from '@/components/animations/interactive';

const PATHS = [
  { icon: Trophy, title: 'Compete', text: 'Discover challenges and show what you can do.', to: '/challenges', cta: 'Find a challenge', grad: 'from-brand-coral to-brand-gold' },
  { icon: Heart, title: 'Watch & Vote', text: 'Support your favourite participants.', to: '/challenges?phase=vote', cta: 'Start voting', grad: 'from-brand-blue to-brand-aqua' },
  { icon: Megaphone, title: 'Host a Challenge', text: 'Turn your idea into an exciting competition.', to: '/host-a-challenge', cta: 'Host yours', grad: 'from-brand-aqua to-brand-blue' },
  { icon: Handshake, title: 'Sponsor & Judge', text: 'Support talent and help recognise achievements.', to: '/sponsors-and-judges', cta: 'Get involved', grad: 'from-brand-gold to-brand-coral' },
];

/** Four ways in, on a light section. */
export default function ChooseAdventure() {
  return (
    <section className="bg-brand-mist pb-16 pt-6 text-brand-night" aria-labelledby="adventure-heading">
      <div className="container-wide">
        <FadeUp>
          <h2 id="adventure-heading" className="font-heading text-3xl font-extrabold tracking-tight sm:text-4xl">Choose your adventure</h2>
          <p className="mt-2 text-brand-night/65">Four ways to be part of 53 Challenges.</p>
        </FadeUp>
        <Stagger className="mt-8 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          {PATHS.map((p) => (
            <StaggerItem key={p.title} className="h-full">
              <TiltCard className="h-full" max={5}>
                <Link to={p.to} className="magic-border group flex h-full flex-col rounded-3xl bg-white p-6 shadow-[0_18px_50px_-30px_rgba(20,11,41,0.45)] transition-shadow hover:shadow-[0_28px_70px_-30px_rgba(8,124,235,0.45)]">
                  <span className={`grid h-14 w-14 place-items-center rounded-2xl bg-gradient-to-br ${p.grad} text-white shadow-lg transition-transform duration-300 group-hover:-rotate-6 group-hover:scale-110`}>
                    <p.icon className="h-7 w-7" aria-hidden="true" />
                  </span>
                  <h3 className="mt-5 font-heading text-xl font-extrabold">{p.title}</h3>
                  <p className="mt-1 flex-1 text-sm text-brand-night/65">{p.text}</p>
                  <span className="arrow-nudge mt-5 inline-flex items-center gap-1.5 text-sm font-bold text-brand-blue">{p.cta} <ArrowRight className="h-4 w-4" /></span>
                </Link>
              </TiltCard>
            </StaggerItem>
          ))}
        </Stagger>
      </div>
    </section>
  );
}
