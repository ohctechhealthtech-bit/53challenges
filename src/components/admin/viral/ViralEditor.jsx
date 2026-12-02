import { useRef, useState } from 'react';
import { Check, Copy, Link2, Loader2, Plus, Trash2, Upload } from 'lucide-react';
import { viralApi } from '@/lib/viralApi';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import { cropTo, loadImage, uploadBlob } from '@/lib/imageCrop';
import ViralImageSlots from '@/components/admin/viral/ViralImageSlots';

const lines = (arr) => (arr || []).join('\n');
const unlines = (s) => String(s || '').split('\n').map((x) => x.trim()).filter(Boolean);

function Field({ label, children, hint }) {
  return (
    <label className="block text-sm">
      <span className="font-semibold">{label}</span>
      {hint && <span className="ml-1 text-xs text-muted-foreground">{hint}</span>}
      <div className="mt-1">{children}</div>
    </label>
  );
}

function StepRow({ step, i, onChange, onRemove }) {
  const ref = useRef(null);
  const [busy, setBusy] = useState(false);
  const [copied, setCopied] = useState(false);
  const upload = async (file) => {
    if (!file) return;
    setBusy(true);
    try {
      const img = await loadImage(file);
      const url = await uploadBlob(await cropTo(img, 1080, 1080), `step-${i + 1}.jpg`);
      onChange({ ...step, image_url: url });
    } catch { /* shown as no image */ }
    setBusy(false);
  };
  return (
    <div className="grid gap-3 rounded-xl border border-border p-3 sm:grid-cols-[96px_1fr]">
      <div className="aspect-square overflow-hidden rounded-lg bg-muted">
        {step.image_url ? <img src={step.image_url} alt="" className="h-full w-full object-cover" /> : <div className="grid h-full place-items-center text-2xl font-extrabold text-muted-foreground">{i + 1}</div>}
      </div>
      <div className="space-y-2">
        <input className="c53-input" aria-label={`Step ${i + 1}`} value={step.text} onChange={(e) => onChange({ ...step, text: e.target.value })} />
        <textarea rows={2} className="c53-input text-xs" aria-label={`Step ${i + 1} image prompt`} value={step.image_prompt || ''} onChange={(e) => onChange({ ...step, image_prompt: e.target.value })} />
        <div className="flex flex-wrap gap-2 text-xs">
          <button type="button" onClick={() => ref.current?.click()} className="inline-flex items-center gap-1 rounded-md border border-border px-2 py-1 font-semibold">
            {busy ? <Loader2 className="h-3 w-3 animate-spin" /> : <Upload className="h-3 w-3" />} Step image
          </button>
          <button type="button" onClick={async () => { await navigator.clipboard?.writeText(step.image_prompt || ''); setCopied(true); setTimeout(() => setCopied(false), 1500); }} className="inline-flex items-center gap-1 rounded-md border border-border px-2 py-1 font-semibold">
            {copied ? <Check className="h-3 w-3" /> : <Copy className="h-3 w-3" />} Copy prompt
          </button>
          <button type="button" onClick={onRemove} className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-destructive"><Trash2 className="h-3 w-3" /> Remove</button>
          <input ref={ref} type="file" accept="image/jpeg,image/png,image/webp" className="hidden" onChange={(e) => { upload(e.target.files?.[0]); e.target.value = ''; }} />
        </div>
      </div>
    </div>
  );
}

const iso = (local) => (local ? new Date(local).toISOString() : undefined);

/**
 * Edits one viral challenge. Everything is saved to this site's database;
 * "Create linked challenge" makes the platform challenge that takes the
 * entries and votes (so judging, voting, moderation, fees and stats all work
 * as for any other challenge, from the other admin tabs).
 */
export default function ViralEditor({ value, categories, onSaved, onClose }) {
  const [v, setV] = useState(value);
  const [busy, setBusy] = useState('');
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [dates, setDates] = useState({ start: '', end: '', voting: '' });
  const [linkId, setLinkId] = useState('');
  const c = v.content || {};
  const setC = (patch) => setV((x) => ({ ...x, content: { ...x.content, ...patch } }));

  const save = async () => {
    setBusy('Saving…'); setError(''); setNotice('');
    try {
      const saved = await viralApi.save({ id: v.id, title: v.title, slug: v.slug, featured: v.featured, sort_order: Number(v.sort_order) || 0, content: c });
      setV(saved); onSaved?.(saved); setNotice('Saved.');
      return saved;
    } catch (e) {
      setError(e.message);
      return null;
    } finally {
      setBusy('');
    }
  };

  const createLinked = async () => {
    setError(''); setNotice('');
    if (!dates.start || !dates.end) { setError('Choose the entry start and closing dates first.'); return; }
    const saved = await save();
    if (!saved) return;
    setBusy('Creating the linked challenge…');
    try {
      const sc = saved.content;
      const cat = categories.find((k) => String(k.key || k.slug || '').replace(/_/g, '-') === sc.parent_category) || categories[0];
      const res = await adminChallengeApi.createChallenge({ challenge: {
        title: saved.title,
        theme: saved.title,
        description: `${sc.hook}\n\n${sc.description}`,
        category: cat?.key || cat?.slug || sc.parent_category,
        stage: 'national',
        status: 'draft',
        start_date: iso(dates.start),
        end_date: iso(dates.end),
        ...(dates.voting ? { voting_end_date: iso(dates.voting) } : {}),
        cover_image: sc.images?.hero || '',
        entry_fee: Number(sc.entry_fee) || 0,
        accepted_entry_types: ['video'],
        content_type: 'admin_managed',
        intro: { headline: saved.title, tagline: sc.hook, body: sc.description, hero_image: sc.images?.hero || '', video_url: sc.example_video_url || '' },
      } });
      const id = res?.challenge?.id || res?.id;
      if (!id) throw new Error('The platform did not return the new challenge id.');
      const linked = await viralApi.link(saved.id, id);
      setV(linked); onSaved?.(linked);
      setNotice('Linked challenge created as Draft. Set its judging, voting and status in All challenges.');
    } catch (e) {
      setError(e.message);
    }
    setBusy('');
  };

  const link = async (id) => {
    setBusy('Linking…'); setError('');
    try { const linked = await viralApi.link(v.id, id); setV(linked); onSaved?.(linked); setNotice(id ? 'Linked.' : 'Unlinked.'); } catch (e) { setError(e.message); }
    setBusy('');
  };

  const status = async (s) => {
    const saved = await save();
    if (!saved) return;
    setBusy('Updating status…');
    try { const out = await viralApi.setStatus(saved.id, s); setV(out); onSaved?.(out); setNotice(`Now ${s}.`); } catch (e) { setError(e.message); }
    setBusy('');
  };

  const missing = v.missing_for_publish || [];

  return (
    <div className="space-y-6 rounded-2xl border border-border bg-card p-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-heading text-xl font-bold">{v.title || 'New viral challenge'} <span className="ml-2 rounded-full bg-muted px-2 py-0.5 text-xs font-semibold uppercase">{v.status || 'draft'}</span></h3>
        <button type="button" onClick={onClose} className="text-sm text-muted-foreground underline">Close</button>
      </div>

      <section className="grid gap-4 md:grid-cols-2">
        <Field label="Title"><input className="c53-input" value={v.title || ''} onChange={(e) => setV({ ...v, title: e.target.value })} /></Field>
        <Field label="Web address" hint="/53-seconds/…"><input className="c53-input" value={v.slug || ''} onChange={(e) => setV({ ...v, slug: e.target.value })} /></Field>
        <Field label="Promotional hook"><input className="c53-input" value={c.hook || ''} onChange={(e) => setC({ hook: e.target.value })} /></Field>
        <Field label="Label" hint="e.g. Family & Parenting"><input className="c53-input" value={c.label || ''} onChange={(e) => setC({ label: e.target.value })} /></Field>
        <div className="md:col-span-2"><Field label="Description"><textarea rows={3} className="c53-input" value={c.description || ''} onChange={(e) => setC({ description: e.target.value })} /></Field></div>
        <Field label="Participants needed"><input className="c53-input" value={c.participants || ''} onChange={(e) => setC({ participants: e.target.value })} /></Field>
        <Field label="Preparation time"><input className="c53-input" value={c.prep_time || ''} onChange={(e) => setC({ prep_time: e.target.value })} /></Field>
        <Field label="Maximum video length" hint="seconds"><input type="number" min="5" max="180" className="c53-input" value={c.max_seconds ?? 53} onChange={(e) => setC({ max_seconds: Number(e.target.value) })} /></Field>
        <Field label="Entry fee" hint="A$, 0 = free"><input type="number" min="0" className="c53-input" value={c.entry_fee ?? 0} onChange={(e) => setC({ entry_fee: Number(e.target.value) })} /></Field>
        <Field label="Parent category">
          <select className="c53-input" value={c.parent_category || ''} onChange={(e) => setC({ parent_category: e.target.value })}>
            {categories.map((k) => { const key = String(k.key || k.slug || '').replace(/_/g, '-'); return <option key={key} value={key}>{k.label || k.name || key}</option>; })}
            {!categories.some((k) => String(k.key || k.slug || '').replace(/_/g, '-') === c.parent_category) && <option value={c.parent_category}>{c.parent_category}</option>}
          </select>
        </Field>
        <Field label="Judging">
          <select className="c53-input" value={c.judging_mode || 'hybrid'} onChange={(e) => setC({ judging_mode: e.target.value })}>
            <option value="public">Public voting</option>
            <option value="judges">Judges</option>
            <option value="hybrid">Hybrid (judges + public)</option>
            <option value="peoples_choice">People's Choice</option>
          </select>
        </Field>
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={!!c.involves_children} onChange={(e) => setC({ involves_children: e.target.checked })} /> Involves children (guardian must submit, comments off, human review)</label>
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={!!v.featured} onChange={(e) => setV({ ...v, featured: e.target.checked })} /> Feature on the home page</label>
        <Field label="Order"><input type="number" className="c53-input" value={v.sort_order ?? 0} onChange={(e) => setV({ ...v, sort_order: e.target.value })} /></Field>
        <Field label="Example video" hint="https link, optional"><input className="c53-input" value={c.example_video_url || ''} onChange={(e) => setC({ example_video_url: e.target.value })} /></Field>
      </section>

      <section>
        <h4 className="font-heading text-lg font-bold">How to play</h4>
        <div className="mt-2 space-y-2">
          {(c.steps || []).map((s, i) => (
            <StepRow key={i} i={i} step={s}
              onChange={(ns) => setC({ steps: c.steps.map((x, j) => (j === i ? ns : x)) })}
              onRemove={() => setC({ steps: c.steps.filter((_, j) => j !== i) })} />
          ))}
          {(c.steps || []).length < 6 && (
            <button type="button" onClick={() => setC({ steps: [...(c.steps || []), { text: '', image_prompt: '', image_url: '' }] })} className="inline-flex items-center gap-1 text-sm font-semibold text-primary"><Plus className="h-4 w-4" /> Add step</button>
          )}
        </div>
      </section>

      <section className="grid gap-4 md:grid-cols-2">
        <Field label="What you need" hint="one per line"><textarea rows={4} className="c53-input" value={lines(c.needs)} onChange={(e) => setC({ needs: unlines(e.target.value) })} /></Field>
        <Field label="Awards" hint="one per line"><textarea rows={4} className="c53-input" value={lines(c.awards)} onChange={(e) => setC({ awards: unlines(e.target.value) })} /></Field>
        <div className="md:col-span-2"><Field label="Rules and safety" hint="one per line"><textarea rows={7} className="c53-input" value={lines(c.rules)} onChange={(e) => setC({ rules: unlines(e.target.value) })} /></Field></div>
        <Field label="Judging criteria" hint="one per line"><textarea rows={4} className="c53-input" value={lines(c.judging)} onChange={(e) => setC({ judging: unlines(e.target.value) })} /></Field>
        <Field label="Hashtags" hint="one per line"><textarea rows={4} className="c53-input" value={lines(c.hashtags)} onChange={(e) => setC({ hashtags: unlines(e.target.value) })} /></Field>
        <div className="md:col-span-2"><Field label="Suggested share caption"><textarea rows={2} className="c53-input" value={c.caption || ''} onChange={(e) => setC({ caption: e.target.value })} /></Field></div>
      </section>

      <section>
        <h4 className="font-heading text-lg font-bold">Images</h4>
        <p className="text-sm text-muted-foreground">Each image must show the actual activity. Copy a prompt into your image tool, then upload; one image is cropped to every format.</p>
        <div className="mt-3">
          <ViralImageSlots
            prompts={c.image_prompts || {}} images={c.images || {}} alt={c.image_alt}
            onPrompts={(p) => setC({ image_prompts: p })} onImages={(im) => setC({ images: im })} onAlt={(a) => setC({ image_alt: a })}
          />
        </div>
      </section>

      <section className="rounded-xl border border-border bg-muted/40 p-4">
        <h4 className="font-heading text-lg font-bold">Entries, voting and publishing</h4>
        {v.upstream_challenge_id ? (
          <p className="mt-1 text-sm">Linked challenge: <code>{v.upstream_challenge_id}</code>. Entries, votes, judging, moderation and stats for it are in the other admin tabs. <button type="button" className="text-destructive underline" onClick={() => link('')}>Unlink</button></p>
        ) : (
          <div className="mt-2 space-y-3 text-sm">
            <div className="grid gap-3 sm:grid-cols-3">
              <Field label="Entries open"><input type="datetime-local" className="c53-input" value={dates.start} onChange={(e) => setDates({ ...dates, start: e.target.value })} /></Field>
              <Field label="Entries close"><input type="datetime-local" className="c53-input" value={dates.end} onChange={(e) => setDates({ ...dates, end: e.target.value })} /></Field>
              <Field label="Voting closes" hint="optional"><input type="datetime-local" className="c53-input" value={dates.voting} onChange={(e) => setDates({ ...dates, voting: e.target.value })} /></Field>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <button type="button" disabled={!!busy || !v.id} onClick={createLinked} className="inline-flex items-center gap-2 rounded-xl bg-primary px-4 py-2 font-bold text-primary-foreground disabled:opacity-50"><Plus className="h-4 w-4" /> Create linked challenge (Draft)</button>
              <span className="text-muted-foreground">or link an existing one:</span>
              <input className="c53-input w-56" placeholder="Challenge id" value={linkId} onChange={(e) => setLinkId(e.target.value.trim())} />
              <button type="button" disabled={!!busy || !linkId || !v.id} onClick={() => link(linkId)} className="inline-flex items-center gap-1 rounded-xl border border-border px-3 py-2 font-semibold disabled:opacity-50"><Link2 className="h-4 w-4" /> Link</button>
            </div>
          </div>
        )}
        {v.status !== 'published' && missing.length > 0 && (
          <p className="mt-3 text-sm text-amber-600">Before publishing, add: {missing.join(', ')}{v.upstream_challenge_id ? '' : ', a linked challenge'}.</p>
        )}
      </section>

      {error && <p className="text-sm text-destructive" role="alert">{error}</p>}
      {notice && <p className="text-sm text-emerald-600" role="status">{notice}</p>}

      <div className="flex flex-wrap items-center gap-2 border-t border-border pt-4">
        <button type="button" disabled={!!busy} onClick={save} className="inline-flex items-center gap-2 rounded-xl bg-primary px-5 py-2.5 text-sm font-bold text-primary-foreground disabled:opacity-50">{busy ? <Loader2 className="h-4 w-4 animate-spin" /> : null} Save</button>
        {v.status !== 'published' && <button type="button" disabled={!!busy || !v.id} onClick={() => status('published')} className="rounded-xl border border-emerald-500 px-4 py-2.5 text-sm font-bold text-emerald-600 disabled:opacity-50">Publish</button>}
        {v.status === 'published' && <button type="button" disabled={!!busy} onClick={() => status('draft')} className="rounded-xl border border-border px-4 py-2.5 text-sm font-semibold">Unpublish (Draft)</button>}
        {v.status !== 'archived' && <button type="button" disabled={!!busy || !v.id} onClick={() => status('archived')} className="rounded-xl border border-border px-4 py-2.5 text-sm font-semibold">Archive</button>}
        {busy && <span className="text-sm text-muted-foreground">{busy}</span>}
      </div>
    </div>
  );
}
