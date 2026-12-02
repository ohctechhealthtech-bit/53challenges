/**
 * A judging / public-vote weight as a whole percentage. Weights are stored as
 * percentages (70, 30), but some older panels hold fractions (0.7, 0.3), so
 * both are read; anything missing falls back to the default given.
 */
export function weightPct(value, fallback) {
  const n = Number(value);
  if (value === null || value === undefined || value === '' || !Number.isFinite(n)) return fallback;
  return Math.round(n > 1 ? n : n * 100);
}
