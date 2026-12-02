import { useEffect, useRef, useState } from 'react';
import { Check, ChevronDown, Film, ImagePlus, Loader2, Plus, Trash2, Upload } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { challengeMediaApi } from '@/lib/challengeMediaApi';
import { cropTo, loadImage, uploadBlob } from '@/lib/imageCrop';
import { uploadFile as uploadClean } from '@/lib/uploadFile';

const IMG_TYPES = ['image/jpeg', 'image/png', 'image/webp', 'image/avif'];
const VID_TYPES = ['video/mp4', 'video/webm', 'video/quicktime'];
const EMPTY = { hero_image: '', card_image: '', mobile_image: '', poster: '', demo_video: '', promo_video: '', captions: '', prize_image: '', image_alt: '', prize_note: '', eligibility: '', duration: '', gallery: [], steps: [] };

/** Validated upload: images are cropped to `size` (w x h) in the browser; videos go up as they are. */
async function uploadFile(file, { kind, size }) {
  if (kind === 'image') {
    if (!IMG_TYPES.includes(file.type)) throw new Error('Use a JPG, PNG, WebP or AVIF image.');
    if (file.size > 8 * 1024 * 1024) throw new Error('Images must be under 8 MB.');
    if (size) {
      const img = await loadImage(file);
      if (img.naturalWidth < size[0] * 0.6) throw new Error(`That image is ${img.naturalWidth}px wide; use one at least ${Math.round(size[0] * 0.6)}px wide.`);
      return uploadBlob(await cropTo(img, size[0], size[1]), `${size[0]}x${size[1]}.jpg`);
    }
  } else if (kind === 'video') {
    if (!VID_TYPES.includes(file.type)) throw new Error('Use an MP4, WebM or MOV video.');
    if (file.size > 80 * 1024 * 1024) throw new Error('Videos must be under 80 MB (compress for the web).');
  } else if (kind === 'captions' && !/\.vtt$/i.test(file.name)) {
    throw new Error('Captions must be a .vtt file.');
  }
  const res = await uploadClean(file);
  const url = res?.file_url || res?.data?.file_url;
  if (!url) throw new Error('Upload failed.');
  return url;
}

function Slot({ label, hint, value, onChange, kind, size, accept }) {
  const ref = useRef(null);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState('');
  const pick = async (file) => {
    if (!file) return;
    setErr(''); setBusy(true);
    try { onChange(await uploadFile(file, { kind, size })); } catch (e) { setErr(e.message); }
    setBusy(false);
  };
  return (
    <div className="rounded-xl border border-border p-3 text-sm">
      <div className="flex items-center justify-between gap-2">
        <span className="font-semibold">{label}</span>
        <div className="flex gap-1">
          {value && <button type="button" onClick={() => onChange('')} className="rounded-md p-1 text-destructive hover:bg-muted" aria-label={`Remove ${label}`}><Trash2 className="h-4 w-4" /></button>}
          <button type="button" onClick={() => ref.current?.click()} disabled={busy} className="inline-flex items-center gap-1 rounded-md border border-border px-2 py-1 text-xs font-semibold disabled:opacity-50">
            {busy ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Upload className="h-3.5 w-3.5" />} Upload
          </button>
          <input ref={ref} type="file" accept={accept} className="hidden" onChange={(e) => { pick(e.target.files?.[0]); e.target.value = ''; }} />
        </div>
      </div>
      {value && kind === 'image' && <img src={value} alt="" className="mt-2 max-h-28 rounded-lg object-cover" />}
      {value && kind === 'video' && <video src={value} controls preload="metadata" className="mt-2 max-h-36 w-full rounded-lg bg-black" />}
      <input className="c53-input mt-2 text-xs" placeholder="https://… (or upload)" value={value} onChange={(e) => onChange(e.target.value)} />
      {hint && <p className="mt-1 text-xs text-muted-foreground">{hint}</p>}
      {err && <p className="mt-1 text-xs text-destructive" role="alert">{err}</p>}
    </div>
  );
}

/**
 * Admin: images, videos, gallery and play steps for one challenge's page,
 * saved to this site (challengeMedia) separately from the challenge record.
 * Shown inside the challenge Edit dialog once the challenge exists.
 */
export default function ChallengeMediaEditor({ challengeId, disabled = false }) {
  const [open, setOpen] = useState(false);
  const [m, setM] = useState(EMPTY);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState('');
  const [err, setErr] = useState('');
  const galleryRef = useRef(null);

  useEffect(() => {
    if (!open || !challengeId) return;
    challengeMediaApi.get(challengeId).then((x) => setM({ ...EMPTY, ...x }));
  }, [open, challengeId]);

  const set = (k, v) => { setM((x) => ({ ...x, [k]: v })); setMsg(''); };
  const save = async () => {
    setBusy(true); setErr(''); setMsg('');
    try { const out = await challengeMediaApi.save(challengeId, m); setM({ ...EMPTY, ...out }); setMsg('Saved. The challenge page uses it straight away.'); } catch (e) { setErr(e.message); }
    setBusy(false);
  };
  const addGallery = async (files) => {
    setErr('');
    for (const f of Array.from(files || []).slice(0, 12 - m.gallery.length)) {
      try { const url = await uploadFile(f, { kind: 'image', size: [1600, 1200] }); setM((x) => ({ ...x, gallery: [...x.gallery, { url, alt: '' }] })); } catch (e) { setErr(e.message); }
    }
  };

  if (!challengeId) return null;
  return (
    <div className="rounded-2xl border border-border">
      <button type="button" onClick={() => setOpen((o) => !o)} className="flex w-full items-center justify-between gap-2 px-4 py-3 text-left" aria-expanded={open}>
        <span className="flex items-center gap-2 font-semibold"><Film className="h-4 w-4 text-primary" /> Page media &amp; play steps</span>
        <ChevronDown className={`h-4 w-4 transition-transform ${open ? 'rotate-180' : ''}`} />
      </button>
      {open && (
        <fieldset disabled={disabled} className="space-y-4 border-t border-border p-4">
          <p className="text-xs text-muted-foreground">
            The image must clearly show the actual activity. Use real or properly licensed media; label illustrative videos as such, and never present promotional footage as participant entries.
          </p>
          <div className="grid gap-3 sm:grid-cols-2">
            <Slot label="Hero image (1920×1080)" kind="image" size={[1920, 1080]} accept={IMG_TYPES.join(',')} value={m.hero_image} onChange={(v) => set('hero_image', v)} hint="Shown large and clean on the challenge page." />
            <Slot label="Listing card image (1200×900)" kind="image" size={[1200, 900]} accept={IMG_TYPES.join(',')} value={m.card_image} onChange={(v) => set('card_image', v)} />
            <Slot label="Mobile image (1080×1350)" kind="image" size={[1080, 1350]} accept={IMG_TYPES.join(',')} value={m.mobile_image} onChange={(v) => set('mobile_image', v)} hint="Optional portrait crop for phones." />
            <Slot label="Video poster (1920×1080)" kind="image" size={[1920, 1080]} accept={IMG_TYPES.join(',')} value={m.poster} onChange={(v) => set('poster', v)} />
            <Slot label="How to Play video (15–30 s)" kind="video" accept={VID_TYPES.join(',')} value={m.demo_video} onChange={(v) => set('demo_video', v)} hint="Shows what to do. A YouTube/Vimeo link also works." />
            <Slot label="Promotional video (optional)" kind="video" accept={VID_TYPES.join(',')} value={m.promo_video} onChange={(v) => set('promo_video', v)} />
            <Slot label="Captions (.vtt) for spoken video" kind="captions" accept=".vtt,text/vtt" value={m.captions} onChange={(v) => set('captions', v)} />
            <Slot label="Prize image" kind="image" size={[1200, 900]} accept={IMG_TYPES.join(',')} value={m.prize_image} onChange={(v) => set('prize_image', v)} hint="Only for a confirmed prize." />
          </div>
          <label className="block text-sm"><span className="font-semibold">Image alternative text</span>
            <input className="c53-input mt-1" maxLength={300} value={m.image_alt} onChange={(e) => set('image_alt', e.target.value)} placeholder="Describe the activity shown in the hero image" />
          </label>
          <div className="grid gap-3 sm:grid-cols-3">
            <label className="block text-sm"><span className="font-semibold">Prize note</span><input className="c53-input mt-1" maxLength={300} value={m.prize_note} onChange={(e) => set('prize_note', e.target.value)} placeholder="Only a confirmed prize" /></label>
            <label className="block text-sm"><span className="font-semibold">Who can enter</span><input className="c53-input mt-1" maxLength={200} value={m.eligibility} onChange={(e) => set('eligibility', e.target.value)} placeholder="e.g. Families across Australia" /></label>
            <label className="block text-sm"><span className="font-semibold">Duration</span><input className="c53-input mt-1" maxLength={80} value={m.duration} onChange={(e) => set('duration', e.target.value)} placeholder="e.g. Up to 53-second video" /></label>
          </div>

          <div>
            <div className="flex items-center justify-between">
              <p className="text-sm font-semibold">Gallery ({m.gallery.length}/12)</p>
              <button type="button" onClick={() => galleryRef.current?.click()} className="inline-flex items-center gap-1 rounded-md border border-border px-2 py-1 text-xs font-semibold"><ImagePlus className="h-3.5 w-3.5" /> Add photos</button>
              <input ref={galleryRef} type="file" multiple accept={IMG_TYPES.join(',')} className="hidden" onChange={(e) => { addGallery(e.target.files); e.target.value = ''; }} />
            </div>
            <div className="mt-2 grid grid-cols-3 gap-2 sm:grid-cols-4">
              {m.gallery.map((g, i) => (
                <div key={g.url} className="rounded-lg border border-border p-1">
                  <img src={g.url} alt="" className="aspect-[4/3] w-full rounded object-cover" />
                  <input className="c53-input mt-1 text-[11px]" placeholder="Alt text" value={g.alt} onChange={(e) => set('gallery', m.gallery.map((x, j) => (j === i ? { ...x, alt: e.target.value } : x)))} />
                  <button type="button" onClick={() => set('gallery', m.gallery.filter((_, j) => j !== i))} className="mt-1 text-[11px] text-destructive">Remove</button>
                </div>
              ))}
            </div>
          </div>

          <div>
            <p className="text-sm font-semibold">Play steps (3–5) <span className="font-normal text-muted-foreground">· empty = built from the challenge's own details</span></p>
            <div className="mt-2 space-y-2">
              {m.steps.map((s, i) => (
                <div key={i} className="grid gap-2 rounded-xl border border-border p-2 sm:grid-cols-[1fr_2fr_auto]">
                  <input className="c53-input" maxLength={60} placeholder={`Step ${i + 1} title`} value={s.title} onChange={(e) => set('steps', m.steps.map((x, j) => (j === i ? { ...x, title: e.target.value } : x)))} />
                  <input className="c53-input" maxLength={240} placeholder="Short instruction" value={s.text} onChange={(e) => set('steps', m.steps.map((x, j) => (j === i ? { ...x, text: e.target.value } : x)))} />
                  <button type="button" onClick={() => set('steps', m.steps.filter((_, j) => j !== i))} className="rounded-md p-2 text-destructive hover:bg-muted" aria-label={`Remove step ${i + 1}`}><Trash2 className="h-4 w-4" /></button>
                  <div className="sm:col-span-3"><Slot label={`Step ${i + 1} picture (optional)`} kind="image" size={[1080, 1080]} accept={IMG_TYPES.join(',')} value={s.image_url || ''} onChange={(v) => set('steps', m.steps.map((x, j) => (j === i ? { ...x, image_url: v } : x)))} /></div>
                </div>
              ))}
              {m.steps.length < 5 && <button type="button" onClick={() => set('steps', [...m.steps, { title: '', text: '', image_url: '' }])} className="inline-flex items-center gap-1 text-sm font-semibold text-primary"><Plus className="h-4 w-4" /> Add step</button>}
            </div>
          </div>

          {err && <p className="text-sm text-destructive" role="alert">{err}</p>}
          <div className="flex items-center gap-3">
            <button type="button" onClick={save} disabled={busy} className="inline-flex items-center gap-2 rounded-xl bg-primary px-4 py-2 text-sm font-bold text-primary-foreground disabled:opacity-50">
              {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Check className="h-4 w-4" />} Save page media
            </button>
            <a href={`/challenges/${challengeId}`} target="_blank" rel="noopener noreferrer" className="text-sm font-semibold text-primary hover:underline">Preview the page ↗</a>
            {msg && <span className="text-sm text-emerald-500">{msg}</span>}
          </div>
        </fieldset>
      )}
    </div>
  );
}
