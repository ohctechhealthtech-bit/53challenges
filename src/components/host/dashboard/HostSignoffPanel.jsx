/**
 * Challenges made from this host's requests. Each one stays closed to entries
 * and votes until the host confirms the policy checklist, signs with their
 * name and makes it live here (see HostSignoffService on the server).
 */
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { CheckCircle2, Loader2, Rocket, ShieldCheck } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/customSession';
import { clearRequestCache } from '@/lib/requestCache';

async function call(body) {
  try {
    const res = await base44.functions.invoke('hostSignoff', { ...body, session_token: getSessionToken() });
    return res.data;
  } catch (e) {
    const data = e?.response?.data ?? e?.data;
    if (data?.error) return data;
    throw e;
  }
}

function SignoffCard({ item, onLive }) {
  const [ticked, setTicked] = useState({});
  const [name, setName] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const items = item.checklist || [];
  const ready = items.every((i) => ticked[i.key]) && name.trim().length >= 2;

  const signOff = async () => {
    setBusy(true); setError('');
    try {
      const res = await call({ action: 'sign_off', challenge_id: item.challenge_id, confirmed: ticked, signed_name: name.trim() });
      if (res?.error) { setError(res.error); return; }
      // Public lists cache the old "paused" state; drop it so the challenge
      // shows as open straight away.
      clearRequestCache('challenges:');
      clearRequestCache('native:');
      onLive(res.signoff);
    } catch (e) {
      setError(e?.message || 'Could not complete the sign-off. Please try again.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="rounded-2xl border border-amber-500/40 bg-amber-500/5 p-5">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <p className="text-xs font-semibold uppercase tracking-wide text-amber-500">Ready for your sign-off</p>
          <h3 className="mt-1 font-heading text-lg font-bold">{item.challenge_title || 'Your challenge'}</h3>
          <p className="mt-1 text-sm text-muted-foreground">
            We've set up your challenge. It stays closed to entries and votes until you confirm the points below and make it live.
          </p>
        </div>
        <Link to={`/challenges/${item.challenge_id}`} className="text-sm font-semibold text-primary underline underline-offset-2">
          Preview challenge
        </Link>
      </div>

      <fieldset className="mt-4 space-y-2">
        <legend className="sr-only">Policy checklist</legend>
        {items.map((i) => (
          <label key={i.key} className="flex cursor-pointer items-start gap-3 rounded-lg border border-border bg-card p-3 text-sm">
            <input
              type="checkbox"
              className="mt-0.5 h-4 w-4 shrink-0"
              checked={!!ticked[i.key]}
              onChange={(e) => setTicked((t) => ({ ...t, [i.key]: e.target.checked }))}
            />
            <span>{i.label}</span>
          </label>
        ))}
      </fieldset>

      <label className="mt-4 block text-sm">
        <span className="font-medium">Type your full name to sign</span>
        <input className="c53-input mt-1" value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" />
      </label>

      {error && <p className="mt-3 rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive" role="alert">{error}</p>}

      <button
        type="button"
        onClick={signOff}
        disabled={!ready || busy}
        className="mt-4 inline-flex items-center gap-2 rounded-xl bg-orange-600 px-5 py-2.5 text-sm font-bold text-white transition hover:bg-orange-700 disabled:cursor-not-allowed disabled:opacity-50"
      >
        {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Rocket className="h-4 w-4" />}
        Sign off and go live
      </button>
      {!ready && <p className="mt-2 text-xs text-muted-foreground">Tick every point and type your name to continue.</p>}
    </div>
  );
}

export default function HostSignoffPanel() {
  const [items, setItems] = useState([]);
  const [loaded, setLoaded] = useState(false);

  useEffect(() => {
    let active = true;
    call({ action: 'list' })
      .then((res) => { if (active) setItems(res?.challenges || []); })
      .catch(() => {})
      .finally(() => { if (active) setLoaded(true); });
    return () => { active = false; };
  }, []);

  if (!loaded || items.length === 0) return null;

  const markLive = (signoff) =>
    setItems((list) => list.map((i) => (i.challenge_id === signoff?.challenge_id ? { ...i, ...signoff } : i)));

  return (
    <section className="mb-6 space-y-4" aria-label="Challenges to sign off">
      {items.map((item) => (item.status === 'live' ? (
        <div key={item.challenge_id} className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-emerald-500/30 bg-emerald-500/5 p-4 text-sm">
          <span className="flex items-center gap-2">
            <CheckCircle2 className="h-4 w-4 text-emerald-500" />
            <strong>{item.challenge_title || 'Your challenge'}</strong> is live
            {item.signed_name ? <span className="text-muted-foreground">· signed off by {item.signed_name}{item.signed_at ? ` on ${new Date(item.signed_at).toLocaleDateString('en-AU')}` : ''}</span> : null}
          </span>
          <Link to={`/challenges/${item.challenge_id}`} className="font-semibold text-primary underline underline-offset-2">View challenge</Link>
        </div>
      ) : (
        <SignoffCard key={item.challenge_id} item={item} onLive={markLive} />
      )))}
      <p className="flex items-center gap-1.5 text-xs text-muted-foreground">
        <ShieldCheck className="h-3.5 w-3.5" /> Your sign-off is recorded with your name and the time.
      </p>
    </section>
  );
}
