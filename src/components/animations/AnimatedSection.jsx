import { useMotion } from '@/components/animations/AnimationProvider';
import AnimatedBackground from '@/components/animations/backgrounds/AnimatedBackground';
import { HeroFlare } from '@/components/animations/ambient';

/**
 * A section with its page's background effect behind the content.
 *
 *   <AnimatedSection page="explore" className="py-16">…</AnimatedSection>
 *
 * The effect, colours and intensity come from the page's preset (see
 * animationPresets.js), which an admin can change. `effect` overrides the
 * preset's background for one section; `effect={null}` keeps only the
 * gradient. `tone="light"` for white sections, `"dark"` (default) for dark
 * or photo ones. The section is its own stacking context (isolate), so the
 * background can never cover content or catch clicks outside it.
 */
export default function AnimatedSection({
  page, effect, tone = 'dark', flare = false, as: Tag = 'section', className = '', children, ...rest
}) {
  const { presetFor } = useMotion();
  const preset = presetFor(page);
  const bg = effect === undefined ? preset.background : effect;
  return (
    <Tag className={`relative isolate overflow-hidden ${className}`} {...rest}>
      {preset.key !== 'none' && <AnimatedBackground effect={bg} colors={preset.colors} tone={tone} />}
      {flare && preset.key !== 'none' && <HeroFlare colors={preset.colors} />}
      <div className="relative z-10">{children}</div>
    </Tag>
  );
}
