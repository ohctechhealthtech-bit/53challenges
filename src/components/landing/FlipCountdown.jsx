import { useEffect, useRef, useState } from 'react';

const UNITS = [['d', 'Days', 86400000], ['h', 'Hrs', 3600000], ['m', 'Min', 60000], ['s', 'Sec', 1000]];

function split(ms) {
  let rest = Math.max(0, ms);
  const out = {};
  for (const [k, , size] of UNITS) { out[k] = Math.floor(rest / size); rest -= out[k] * size; }
  return out;
}

/**
 * Flip-clock countdown to a REAL deadline (the challenge's closing time).
 * Each digit flips as it changes, with a soft glow. Ticks only while on
 * screen; screen readers get one stable sentence instead of a ticking clock.
 */
export default function FlipCountdown({ deadline, label = 'Closes in' }) {
  const ref = useRef(null);
  const end = new Date(deadline).getTime();
  const [now, setNow] = useState(() => Date.now());
  const [visible, setVisible] = useState(false);

  useEffect(() => {
    const el = ref.current;
    if (!el || typeof IntersectionObserver === 'undefined') { setVisible(true); return undefined; }
    const io = new IntersectionObserver(([e]) => setVisible(e.isIntersecting));
    io.observe(el);
    return () => io.disconnect();
  }, []);
  useEffect(() => {
    if (!visible) return undefined;
    setNow(Date.now());
    const id = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, [visible]);

  if (!Number.isFinite(end) || end <= now) return null;
  const t = split(end - now);
  const spoken = `${label} ${t.d} days ${t.h} hours ${t.m} minutes`;
  return (
    <div ref={ref} className="rounded-2xl border border-brand-coral/40 bg-brand-coral/10 px-3 py-2 shadow-[0_0_24px_-6px_rgba(255,82,119,0.55)]">
      <p className="sr-only">{spoken}</p>
      <p aria-hidden="true" className="text-[10px] font-bold uppercase tracking-[0.18em] text-brand-coral">{label}</p>
      <div aria-hidden="true" className="mt-1 flex gap-1.5">
        {UNITS.map(([k, name]) => {
          const v = String(t[k]).padStart(2, '0');
          return (
            <div key={k} className="text-center">
              <div className="relative overflow-hidden rounded-lg bg-brand-night px-1.5 py-1 [perspective:200px]">
                <span key={v} className="c53-flip-in block font-heading text-lg font-extrabold tabular-nums leading-none text-white">{v}</span>
                <span className="absolute inset-x-0 top-1/2 h-px bg-black/40" />
              </div>
              <span className="mt-0.5 block text-[9px] font-semibold uppercase text-white/55">{name}</span>
            </div>
          );
        })}
      </div>
    </div>
  );
}
