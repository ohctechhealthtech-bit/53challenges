/**
 * Decorative celebration graphics for the bright homepage: trophy, stars,
 * ribbons, reaction bubbles, colour blobs and section waves. All are
 * aria-hidden, ignore the pointer, and use CSS animations that stop under
 * reduced motion (see the c53-* rules in index.css).
 */

export function Trophy({ className = '', style }) {
  return (
    <svg viewBox="0 0 120 130" aria-hidden="true" className={`pointer-events-none drop-shadow-[0_12px_24px_rgba(255,159,67,0.45)] ${className}`} style={style}>
      <defs>
        <linearGradient id="tg-cup" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#FFE88A" /><stop offset=".45" stopColor="#FFD43B" /><stop offset="1" stopColor="#FF9F43" />
        </linearGradient>
        <linearGradient id="tg-shine" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" stopColor="#fff" stopOpacity="0" /><stop offset=".5" stopColor="#fff" stopOpacity=".85" /><stop offset="1" stopColor="#fff" stopOpacity="0" />
        </linearGradient>
        <clipPath id="tg-clip"><path d="M30 12h60v30c0 22-13 38-30 38S30 64 30 42z" /></clipPath>
      </defs>
      <path d="M30 20H14c0 18 8 28 20 30M90 20h16c0 18-8 28-20 30" fill="none" stroke="url(#tg-cup)" strokeWidth="7" strokeLinecap="round" />
      <path d="M30 12h60v30c0 22-13 38-30 38S30 64 30 42z" fill="url(#tg-cup)" />
      <rect className="c53-trophy-shine" x="-40" y="0" width="30" height="90" fill="url(#tg-shine)" clipPath="url(#tg-clip)" transform="skewX(-18)" />
      <path d="M53 80h14v16H53z" fill="#FF9F43" />
      <rect x="38" y="96" width="44" height="12" rx="3" fill="url(#tg-cup)" />
      <rect x="30" y="108" width="60" height="12" rx="4" fill="#743DE0" />
      <path d="M60 28l4.5 9 10 1.5-7.2 7 1.7 10-9-4.7-9 4.7 1.7-10-7.2-7 10-1.5z" fill="#fff" opacity=".9" />
    </svg>
  );
}

export function Star({ className = '', color = '#FFD43B', style }) {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true" className={`pointer-events-none ${className}`} style={style}>
      <path d="M12 1.5l2.9 6.6 7.1.7-5.4 4.8 1.6 7-6.2-3.7-6.2 3.7 1.6-7L2 8.8l7.1-.7z" fill={color} />
    </svg>
  );
}

export function Ribbon({ className = '', color = '#FF4F81', style }) {
  return (
    <svg viewBox="0 0 80 30" aria-hidden="true" className={`pointer-events-none ${className}`} style={style}>
      <path d="M2 20 C 14 2, 26 2, 38 15 S 62 28, 78 8" fill="none" stroke={color} strokeWidth="6" strokeLinecap="round" />
    </svg>
  );
}

export function Bubble({ children, className = '', style }) {
  return (
    <span aria-hidden="true" className={`pointer-events-none grid h-11 w-11 place-items-center rounded-full bg-white text-xl shadow-[0_10px_25px_-10px_rgba(23,32,68,0.45)] ${className}`} style={style}>
      {children}
    </span>
  );
}

/** Soft colour shapes drifting behind a section. */
export function Blobs({ colors = ['#743DE0', '#FF4F81', '#20D9B5', '#FFD43B'] }) {
  const pos = [['-8%', '-12%'], ['62%', '-18%'], ['70%', '55%'], ['-6%', '60%']];
  return (
    <div aria-hidden="true" className="pointer-events-none absolute inset-0 -z-10 overflow-hidden">
      {colors.map((c, i) => (
        <span
          key={c}
          className="c53-drift absolute h-[34vmax] w-[34vmax] rounded-full opacity-[0.18] blur-3xl"
          style={{ background: c, left: pos[i % 4][0], top: pos[i % 4][1], animationDelay: `${i * -5}s` }}
        />
      ))}
    </div>
  );
}

/**
 * A curved wave joining two sections: `bg` is the colour of the section
 * above, `fill` the colour of the section below.
 */
export function Wave({ fill = '#F8FAFF', bg = 'transparent', flip = false, className = '' }) {
  return (
    <div aria-hidden="true" className={`pointer-events-none relative z-10 -mb-px h-12 w-full overflow-hidden sm:h-16 ${className}`} style={{ background: bg }}>
      <svg viewBox="0 0 1440 80" preserveAspectRatio="none" className={`c53-wave absolute inset-0 h-full w-[200%] ${flip ? '-scale-x-100' : ''}`}>
        <path d="M0 40 C 180 80 360 0 540 32 S 900 80 1080 36 S 1260 0 1440 40 L 2880 40 V 80 H 0 Z" fill={fill} />
        <path d="M1440 40 C 1620 80 1800 0 1980 32 S 2340 80 2520 36 S 2700 0 2880 40 V 80 H 1440 Z" fill={fill} />
      </svg>
    </div>
  );
}
