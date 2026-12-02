import { useEffect, useMemo, useRef, useState } from 'react';
import { ArrowDown, ArrowUp, Check, Eye, EyeOff, Home, Loader2, RotateCcw, Upload } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { useSiteSettings, refreshSiteSettings } from '@/hooks/useSiteSettings';
import { HOME_DEFAULTS, HOME_KEYS, HOME_SECTIONS, parseSections, resolveHomepage, serializeSections } from '@/lib/homepageSettings';
import { challengeApi } from '@/lib/challengeApi';
import { challengePhase } from '@/lib/challenges-data';
import HeroVideo from '@/components/landing/HeroVideo';
import { uploadFile } from '@/lib/uploadFile';

const TEXT_KEYS = ['label', 'sentence', 'phrases', 'image', 'video', 'videoMobile', 'captions', 'challengeVideo', 'autoplay', 'loop', 'cards', 'effects', 'announcement', 'announcementLink'];
const isVideoFile = (u) => /^https:\/\/.+\.(mp4|webm|mov|m4v)(\?|$)/i.test(String(u || ''));

async function saveSetting(key, value) {
  const existing = await base44.entities.SiteSetting.filter({ key });
  if (existing.length > 0) await base44.entities.SiteSetting.update(existing[0].id, { value });
  else await base44.entities.SiteSetting.create({ key, value });
}

/** A URL field with an Upload button that puts the file in the site's media storage. */
function MediaField({ label, hint, value, onChange, accept, maxMb }) {
  const ref = useRef(null);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState('');
  const upload = async (file) => {
    if (!file) return;
    setErr('');
    if (maxMb && file.size > maxMb * 1024 * 1024) { setErr(`That file is ${Math.round(file.size / 1048576)} MB. Please compress it to under ${maxMb} MB (web-optimised MP4 or WebM).`); return; }
    setBusy(true);
    try {
      const res = await uploadFile(file);
      const url = res?.file_url || res?.data?.file_url;
      if (!url) throw new Error('Upload failed.');
      onChange(url);
    } catch (e) { setErr(e.message || 'Upload failed.'); }
    setBusy(false);
  };
  return (
    <div className="text-sm">
      <span className="font-semibold">{label}</span>
      <div className="mt-1 flex gap-2">
        <input className="c53-input flex-1" placeholder="https://…" value={value} onChange={(e) => onChange(e.target.value)} />
        <button type="button" onClick={() => ref.current?.click()} disabled={busy} className="inline-flex shrink-0 items-center gap-1.5 rounded-xl border border-border px-3 font-semibold disabled:opacity-50">
          {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Upload className="h-4 w-4" />} Upload
        </button>
        <input ref={ref} type="file" accept={accept} className="hidden" onChange={(e) => { upload(e.target.files?.[0]); e.target.value = ''; }} />
      </div>
      {hint && <span className="mt-1 block text-xs text-muted-foreground">{hint}</span>}
      {err && <span className="mt-1 block text-xs text-destructive" role="alert">{err}</span>}
    </div>
  );
}

/**
 * Admin > Branding > Homepage: the video hero (videos, poster, captions,
 * autoplay/loop, phrases, floating challenges, effects), the announcement,
 * and the order and visibility of the sections, with a live preview of the
 * hero before publishing. Each field is its own site setting (admin-only
 * write; values are validated again when read).
 */
export default function HomepageSettings() {
  const { settings } = useSiteSettings();
  const saved = useMemo(() => {
    const out = {};
    for (const k of TEXT_KEYS) out[k] = String(settings?.[HOME_KEYS[k]] ?? '');
    out.sections = parseSections(settings?.[HOME_KEYS.sections]);
    return out;
  }, [settings]);
  const [draft, setDraft] = useState(saved);
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState('');
  const [challenges, setChallenges] = useState([]);
  useEffect(() => { setDraft(saved); }, [saved]);
  useEffect(() => {
    challengeApi.listChallenges({ status: 'active', limit: 200 })
      .then((r) => setChallenges((r?.challenges || []).map((c) => ({ ...c, phase: challengePhase(c) }))))
      .catch(() => {});
  }, []);

  const set = (k, v) => setDraft((d) => ({ ...d, [k]: v }));
  const phrasesText = draft.phrases ? draft.phrases.split('|').join('\n') : '';
  const cardIds = draft.cards ? draft.cards.split(',').filter(Boolean) : [];
  const withVideo = challenges.filter((c) => isVideoFile(c.intro?.video_url));
  const preview = useMemo(() => {
    const raw = {};
    for (const k of TEXT_KEYS) raw[HOME_KEYS[k]] = draft[k];
    return resolveHomepage(raw);
  }, [draft]);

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
      for (const k of TEXT_KEYS) {
        const v = String(draft[k] || '').trim().slice(0, 255);
        if (v !== saved[k]) await saveSetting(HOME_KEYS[k], v);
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
  const toggle = (k) => (
    <input type="checkbox" checked={draft[k] !== '0'} onChange={(e) => set(k, e.target.checked ? '1' : '0')} />
  );

  return (
    <div className="rounded-2xl border border-border bg-card p-6">
      <h2 className="flex items-center gap-2 font-heading text-xl font-bold"><Home className="h-5 w-5 text-primary" /> Homepage</h2>
      <p className="mt-1 text-sm text-muted-foreground">The video hero, the announcement banner, and which sections show in which order. Featured challenges are starred in All challenges.</p>

      <div className="mt-5 grid gap-6 lg:grid-cols-2">
        <div className="space-y-4">
          <p className="text-sm font-bold uppercase tracking-wider text-muted-foreground">Hero words</p>
          <label className="block text-sm"><span className="font-semibold">Small label</span>
            <input maxLength={60} className="c53-input mt-1" placeholder={HOME_DEFAULTS.label} value={draft.label} onChange={(e) => set('label', e.target.value)} />
          </label>
          <label className="block text-sm"><span className="font-semibold">Supporting sentence</span>
            <input maxLength={90} className="c53-input mt-1" placeholder={HOME_DEFAULTS.sentence} value={draft.sentence} onChange={(e) => set('sentence', e.target.value)} />
          </label>
          <label className="block text-sm"><span className="font-semibold">Rotating phrases</span> <span className="text-xs text-muted-foreground">one per line, short</span>
            <textarea rows={5} className="c53-input mt-1" placeholder={HOME_DEFAULTS.phrases.join('\n')} value={phrasesText} onChange={(e) => set('phrases', e.target.value.split('\n').map((x) => x.replace(/\|/g, '').trim()).filter(Boolean).join('|').slice(0, 255))} />
          </label>
          <p className="text-xs text-muted-foreground">The headline "READY. SET. PLAY!" is part of the design.</p>

          <p className="pt-2 text-sm font-bold uppercase tracking-wider text-muted-foreground">Hero video</p>
          <MediaField label="Promotional video (desktop)" accept="video/mp4,video/webm" maxMb={60} value={draft.video} onChange={(v) => set('video', v)}
            hint="12–18 seconds of real or properly licensed footage, web-optimised MP4/WebM. Do not present promotional footage as participant entries." />
          <MediaField label="Mobile video (optional)" accept="video/mp4,video/webm" maxMb={25} value={draft.videoMobile} onChange={(v) => set('videoMobile', v)} hint="A smaller, lighter version for phones." />
          <MediaField label="Poster / fallback image" accept="image/jpeg,image/png,image/webp" maxMb={5} value={draft.image} onChange={(v) => set('image', v)} hint="Shown immediately, before the video loads, and for reduced-motion or data-saving visitors. Empty = a current challenge image." />
          <MediaField label="Captions (WebVTT, if the video has speech)" accept=".vtt,text/vtt" maxMb={1} value={draft.captions} onChange={(v) => set('captions', v)} />
          <label className="block text-sm"><span className="font-semibold">Or play a challenge's own approved video</span>
            <select className="c53-input mt-1" value={draft.challengeVideo} onChange={(e) => set('challengeVideo', e.target.value)}>
              <option value="">None</option>
              {withVideo.map((c) => <option key={c.id} value={c.id}>{c.theme || c.title}</option>)}
            </select>
            <span className="mt-1 block text-xs text-muted-foreground">{withVideo.length ? 'Used when no promotional video is uploaded.' : 'No live challenge has its own video yet.'}</span>
          </label>
          <div className="flex flex-wrap gap-4 text-sm">
            <label className="flex items-center gap-2">{toggle('autoplay')} Autoplay (always muted)</label>
            <label className="flex items-center gap-2">{toggle('loop')} Loop</label>
            <label className="flex items-center gap-2">{toggle('effects')} Decorative effects</label>
          </div>
        </div>

        <div className="space-y-4">
          <p className="text-sm font-bold uppercase tracking-wider text-muted-foreground">Floating challenges (up to 3)</p>
          <div className="max-h-56 overflow-auto rounded-xl border border-border p-2 text-sm">
            {challenges.length === 0 && <p className="p-2 text-muted-foreground">No live challenges.</p>}
            {challenges.map((c) => {
              const on = cardIds.includes(c.id);
              return (
                <label key={c.id} className="flex items-center gap-2 rounded-lg px-2 py-1.5 hover:bg-muted">
                  <input type="checkbox" checked={on} disabled={!on && cardIds.length >= 3}
                    onChange={(e) => set('cards', (e.target.checked ? [...cardIds, c.id] : cardIds.filter((x) => x !== c.id)).join(','))} />
                  <span className="truncate">{c.theme || c.title}</span>
                </label>
              );
            })}
          </div>
          <p className="text-xs text-muted-foreground">None chosen = the featured and soonest-closing challenges.</p>

          <p className="pt-2 text-sm font-bold uppercase tracking-wider text-muted-foreground">Announcement</p>
          <input maxLength={200} className="c53-input" placeholder="Shown above the hero. Empty = no banner." value={draft.announcement} onChange={(e) => set('announcement', e.target.value)} />
          <input maxLength={255} className="c53-input" placeholder="Link: /challenges or https://…" value={draft.announcementLink} onChange={(e) => set('announcementLink', e.target.value)} />

          <p className="pt-2 text-sm font-bold uppercase tracking-wider text-muted-foreground">Sections below the hero</p>
          <ol className="divide-y divide-border rounded-xl border border-border">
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
          <button type="button" onClick={() => setDraft({ ...draft, sections: parseSections('') })} className="inline-flex items-center gap-1 text-xs font-semibold text-muted-foreground hover:text-foreground"><RotateCcw className="h-3.5 w-3.5" /> Default order</button>
        </div>
      </div>

      <div className="mt-6">
        <p className="text-sm font-semibold">Preview <span className="font-normal text-muted-foreground">· unsaved changes, exactly as visitors will see the hero</span></p>
        <div className="mt-2 max-h-[720px] overflow-auto rounded-2xl border border-border bg-[#F8FAFF]">
          <HeroVideo settings={preview} challenges={challenges} />
        </div>
      </div>

      {error && <p className="mt-4 text-sm text-destructive" role="alert">{error}</p>}
      <button type="button" onClick={publish} disabled={busy} className="mt-5 inline-flex items-center gap-2 rounded-xl bg-primary px-5 py-2.5 text-sm font-bold text-primary-foreground disabled:opacity-50">
        {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : done ? <Check className="h-4 w-4" /> : null} {done ? 'Published' : 'Publish homepage'}
      </button>
    </div>
  );
}
