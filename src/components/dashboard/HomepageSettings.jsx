import { useEffect, useMemo, useState } from 'react';
import { ArrowDown, ArrowUp, Check, Eye, EyeOff, Home, Loader2, RotateCcw } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { useSiteSettings, refreshSiteSettings } from '@/hooks/useSiteSettings';
import { HOME_DEFAULTS, HOME_KEYS, HOME_SECTIONS, parseSections, serializeSections } from '@/lib/homepageSettings';

const FIELDS = [
  { k: 'headline', label: 'Hero headline', max: 90 },
  { k: 'subheadline', label: 'Animated second line', max: 90 },
  { k: 'description', label: 'Hero description', max: 250, area: true },
  { k: 'image', label: 'Hero photo (https link)', max: 255, hint: 'An authentic photo of people taking part. Leave empty to use a current challenge image.' },
  { k: 'video', label: 'Hero video (https link, optional)', max: 255, hint: 'Plays muted and looped; never for visitors who ask for reduced motion.' },
  { k: 'announcement', label: 'Announcement banner', max: 200, hint: 'Shown above the hero. Empty = no banner.' },
  { k: 'announcementLink', label: 'Announcement link', max: 255, hint: 'A page on this site (/challenges) or an https link.' },
];

async function saveSetting(key, value) {
  const existing = await base44.entities.SiteSetting.filter({ key });
  if (existing.length > 0) await base44.entities.SiteSetting.update(existing[0].id, { value });
  else await base44.entities.SiteSetting.create({ key, value });
}

/**
 * Admin > Branding > Homepage: hero words and media, announcement, and the
 * order and visibility of the homepage sections. Each field is its own site
 * setting. Featured challenges are starred in All challenges; featured viral
 * challenges in the 53 Second Viral tab.
 */
export default function HomepageSettings() {
  const { settings } = useSiteSettings();
  const saved = useMemo(() => {
    const out = {};
    for (const f of FIELDS) out[f.k] = String(settings?.[HOME_KEYS[f.k]] ?? '');
    out.sections = parseSections(settings?.[HOME_KEYS.sections]);
    return out;
  }, [settings]);
  const [draft, setDraft] = useState(saved);
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => { setDraft(saved); }, [saved]);

  const move = (i, dir) => {
    const list = [...draft.sections];
    const j = i + dir;
    if (j < 0 || j >= list.length) return;
    [list[i], list[j]] = [list[j], list[i]];
    setDraft({ ...draft, sections: list });
  };

  const publish = async () => {
    setBusy(true); setError(''); setDone(false);
    try {
      for (const f of FIELDS) {
        const v = String(draft[f.k] || '').trim().slice(0, f.max);
        if (v !== saved[f.k]) await saveSetting(HOME_KEYS[f.k], v);
      }
      const sec = serializeSections(draft.sections);
      if (sec !== serializeSections(saved.sections)) await saveSetting(HOME_KEYS.sections, sec);
      refreshSiteSettings();
      setDone(true);
      setTimeout(() => setDone(false), 2500);
    } catch (e) {
      setError(e?.message || 'Could not save the homepage settings.');
    }
    setBusy(false);
  };

  const label = (key) => HOME_SECTIONS.find((s) => s.key === key)?.label || key;

  return (
    <div className="rounded-2xl border border-border bg-card p-6">
      <h2 className="flex items-center gap-2 font-heading text-xl font-bold"><Home className="h-5 w-5 text-primary" /> Homepage</h2>
      <p className="mt-1 text-sm text-muted-foreground">Hero words and media, the announcement banner, and which sections show in which order. Featured challenges are starred in All challenges.</p>

      <div className="mt-5 grid gap-4 lg:grid-cols-2">
        <div className="space-y-3">
          {FIELDS.map((f) => (
            <label key={f.k} className="block text-sm">
              <span className="font-semibold">{f.label}</span>
              {f.area
                ? <textarea rows={3} maxLength={f.max} className="c53-input mt-1" placeholder={HOME_DEFAULTS[f.k]} value={draft[f.k]} onChange={(e) => setDraft({ ...draft, [f.k]: e.target.value })} />
                : <input maxLength={f.max} className="c53-input mt-1" placeholder={HOME_DEFAULTS[f.k] || ''} value={draft[f.k]} onChange={(e) => setDraft({ ...draft, [f.k]: e.target.value })} />}
              {f.hint && <span className="mt-1 block text-xs text-muted-foreground">{f.hint}</span>}
            </label>
          ))}
        </div>
        <div>
          <p className="text-sm font-semibold">Sections (below the hero)</p>
          <ol className="mt-2 divide-y divide-border rounded-xl border border-border">
            {draft.sections.map((s, i) => (
              <li key={s.key} className={`flex items-center gap-2 px-3 py-2 text-sm ${s.visible ? '' : 'text-muted-foreground'}`}>
                <span className="w-5 text-xs text-muted-foreground">{i + 1}</span>
                <span className="flex-1">{label(s.key)}</span>
                <button type="button" onClick={() => move(i, -1)} disabled={i === 0} className="rounded p-1 hover:bg-muted disabled:opacity-30" aria-label={`Move ${label(s.key)} up`}><ArrowUp className="h-4 w-4" /></button>
                <button type="button" onClick={() => move(i, 1)} disabled={i === draft.sections.length - 1} className="rounded p-1 hover:bg-muted disabled:opacity-30" aria-label={`Move ${label(s.key)} down`}><ArrowDown className="h-4 w-4" /></button>
                <button type="button" onClick={() => setDraft({ ...draft, sections: draft.sections.map((x, j) => (j === i ? { ...x, visible: !x.visible } : x)) })} className="rounded p-1 hover:bg-muted" aria-label={s.visible ? `Hide ${label(s.key)}` : `Show ${label(s.key)}`}>
                  {s.visible ? <Eye className="h-4 w-4" /> : <EyeOff className="h-4 w-4" />}
                </button>
              </li>
            ))}
          </ol>
          <button type="button" onClick={() => setDraft({ ...draft, sections: parseSections('') })} className="mt-2 inline-flex items-center gap-1 text-xs font-semibold text-muted-foreground hover:text-foreground"><RotateCcw className="h-3.5 w-3.5" /> Default order</button>
        </div>
      </div>

      {error && <p className="mt-4 text-sm text-destructive" role="alert">{error}</p>}
      <button type="button" onClick={publish} disabled={busy} className="mt-5 inline-flex items-center gap-2 rounded-xl bg-primary px-5 py-2.5 text-sm font-bold text-primary-foreground disabled:opacity-50">
        {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : done ? <Check className="h-4 w-4" /> : null} {done ? 'Published' : 'Publish homepage'}
      </button>
    </div>
  );
}
