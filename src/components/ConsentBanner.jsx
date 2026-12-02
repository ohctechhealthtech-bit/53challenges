import { useEffect, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { onConsentChange, readConsent, saveConsent, startAnalyticsIfAllowed } from '@/lib/consent';

/**
 * Asks before any visit measurement. "No thanks" is as prominent as "Accept";
 * until one is chosen nothing is measured. Reopened from the footer.
 */
export default function ConsentBanner() {
  const { pathname } = useLocation();
  const [open, setOpen] = useState(() => readConsent() === null);

  useEffect(() => onConsentChange((record) => setOpen(record === null)), []);
  useEffect(() => { startAnalyticsIfAllowed(pathname); }, [pathname]);

  if (!open) return null;
  return (
    <div role="dialog" aria-live="polite" aria-label="Privacy choices"
      className="fixed inset-x-3 bottom-3 z-[60] mx-auto max-w-3xl rounded-2xl border border-slate-200 bg-white p-4 text-slate-800 shadow-2xl sm:flex sm:items-center sm:gap-4">
      <p className="text-sm leading-relaxed">
        May we measure how the site is used (pages visited, device type)? It helps us improve 53 Challenges.
        Nothing is measured on sign-in, account, entry or payment pages, and you can change your mind any time
        from &ldquo;Privacy choices&rdquo; at the bottom of every page.{' '}
        <Link to="/privacy-policy" className="font-semibold text-blue-700 underline">Privacy policy</Link>
      </p>
      <div className="mt-3 flex shrink-0 gap-2 sm:mt-0">
        <button type="button" onClick={() => saveConsent(false)}
          className="rounded-full border border-slate-300 px-4 py-2 text-sm font-bold text-slate-800 hover:bg-slate-50">
          No thanks
        </button>
        <button type="button" onClick={() => saveConsent(true)}
          className="rounded-full bg-blue-700 px-4 py-2 text-sm font-bold text-white hover:bg-blue-800">
          Accept
        </button>
      </div>
    </div>
  );
}
