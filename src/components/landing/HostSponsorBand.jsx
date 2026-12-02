import { Link } from 'react-router-dom';
import { ArrowRight, Megaphone, Handshake, Gavel } from 'lucide-react';
import { Stagger, StaggerItem, FadeUp } from '@/components/animations/entrance';
import { TiltCard } from '@/components/animations/interactive';

const CARDS = [
  { icon: Megaphone, title: 'Host a Challenge', text: 'Turn your idea into an exciting competition. We help with format, judging and promotion.', to: '/host-a-challenge', cta: 'Start hosting', cls: 'from-brand-blue to-brand-violet' },
  { icon: Handshake, title: 'Sponsor a Challenge', text: 'Put your brand behind Australian talent and the moments people share.', to: '/become-a-sponsor', cta: 'Become a sponsor', cls: 'from-brand-pink to-brand-orange' },
  { icon: Gavel, title: 'Become a Judge', text: 'Lend your expertise and help recognise outstanding entries.', to: '/become-a-judge', cta: 'Apply to judge', cls: 'from-brand-mint to-brand-blue' },
];

/** Host or sponsor a challenge: the three ways organisations and experts take part. */
export default function HostSponsorBand() {
  return (
    <section className="bg-brand-cloud py-16 text-brand-indigo sm:py-20" aria-labelledby="host-heading">
      <div className="container-wide">
        <FadeUp>
          <h2 id="host-heading" className="font-heading text-3xl font-extrabold tracking-tight sm:text-4xl">Bring your own challenge to life</h2>
          <p className="mt-2 text-brand-indigo/65">For organisations, brands, communities and experts.</p>
        </FadeUp>
        <Stagger className="mt-8 grid gap-4 md:grid-cols-3">
          {CARDS.map((c) => (
            <StaggerItem key={c.title} className="h-full">
              <TiltCard className="h-full" max={4}>
                <Link to={c.to} className={`group relative flex h-full flex-col overflow-hidden rounded-3xl bg-gradient-to-br ${c.cls} p-6 text-white shadow-[0_24px_50px_-28px_rgba(23,32,68,0.7)]`}>
                  <span aria-hidden="true" className="absolute -right-8 -top-8 h-32 w-32 rounded-full bg-white/15 transition-transform duration-700 group-hover:scale-150" />
                  <c.icon className="relative h-9 w-9 transition-transform duration-500 group-hover:-rotate-12" aria-hidden="true" />
                  <h3 className="relative mt-4 font-heading text-2xl font-extrabold">{c.title}</h3>
                  <p className="relative mt-1 flex-1 text-white/85">{c.text}</p>
                  <span className="arrow-nudge relative mt-5 inline-flex items-center gap-1.5 font-extrabold">{c.cta} <ArrowRight className="h-4 w-4" /></span>
                </Link>
              </TiltCard>
            </StaggerItem>
          ))}
        </Stagger>
      </div>
    </section>
  );
}
