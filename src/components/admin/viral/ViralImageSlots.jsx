import { useRef, useState } from 'react';
import { Copy, Check, Loader2, Sparkles, Upload, Wand2 } from 'lucide-react';
import { base44 } from '@/api/base44Client';
import { VIRAL_FORMATS } from '@/lib/viralApi';
import { cropTo, loadImage, uploadBlob } from '@/lib/imageCrop';

function CopyButton({ text }) {
  const [done, setDone] = useState(false);
  return (
    <button
      type="button"
      onClick={async () => { await navigator.clipboard?.writeText(text || ''); setDone(true); setTimeout(() => setDone(false), 1500); }}
      className="inline-flex items-center gap-1 rounded-md border border-border px-2 py-1 text-[11px] font-semibold"
    >
      {done ? <Check className="h-3 w-3" /> : <Copy className="h-3 w-3" />} {done ? 'Copied' : 'Copy prompt'}
    </button>
  );
}

/** Tries the platform's image generator; returns an image URL or throws. */
async function generate(prompt) {
  const gen = base44.integrations?.Core?.GenerateImage;
  if (!gen) throw new Error('AI image generation is not available here. Use the prompt in your image tool and upload the result.');
  const res = await gen({ prompt });
  const url = res?.url || res?.data?.url || res?.file_url;
  if (!url) throw new Error('The image generator returned nothing. Upload an image instead.');
  return url;
}

/**
 * The five promotional formats of one challenge. One source image (uploaded
 * or generated) is cropped to every format at once around a focal point the
 * admin can move; any single format can then be replaced on its own.
 */
export default function ViralImageSlots({ prompts, images, onPrompts, onImages, alt, onAlt }) {
  const fileRef = useRef(null);
  const one = useRef({});
  const [busy, setBusy] = useState('');
  const [error, setError] = useState('');
  const [focus, setFocus] = useState({ x: 0.5, y: 0.5 });
  const [source, setSource] = useState(null);

  const cropAll = async (img, keys = VIRAL_FORMATS.map((f) => f.key)) => {
    const next = { ...images };
    for (const f of VIRAL_FORMATS.filter((x) => keys.includes(x.key))) {
      setBusy(`Cropping ${f.label}…`);
      const blob = await cropTo(img, f.w, f.h, focus);
      next[f.key] = await uploadBlob(blob, `${f.key}-${f.w}x${f.h}.jpg`);
    }
    onImages(next);
  };

  const fromFile = async (file, keys) => {
    if (!file) return;
    setError('');
    try {
      setBusy('Reading image…');
      const img = await loadImage(file);
      if (img.naturalWidth < 1080) throw new Error(`That image is only ${img.naturalWidth}px wide; use one at least 1920px wide for sharp banners.`);
      setSource(img);
      await cropAll(img, keys);
    } catch (e) {
      setError(e.message);
    }
    setBusy('');
  };

  const fromAI = async () => {
    setError('');
    try {
      setBusy('Generating image…');
      const url = await generate(prompts.hero);
      const img = await loadImage(url);
      setSource(img);
      await cropAll(img);
    } catch (e) {
      setError(e.message);
    }
    setBusy('');
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2">
        <button type="button" onClick={() => fileRef.current?.click()} disabled={!!busy} className="inline-flex items-center gap-2 rounded-xl bg-primary px-4 py-2 text-sm font-bold text-primary-foreground disabled:opacity-50">
          <Upload className="h-4 w-4" /> Upload one image → all formats
        </button>
        <button type="button" onClick={fromAI} disabled={!!busy} className="inline-flex items-center gap-2 rounded-xl border border-border px-4 py-2 text-sm font-semibold disabled:opacity-50">
          <Sparkles className="h-4 w-4" /> Generate with AI (if available)
        </button>
        {source && (
          <button type="button" onClick={async () => { setBusy('Re-cropping…'); try { await cropAll(source); } catch (e) { setError(e.message); } setBusy(''); }} disabled={!!busy} className="inline-flex items-center gap-2 rounded-xl border border-border px-4 py-2 text-sm font-semibold disabled:opacity-50">
            <Wand2 className="h-4 w-4" /> Re-crop with focus point
          </button>
        )}
        <input ref={fileRef} type="file" accept="image/jpeg,image/png,image/webp" className="hidden" onChange={(e) => { fromFile(e.target.files?.[0]); e.target.value = ''; }} />
        {busy && <span className="inline-flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" /> {busy}</span>}
      </div>

      <div className="grid gap-3 sm:grid-cols-2">
        <label className="text-xs font-semibold">Focus across (where the action is, left → right)
          <input type="range" min="0" max="1" step="0.05" value={focus.x} onChange={(e) => setFocus((f) => ({ ...f, x: Number(e.target.value) }))} className="w-full" />
        </label>
        <label className="text-xs font-semibold">Focus down (top → bottom)
          <input type="range" min="0" max="1" step="0.05" value={focus.y} onChange={(e) => setFocus((f) => ({ ...f, y: Number(e.target.value) }))} className="w-full" />
        </label>
      </div>
      {error && <p className="text-sm text-destructive" role="alert">{error}</p>}

      <label className="block text-sm font-semibold" htmlFor="viral-alt">Alternative text (describes the activity in the image)</label>
      <input id="viral-alt" className="c53-input" value={alt || ''} onChange={(e) => onAlt(e.target.value)} />

      <div className="grid gap-4 lg:grid-cols-2">
        {VIRAL_FORMATS.map((f) => (
          <div key={f.key} className="rounded-xl border border-border p-3">
            <div className="flex items-center justify-between gap-2">
              <p className="text-sm font-semibold">{f.label} <span className="font-normal text-muted-foreground">{f.w}×{f.h}</span></p>
              <div className="flex gap-1">
                <CopyButton text={prompts?.[f.key]} />
                <button type="button" onClick={() => one.current[f.key]?.click()} disabled={!!busy} className="inline-flex items-center gap-1 rounded-md border border-border px-2 py-1 text-[11px] font-semibold">
                  <Upload className="h-3 w-3" /> Replace
                </button>
                <input ref={(el) => { one.current[f.key] = el; }} type="file" accept="image/jpeg,image/png,image/webp" className="hidden" onChange={(e) => { fromFile(e.target.files?.[0], [f.key]); e.target.value = ''; }} />
              </div>
            </div>
            <div className="mt-2 overflow-hidden rounded-lg bg-muted" style={{ aspectRatio: `${f.w} / ${f.h}`, maxHeight: 260 }}>
              {images?.[f.key]
                ? <img src={images[f.key]} alt="" className="h-full w-full object-cover" loading="lazy" />
                : <div className="grid h-full place-items-center p-4 text-center text-xs text-muted-foreground">No image yet. Not shown publicly until the hero, card and share images are in.</div>}
            </div>
            <textarea
              rows={3}
              className="c53-input mt-2 text-xs"
              aria-label={`${f.label} image prompt`}
              value={prompts?.[f.key] || ''}
              onChange={(e) => onPrompts({ ...prompts, [f.key]: e.target.value })}
            />
          </div>
        ))}
      </div>
    </div>
  );
}
