import { lazy, Suspense, useEffect, useRef, useState } from 'react';
import { useMotion } from '@/components/animations/AnimationProvider';

// Each effect is its own chunk, loaded only when a section using it nears the
// screen, so pages without one never download it.
const EFFECTS = {
  SoftAurora: lazy(() => import('./SoftAurora')),
  WebThreads: lazy(() => import('./WebThreads')),
  ShapeGrid: lazy(() => import('./ShapeGrid')),
  Threads: lazy(() => import('./Threads')),
  Topography: lazy(() => import('./Topography')),
};

const hexToRgb = (hex) => {
  const h = String(hex || '#ffffff').replace('#', '');
  const n = parseInt(h.length === 3 ? h.split('').map((c) => c + c).join('') : h, 16);
  return [((n >> 16) & 255) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255];
};

/**
 * Props per effect, tuned so text stays readable: dark tone for photo/dark
 * heroes, light tone for the site's white sections (softer, lower contrast).
 */
function propsFor(effect, colors, { speed, opacity, small, level }, light) {
  const [a, b] = colors;
  const k = Math.max(0.3, Math.min(1.35, level)) * (light ? 0.85 : 1);
  opacity *= (light ? 0.8 : 1) * Math.min(1.15, 0.85 + level * 0.25);
  switch (effect) {
    case 'SoftAurora':
      return { color1: a, color2: b, speed: 0.45 * speed, brightness: 0.75 * k, scale: 1.6, opacity: 0.85 * opacity, enableMouseInteraction: !small, clickPulse: false, lightMode: light };
    case 'WebThreads':
      return { colors: [a, b], threadCount: small ? 4 : 6, speed: 0.18 * speed, brightness: 0.5 * k, opacity: 0.8 * opacity, mouseInteraction: !small, pulseOnClick: false, dpr: small ? 1 : 1.5, lightMode: light };
    case 'ShapeGrid':
      return { lineColor: light ? 'rgba(15,23,42,0.06)' : 'rgba(255,255,255,0.07)', hoverColor: a, hoverFillColor: a, fillOpacity: 0.12, cellSize: small ? 34 : 44, speed: 0.25 * speed, opacity: 0.9 * opacity, clickCascade: false, dpr: small ? 1 : 1.5 };
    case 'Threads':
      return { color: hexToRgb(a), accentColor: hexToRgb(b), lineCount: small ? 40 : 70, amplitude: 1.2, speed: 0.45 * speed, brightness: 1 * k, opacity: 0.55 * opacity };
    case 'Topography':
      return { color: a, lineCount: small ? 14 : 20, speed: 0.18 * speed, brightness: 0.8 * k, opacity: 0.6 * opacity, mouseInteraction: !small, clickEffect: 'none', dpr: small ? 1 : 1.5, lightMode: light };
    default:
      return {};
  }
}

/**
 * A decorative animated background for one section.
 *
 * Put it as the first child of a `relative isolate overflow-hidden` section.
 * It sits behind the content (z-0, the section's own stacking context, so no
 * negative z-index escapes), never receives clicks, and is hidden from screen
 * readers. Underneath is a static brand gradient, which is all that shows on
 * reduced motion, low-power devices, without WebGL2, or before the effect loads.
 */
export default function AnimatedBackground({ effect, colors = ['#1677C8', '#8B5CF6'], tone = 'dark', className = '', gradient = true }) {
  const prefs = useMotion();
  const box = useRef(null);
  const [near, setNear] = useState(false);
  const Effect = effect ? EFFECTS[effect] : null;
  const live = !!Effect && prefs.backgrounds;

  useEffect(() => {
    if (!live || near) return undefined;
    const el = box.current;
    if (!el || typeof IntersectionObserver === 'undefined') { setNear(true); return undefined; }
    // Start once the browser is idle, so compiling shaders never competes
    // with the first paint or the visitor's first interaction.
    let idle;
    const start = () => {
      const ric = window.requestIdleCallback || ((fn) => setTimeout(fn, 600));
      idle = ric(() => setNear(true), { timeout: 2500 });
    };
    const io = new IntersectionObserver(([e]) => { if (e.isIntersecting) { io.disconnect(); start(); } }, { rootMargin: '200px' });
    io.observe(el);
    return () => {
      io.disconnect();
      if (idle) (window.cancelIdleCallback || clearTimeout)(idle);
    };
  }, [live, near]);

  return (
    <div ref={box} aria-hidden="true" className={`pointer-events-none absolute inset-0 z-0 overflow-hidden ${className}`}>
      {gradient && (
        <div
          className="absolute inset-0"
          style={{ background: `radial-gradient(60% 70% at 20% 20%, ${colors[0]}${tone === 'light' ? '1f' : '33'}, transparent 70%), radial-gradient(55% 60% at 85% 75%, ${colors[1]}${tone === 'light' ? '1a' : '2b'}, transparent 70%)` }}
        />
      )}
      {live && near && (
        <Suspense fallback={null}>
          <div className="absolute inset-0 animate-[c53-fade-in_1.2s_ease-out_both]">
            <Effect {...propsFor(effect, colors, prefs, tone === 'light')} />
          </div>
        </Suspense>
      )}
    </div>
  );
}
