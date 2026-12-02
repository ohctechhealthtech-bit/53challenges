import { useEffect, useState } from 'react';
import { EyeOff, Loader2, RotateCcw } from 'lucide-react';
import { hiddenApi } from '@/lib/viralApi';
import { clearRequestCache } from '@/lib/requestCache';

/**
 * Shown on a challenge the platform keeps read-only (archived season). Its
 * status cannot change there, so this hides it on this site instead: our
 * server drops it from every public page and refuses entries and votes.
 */
export default function HideOnSiteNotice({ challenge }) {
  const id = challenge?.id;
  const [hidden, setHidden] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    if (!id) return;
    hiddenApi.list()
      .then((rows) => setHidden(rows.some((r) => (r.challengeId || r.challenge_id) === id)))
      .catch(() => setHidden(false));
  }, [id]);

  const toggle = async () => {
    setBusy(true); setError('');
    try {
      if (hidden) await hiddenApi.restore(id);
      else await hiddenApi.hide(id, challenge.title || challenge.theme || '', 'Archived season: read-only on the platform');
      clearRequestCache('challenges:');
      clearRequestCache('native:');
      setHidden(!hidden);
    } catch (e) {
      setError(/not found|404/i.test(e.message)
        ? 'The hide list is not installed yet: run db/008-hidden-challenge.sql and upload the latest server.'
        : e.message);
    }
    setBusy(false);
  };

  return (
    <div className="rounded-xl border border-border bg-muted/60 px-4 py-3 text-sm text-muted-foreground">
      <p>This challenge belongs to an archived season. You can still edit it here, but the platform may refuse the save — if it does, the reason is shown under the form.</p>
      {hidden !== null && (
        <div className="mt-3 flex flex-wrap items-center gap-3">
          {hidden
            ? <span className="inline-flex items-center gap-1.5 font-semibold text-emerald-500"><EyeOff className="h-4 w-4" /> Hidden on this site: not shown publicly, no entries or votes.</span>
            : <span>You can hide it on this site instead.</span>}
          <button type="button" onClick={toggle} disabled={busy} className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-sm font-bold disabled:opacity-50 ${hidden ? 'border border-border text-foreground' : 'bg-destructive text-destructive-foreground'}`}>
            {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : hidden ? <RotateCcw className="h-4 w-4" /> : <EyeOff className="h-4 w-4" />}
            {hidden ? 'Show it again' : 'Hide on this site'}
          </button>
        </div>
      )}
      {error && <p className="mt-2 text-destructive" role="alert">{error}</p>}
    </div>
  );
}
