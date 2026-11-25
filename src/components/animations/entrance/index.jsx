/**
 * Scroll-triggered entrances. Each plays once when it comes into view and
 * never hides content again on scroll back. With reduced motion (OS or admin)
 * they render the plain element, fully visible: nothing can be left hidden.
 *
 * Text effects (Letters, WordFade, BubbleWords) keep the real text in an
 * sr-only span and hide the animated pieces (aria-label is ignored on plain
 * spans, so it is not used), so the heading is read
 * once as a phrase, not letter by letter.
 */
import { motion } from 'framer-motion';
import { useMotion } from '@/components/animations/AnimationProvider';
import { EASE } from '@/lib/motion';

const VIEW = { once: true, amount: 0.2, margin: '0px 0px -8% 0px' };

// Distances (x/y) and starting scale grow with the admin's intensity, so
// Immersive moves noticeably more than Subtle.
function amplify(from, level) {
  const k = Math.max(0.5, Math.min(1.5, level || 1));
  const out = { ...from };
  if (typeof out.x === 'number') out.x *= k;
  if (typeof out.y === 'number') out.y *= k;
  if (typeof out.scale === 'number') out.scale = 1 - (1 - out.scale) * k;
  return out;
}

function Animated({ as = 'div', from, to, delay = 0, duration = 0.6, className, children, ...rest }) {
  const { reduced, speed, level } = useMotion();
  if (reduced) {
    const Tag = as;
    return <Tag className={className} {...rest}>{children}</Tag>;
  }
  const M = motion[as] || motion.div;
  return (
    <M
      className={className}
      initial={amplify(from, level)}
      whileInView={to}
      viewport={VIEW}
      transition={{ duration: duration / speed, delay: delay / speed, ease: EASE.out }}
      {...rest}
    >
      {children}
    </M>
  );
}

export const Reveal = (p) => <Animated from={{ opacity: 0, y: 32, filter: 'blur(6px)' }} to={{ opacity: 1, y: 0, filter: 'blur(0px)' }} duration={0.75} {...p} />;
export const FadeUp = (p) => <Animated from={{ opacity: 0, y: 22 }} to={{ opacity: 1, y: 0 }} {...p} />;
export const SlideIn = ({ direction = 'left', ...p }) => (
  <Animated from={{ opacity: 0, x: direction === 'left' ? -48 : 48 }} to={{ opacity: 1, x: 0 }} duration={0.7} {...p} />
);
export const FlipIn = (p) => (
  <Animated from={{ opacity: 0, rotateX: -35, y: 20, transformPerspective: 800 }} to={{ opacity: 1, rotateX: 0, y: 0 }} duration={0.7} {...p} />
);
export const Pop = (p) => (
  <Animated from={{ opacity: 0, scale: 0.6 }} to={{ opacity: 1, scale: 1 }} duration={0.5} {...p} />
);
export const ImageReveal = ({ className = '', children, ...p }) => (
  <Animated
    className={`overflow-hidden ${className}`}
    from={{ opacity: 0, clipPath: 'inset(12% 12% 12% 12% round 24px)', scale: 1.06 }}
    to={{ opacity: 1, clipPath: 'inset(0% 0% 0% 0% round 24px)', scale: 1 }}
    duration={0.9}
    {...p}
  >
    {children}
  </Animated>
);

/** Children appear one after another (cards, lists). */
export function Stagger({ as = 'div', className, children, gap = 0.08 }) {
  const { reduced, speed } = useMotion();
  if (reduced) {
    const Tag = as;
    return <Tag className={className}>{children}</Tag>;
  }
  const M = motion[as] || motion.div;
  return (
    <M
      className={className}
      initial="hidden"
      whileInView="show"
      viewport={VIEW}
      variants={{ hidden: {}, show: { transition: { staggerChildren: gap / speed } } }}
    >
      {children}
    </M>
  );
}

/** One item inside <Stagger>. */
export function StaggerItem({ as = 'div', className, children }) {
  const { reduced, speed, level } = useMotion();
  if (reduced) {
    const Tag = as;
    return <Tag className={className}>{children}</Tag>;
  }
  const M = motion[as] || motion.div;
  return (
    <M
      className={className}
      variants={{
        hidden: amplify({ opacity: 0, y: 24, scale: 0.97 }, level),
        show: { opacity: 1, y: 0, scale: 1, transition: { duration: 0.55 / speed, ease: EASE.out } },
      }}
    >
      {children}
    </M>
  );
}

function SplitText({ text, by, as = 'span', className, item, gap }) {
  const { reduced, speed } = useMotion();
  const Tag = as;
  const str = String(text ?? '');
  if (reduced || !str) return <Tag className={className}>{str}</Tag>;
  const parts = str.split(/(\s+)/);
  const piece = (p, key) => <motion.span key={key} className="inline-block will-change-transform" variants={item}>{p}</motion.span>;
  return (
    <Tag className={className}>
      <span className="sr-only">{str}</span>
      <motion.span
        aria-hidden="true"
        className="inline"
        initial="hidden"
        whileInView="show"
        viewport={VIEW}
        variants={{ hidden: {}, show: { transition: { staggerChildren: gap / speed } } }}
      >
        {/* Letters of one word stay in one unbreakable box, so a line can
            only wrap between words. */}
        {parts.map((p, i) => {
          if (!p || /^\s+$/.test(p)) return <span key={i}>{p}</span>;
          if (by !== 'letter') return piece(p, i);
          return (
            <span key={i} className="inline-block whitespace-nowrap">
              {Array.from(p).map((ch, j) => piece(ch, j))}
            </span>
          );
        })}
      </motion.span>
    </Tag>
  );
}

/** Short, high-impact headings: letters rise in. */
export const Letters = ({ text, as = 'span', className }) => (
  <SplitText text={text} by="letter" as={as} className={className} gap={0.025}
    item={{ hidden: { opacity: 0, y: '0.5em' }, show: { opacity: 1, y: 0, transition: { duration: 0.5, ease: EASE.out } } }} />
);

/** Storytelling lines and testimonials: words fade in. */
export const WordFade = ({ text, as = 'span', className }) => (
  <SplitText text={text} by="word" as={as} className={className} gap={0.05}
    item={{ hidden: { opacity: 0, filter: 'blur(4px)' }, show: { opacity: 1, filter: 'blur(0px)', transition: { duration: 0.6 } } }} />
);

/** Promotional headlines: words bubble up with a little bounce. */
export const BubbleWords = ({ text, as = 'span', className }) => (
  <SplitText text={text} by="word" as={as} className={className} gap={0.07}
    item={{ hidden: { opacity: 0, scale: 0.4, y: 12 }, show: { opacity: 1, scale: 1, y: 0, transition: { type: 'spring', stiffness: 380, damping: 18 } } }} />
);
