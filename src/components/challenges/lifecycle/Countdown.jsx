import { useEffect, useRef } from 'react';
import { useCountdown } from '@/lib/lifecycle';

/**
 * Days / hours / minutes / seconds to a moment, against the server's clock.
 * onZero fires once when it reaches zero (the page then asks the server
 * whether the stage has really changed).
 */
export default function Countdown({ target, serverTime, label, onZero, compact = false, tone = 'light' }) {
  const left = useCountdown(target, serverTime);
  const fired = useRef('');
  useEffect(() => {
    if (left?.done && target && fired.current !== target) {
      fired.current = target;
      onZero?.();
    }
  }, [left?.done, target, onZero]);
  if (!left) return null;

  const units = [['days', left.days], ['hours', left.hours], ['mins', left.minutes], ['secs', left.seconds]];
  if (compact) {
    return (
      <span className="tabular-nums" aria-live="off">
        {label ? `${label} ` : ''}
        {left.days > 0 ? `${left.days}d ` : ''}{String(left.hours).padStart(2, '0')}h {String(left.minutes).padStart(2, '0')}m {String(left.seconds).padStart(2, '0')}s
      </span>
    );
  }
  const box = tone === 'dark' ? 'bg-white/10 text-white ring-white/20' : 'bg-white text-stone-900 ring-orange-200';
  return (
    <div role="timer" aria-label={label || 'Countdown'}>
      {label && <p className={`mb-2 text-xs font-bold uppercase tracking-wider ${tone === 'dark' ? 'text-white/80' : 'text-orange-700'}`}>{label}</p>}
      <div className="grid grid-cols-4 gap-2 sm:gap-3">
        {units.map(([name, value]) => (
          <div key={name} className={`rounded-2xl px-2 py-3 text-center shadow-sm ring-1 ${box}`}>
            <div className="font-heading text-2xl font-extrabold tabular-nums sm:text-3xl">{String(value).padStart(2, '0')}</div>
            <div className={`mt-0.5 text-[11px] font-semibold uppercase tracking-wide ${tone === 'dark' ? 'text-white/70' : 'text-stone-500'}`}>{name}</div>
          </div>
        ))}
      </div>
    </div>
  );
}
