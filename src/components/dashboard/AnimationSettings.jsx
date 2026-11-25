import { useEffect, useMemo, useState } from 'react';
import { Check, Loader2, RotateCcw, Sparkles, Undo2 } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { useSiteSettings, refreshSiteSettings } from '@/hooks/useSiteSettings';
import { Switch } from '@/components/ui/switch';
import { INTENSITY, INTENSITY_KEYS, PAGE_GROUPS, PAGE_KEYS, PRESETS, PRESET_KEYS } from '@/lib/animationPresets';
import { DEFAULT_SETTINGS, SETTINGS_KEY, parseSettings, serializeSettings } from '@/lib/animationSettings';
import { supportsWebGL2 } from '@/lib/useMotionPrefs';
import { MotionOverride } from '@/components/animations/AnimationProvider';
import AnimatedBackground from '@/components/animations/backgrounds/AnimatedBackground';
import { FadeUp, Letters } from '@/components/animations/entrance';

const INTENSITY_LABEL = { off: 'Off', subtle: 'Minimal', balanced: 'Standard', immersive: 'Immersive' };

/**
 * Admin > Branding > Animation & Visual Effects.
 *
 * Every control picks from a fixed list (presets, intensities, ranges), and
 * the stored value is validated again when read, so nothing an admin enters
 * here can become code. Changes are previewed live below and only reach the
 * site when published.
 */
export default function AnimationSettings() {
  const { settings } = useSiteSettings();
  const saved = useMemo(() => parseSettings(settings?.[SETTINGS_KEY]), [settings]);
  const [draft, setDraft] = useState(saved);
  const [previewPage, setPreviewPage] = useState('home');
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => { setDraft(saved); }, [saved]);

  const dirty = useMemo(() => serializeSettings(draft) !== serializeSettings(saved), [draft, saved]);
  const set = (patch) => { setDraft((d) => ({ ...d, ...patch })); setDone(false); setError(''); };
  const setPage = (page, preset) => {
    const pages = { ...draft.pages };
    if (!preset || preset === PAGE_GROUPS[page].preset) delete pages[page];
    else pages[page] = preset;
    set({ pages });
  };

  const publish = async (value) => {
    setBusy(true); setError('');
    try {
      const str = serializeSettings(value);
      const existing = await base44.entities.SiteSetting.filter({ key: SETTINGS_KEY });
      if (existing.length > 0) await base44.entities.SiteSetting.update(existing[0].id, { value: str });
      else await base44.entities.SiteSetting.create({ key: SETTINGS_KEY, value: str });
      refreshSiteSettings();
      setDone(true);
      setTimeout(() => setDone(false), 2500);
    } catch (e) {
      setError(e?.message || 'Could not save the animation settings.');
    }
    setBusy(false);
  };

  // Live preview: the draft settings, applied to this box only.
  const osReduced = typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
  const level = draft.enabled ? INTENSITY[draft.intensity] : 0;
  const presetKey = draft.pages[previewPage] || PAGE_GROUPS[previewPage].preset;
  const preset = { key: presetKey, ...PRESETS[presetKey] };
  const previewPrefs = {
    reduced: level === 0,
    gentle: !!osReduced && level > 0,
    level,
    speed: draft.speed,
    opacity: draft.opacity,
    backgrounds: level > 0 && supportsWebGL2(),
    pointerFx: !osReduced && level > 0,
    small: false,
  };
  const previewKey = serializeSettings(draft) + previewPage;

  return (
    <div className="rounded-2xl border border-border bg-card p-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="flex items-center gap-2 font-heading text-xl font-bold"><Sparkles className="h-5 w-5 text-primary" /> Animation &amp; Visual Effects</h2>
          <p className="mt-1 max-w-2xl text-sm text-muted-foreground">
            Backgrounds, entrances and hover effects on the public pages. Sign-in, forms, checkout, dashboards and admin
            stay plain whatever you choose. Visitors whose device asks for reduced motion (for example Windows with
            "Animation effects" off) get a gentle version: fades, colour-shifting text, card glow and a slow aurora,
            but nothing that flies, floats, tilts or scrolls by itself.
          </p>
        </div>
        <label className="flex items-center gap-2 text-sm font-semibold">
          <Switch checked={draft.enabled} onCheckedChange={(v) => set({ enabled: v })} aria-label="Enable animations" />
          {draft.enabled ? 'On' : 'Off'}
        </label>
      </div>

      <fieldset disabled={!draft.enabled} className="mt-6 grid gap-6 disabled:opacity-50 lg:grid-cols-2">
        <div>
          <p className="text-sm font-semibold">Intensity</p>
          <div className="mt-2 grid grid-cols-4 gap-1 rounded-xl bg-muted p-1" role="radiogroup" aria-label="Intensity">
            {INTENSITY_KEYS.map((k) => (
              <button
                key={k}
                type="button"
                role="radio"
                aria-checked={draft.intensity === k}
                onClick={() => set({ intensity: k })}
                className={`rounded-lg px-2 py-1.5 text-xs font-semibold transition ${draft.intensity === k ? 'bg-background shadow' : 'text-muted-foreground hover:text-foreground'}`}
              >
                {INTENSITY_LABEL[k]}
              </button>
            ))}
          </div>

          <label className="mt-5 block text-sm font-semibold" htmlFor="anim-speed">Speed <span className="font-normal text-muted-foreground">({draft.speed.toFixed(2)}×)</span></label>
          <input id="anim-speed" type="range" min="0.5" max="1.5" step="0.05" value={draft.speed} onChange={(e) => set({ speed: Number(e.target.value) })} className="mt-2 w-full accent-[hsl(var(--primary))]" />

          <label className="mt-4 block text-sm font-semibold" htmlFor="anim-opacity">Background strength <span className="font-normal text-muted-foreground">({Math.round(draft.opacity * 100)}%)</span></label>
          <input id="anim-opacity" type="range" min="0.3" max="1" step="0.05" value={draft.opacity} onChange={(e) => set({ opacity: Number(e.target.value) })} className="mt-2 w-full accent-[hsl(var(--primary))]" />

          <label className="mt-5 flex items-center justify-between gap-3 rounded-xl border border-border px-4 py-3 text-sm">
            <span>
              <span className="font-semibold">Animated backgrounds on phones</span>
              <span className="block text-xs text-muted-foreground">Off shows the static gradient on phones, saving battery. Entrances still play.</span>
            </span>
            <Switch checked={draft.mobile} onCheckedChange={(v) => set({ mobile: v })} aria-label="Animated backgrounds on phones" />
          </label>
        </div>

        <div>
          <p className="text-sm font-semibold">Style per page</p>
          <div className="mt-2 divide-y divide-border rounded-xl border border-border">
            {PAGE_KEYS.map((page) => {
              const current = draft.pages[page] || PAGE_GROUPS[page].preset;
              return (
                <div key={page} className="flex items-center justify-between gap-3 px-3 py-2 text-sm">
                  <button type="button" onClick={() => setPreviewPage(page)} className={`text-left hover:underline ${previewPage === page ? 'font-semibold text-primary' : ''}`}>
                    {PAGE_GROUPS[page].label}
                  </button>
                  <select
                    value={current}
                    onChange={(e) => { setPage(page, e.target.value); setPreviewPage(page); }}
                    aria-label={`Style for ${PAGE_GROUPS[page].label}`}
                    className="rounded-lg border border-input bg-background px-2 py-1 text-xs"
                  >
                    {PRESET_KEYS.map((k) => (
                      <option key={k} value={k}>
                        {PRESETS[k].label}{PRESETS[k].background ? ` · ${PRESETS[k].background}` : ''}{k === PAGE_GROUPS[page].preset ? ' (default)' : ''}
                      </option>
                    ))}
                  </select>
                </div>
              );
            })}
          </div>
        </div>
      </fieldset>

      <div className="mt-6">
        <p className="text-sm font-semibold">Live preview <span className="font-normal text-muted-foreground">· {PAGE_GROUPS[previewPage].label}, {preset.label}{osReduced ? ' (your device asks for reduced motion, so you see the gentle version)' : ''}</span></p>
        <MotionOverride value={previewPrefs}>
          <div className="relative isolate mt-2 h-56 overflow-hidden rounded-2xl bg-slate-950 text-white">
            {preset.key !== 'none' && <AnimatedBackground key={previewKey} effect={preset.background} colors={preset.colors} />}
            <div key={`t${previewKey}`} className="relative z-10 flex h-full flex-col items-start justify-center gap-3 px-8">
              <Letters as="p" text="53 Challenges" className="font-heading text-3xl font-extrabold" />
              <FadeUp delay={0.2}><p className="text-sm text-white/75">Entrance, background and button effects as visitors will see them.</p></FadeUp>
              <FadeUp delay={0.35}><span className="btn-sweep inline-flex rounded-xl bg-white px-5 py-2 text-sm font-bold text-slate-900">Enter now</span></FadeUp>
            </div>
          </div>
        </MotionOverride>
      </div>

      {error && <p className="mt-4 text-sm text-destructive" role="alert">{error}</p>}

      <div className="mt-5 flex flex-wrap items-center gap-2">
        <button type="button" disabled={busy || !dirty} onClick={() => publish(draft)} className="inline-flex items-center gap-2 rounded-xl bg-primary px-5 py-2.5 text-sm font-bold text-primary-foreground disabled:opacity-50">
          {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : done ? <Check className="h-4 w-4" /> : null}
          {done ? 'Published' : 'Publish'}
        </button>
        <button type="button" disabled={busy || !dirty} onClick={() => setDraft(saved)} className="inline-flex items-center gap-2 rounded-xl border border-border px-4 py-2.5 text-sm font-semibold disabled:opacity-50">
          <Undo2 className="h-4 w-4" /> Discard changes
        </button>
        <button type="button" disabled={busy} onClick={() => set({ ...DEFAULT_SETTINGS, pages: {} })} className="inline-flex items-center gap-2 rounded-xl border border-border px-4 py-2.5 text-sm font-semibold disabled:opacity-50">
          <RotateCcw className="h-4 w-4" /> Restore defaults
        </button>
        {dirty && <span className="text-xs text-muted-foreground">Unpublished changes</span>}
      </div>
    </div>
  );
}
