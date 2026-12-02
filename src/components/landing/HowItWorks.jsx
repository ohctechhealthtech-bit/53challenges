import { motion } from 'framer-motion';
import { Search, Gamepad2, Swords, PartyPopper } from 'lucide-react';
import { FadeUp, Pop, Stagger, StaggerItem } from '@/components/animations/entrance';
import { useMotion } from '@/components/animations/AnimationProvider';

const STEPS = [
  { icon: Search, title: 'Discover', text: 'Find a challenge that looks like fun for you, your friends or family.', color: 'from-brand-blue to-brand-violet' },
  { icon: Gamepad2, title: 'Play', text: 'Film your entry on your phone and upload it in minutes.', color: 'from-brand-pink to-brand-orange' },
  { icon: Swords, title: 'Compete', text: 'Share it, rally your supporters and see the votes roll in.', color: 'from-brand-mint to-brand-blue' },
  { icon: PartyPopper, title: 'Celebrate', text: 'Winners are announced and inducted into the Hall of Fame.', color: 'from-brand-yellow to-brand-orange' },
];

/** Four steps, with a connecting line that draws itself as the section scrolls in. */
export default function HowItWorks() {
  const { reduced } = useMotion();
  return (
    <section className="bg-brand-cloud py-16 text-brand-indigo sm:py-20" aria-labelledby="how-heading">
      <div className="container-wide">
        <FadeUp className="text-center">
          <h2 id="how-heading" className="font-heading text-3xl font-extrabold tracking-tight sm:text-4xl">How it works</h2>
          <p className="mt-2 font-heading text-lg font-extrabold"><span className="text-brand-blue">Discover</span> → <span className="text-brand-pink">Play</span> → <span className="text-brand-mint">Compete</span> → <span className="text-brand-orange">Celebrate</span></p>
        </FadeUp>
        <div className="relative mt-12">
          <div aria-hidden="true" className="absolute left-[12.5%] right-[12.5%] top-8 hidden h-1 overflow-hidden rounded-full bg-brand-night/5 lg:block">
            <motion.div
              className="h-full origin-left bg-gradient-to-r from-brand-blue via-brand-pink to-brand-yellow"
              initial={reduced ? false : { scaleX: 0 }}
              whileInView={{ scaleX: 1 }}
              viewport={{ once: true, amount: 0.5 }}
              transition={{ duration: 1.4, ease: 'easeOut' }}
            />
          </div>
          <Stagger as="ol" className="grid gap-8 sm:grid-cols-2 lg:grid-cols-4">
            {STEPS.map((s, i) => (
              <StaggerItem as="li" key={s.title} className="relative text-center">
                <Pop delay={i * 0.15} className="relative mx-auto grid h-16 w-16 place-items-center rounded-2xl bg-gradient-to-br text-white shadow-lg">
                  <span className={`absolute inset-0 rounded-2xl bg-gradient-to-br ${s.color}`} aria-hidden="true" />
                  <s.icon className="relative h-7 w-7" aria-hidden="true" />
                </Pop>
                <p className="mt-2 text-xs font-bold uppercase tracking-widest text-brand-night/40">Step {i + 1}</p>
                <h3 className="mt-1 font-heading text-lg font-extrabold">{s.title}</h3>
                <p className="mx-auto mt-1 max-w-[16rem] text-sm text-brand-night/65">{s.text}</p>
              </StaggerItem>
            ))}
          </Stagger>
        </div>
      </div>
    </section>
  );
}
