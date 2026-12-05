/** "24 Nov 2026" (Australian order, no time). */
export function formatDate(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? '' : d.toLocaleDateString('en-AU', { day: 'numeric', month: 'short', year: 'numeric' });
}

/** "Thu 27 Nov, 11:59 pm AEDT" — date, time and timezone in the visitor's own zone. */
export function formatDateTime(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  // The year too when it isn't this year, so "closes 4 Dec" can't be read as next week.
  const otherYear = d.getFullYear() !== new Date().getFullYear();
  return d.toLocaleString('en-AU', { weekday: 'short', day: 'numeric', month: 'short', ...(otherYear ? { year: 'numeric' } : {}), hour: 'numeric', minute: '2-digit', timeZoneName: 'short' })
    .replace(/\s?(am|pm)/, (m) => m.toLowerCase());
}
