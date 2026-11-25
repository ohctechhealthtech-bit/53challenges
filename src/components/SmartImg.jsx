import { useEffect, useState } from 'react';
import { resized } from '@/lib/img';

/**
 * <img> that loads a lighter copy sized for where it is shown (see
 * lib/img.js) and quietly falls back to the original if that copy fails.
 * `width` is the displayed CSS width in pixels.
 */
export default function SmartImg({ src, width = 640, alt = '', loading = 'lazy', ...rest }) {
  const small = resized(src, width);
  const [current, setCurrent] = useState(small);
  useEffect(() => { setCurrent(resized(src, width)); }, [src, width]);
  if (!src) return null;
  return (
    <img
      src={current}
      alt={alt}
      loading={loading}
      decoding="async"
      onError={() => { if (current !== src) setCurrent(src); }}
      {...rest}
    />
  );
}
