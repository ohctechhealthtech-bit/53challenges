/**
 * D8 — Host Experience Principles.
 * Rules applied: D8.7 (recommended defaults are clearly badged).
 */
export default function RecommendedBadge() {
  return (
    // Solid colours rather than tints: it sits on the white host wizard and on
    // dark photo tiles, and the pale tint was unreadable on both at 10px.
    <span className="inline-flex shrink-0 items-center whitespace-nowrap rounded-full bg-emerald-700 px-2.5 py-1 text-xs font-semibold leading-none text-white shadow-sm">
      Recommended
    </span>
  );
}