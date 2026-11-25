import { useCallback, useEffect, useState } from 'react';
import { Copy, Loader2, Pencil, Plus, Trash2 } from 'lucide-react';
import { viralApi } from '@/lib/viralApi';
import { clearRequestCache } from '@/lib/requestCache';
import ViralEditor from '@/components/admin/viral/ViralEditor';
import ClearChallengesPanel from '@/components/admin/viral/ClearChallengesPanel';

// A new weekly challenge starts from these, so the safety rules, video limit,
// judging and hashtags are never forgotten. Everything stays editable.
const BLANK = {
  title: '',
  slug: '',
  featured: false,
  sort_order: 100,
  content: {
    hook: '', label: '', description: '', participants: '2 or more', prep_time: '5 minutes',
    parent_category: 'photography-film-digital', max_seconds: 53, entry_fee: 0, region: 'Australia-wide',
    involves_children: false, steps: [], needs: ['A phone to film with'],
    rules: [
      'Video up to 53 seconds, filmed by you, in one take or lightly edited.',
      'Everyone who can be identified in the video has agreed to appear in it and to it being shared.',
      'No dangerous stunts, frightening pranks, humiliation or anyone being genuinely upset.',
      'No brand logos, copyrighted music or personal details (addresses, school uniforms, number plates).',
      'Entries are reviewed by a person before they appear publicly.',
    ],
    awards: [], judging: ['Entertainment', 'Creativity', 'Originality', 'Positive vibe', 'Follows the challenge rules'],
    judging_mode: 'hybrid', image_prompts: {}, images: {}, image_alt: '', example_video_url: '',
    caption: 'We took the 53 Second Challenge! Can you beat us? Challenge your friends and join the fun.',
    hashtags: ['#53Challenges', '#53SecondChallenge', '#ChallengeAccepted', '#RealReactions', '#AustralianChallenges'],
  },
};

const STATUS_STYLE = {
  published: 'bg-emerald-500/15 text-emerald-600',
  draft: 'bg-amber-500/15 text-amber-600',
  archived: 'bg-muted text-muted-foreground',
};

/** Admin > 53 Second Viral: the series' challenges, and clearing old ones. */
export default function ViralTab({ categories = [] }) {
  const [rows, setRows] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState(null);

  const load = useCallback(async () => {
    setLoading(true); setError('');
    try { setRows(await viralApi.adminList()); } catch (e) { setError(e.message); }
    setLoading(false);
  }, []);
  useEffect(() => { load(); }, [load]);

  const changed = () => { clearRequestCache('viral:'); load(); };

  const duplicate = async (id) => {
    try { setEditing(await viralApi.duplicate(id)); changed(); } catch (e) { setError(e.message); }
  };
  const remove = async (r) => {
    if (!window.confirm(`Delete "${r.title}"? Its linked challenge (if any) is not deleted.`)) return;
    try { await viralApi.remove(r.id); changed(); } catch (e) { setError(e.message); }
  };

  if (editing) {
    return (
      <div className="mt-6">
        <ViralEditor value={editing} categories={categories} onSaved={changed} onClose={() => { setEditing(null); load(); }} />
      </div>
    );
  }

  return (
    <div className="mt-6 space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-heading text-xl font-bold">53 Second Viral Challenges</h2>
          <p className="text-sm text-muted-foreground">Real People. Real Reactions. Real Fun. Drafts are hidden until published.</p>
        </div>
        <button type="button" onClick={() => setEditing(structuredClone(BLANK))} className="inline-flex items-center gap-2 rounded-xl bg-primary px-4 py-2 text-sm font-bold text-primary-foreground">
          <Plus className="h-4 w-4" /> New challenge
        </button>
      </div>

      {error && <p className="text-sm text-destructive" role="alert">{error}</p>}
      {loading ? (
        <p className="flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" /> Loading…</p>
      ) : rows.length === 0 ? (
        <p className="text-sm text-muted-foreground">No viral challenges yet. Run <code>007-viral-challenges.sql</code> to add the seven launch challenges, or create one.</p>
      ) : (
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
          {rows.map((r) => (
            <div key={r.id} className="overflow-hidden rounded-2xl border border-border bg-card">
              <div className="aspect-[4/3] bg-muted">
                {r.content?.images?.card
                  ? <img src={r.content.images.card} alt="" className="h-full w-full object-cover" loading="lazy" />
                  : <div className="grid h-full place-items-center p-4 text-center text-xs text-muted-foreground">Image needed: copy the prompts in the editor</div>}
              </div>
              <div className="p-4">
                <div className="flex items-center justify-between gap-2">
                  <span className={`rounded-full px-2 py-0.5 text-[11px] font-bold uppercase ${STATUS_STYLE[r.status] || ''}`}>{r.status}</span>
                  {r.featured && <span className="text-[11px] font-semibold text-primary">Featured</span>}
                </div>
                <p className="mt-2 font-heading font-bold">{r.title}</p>
                <p className="text-xs text-muted-foreground">{r.content?.hook}</p>
                {r.status !== 'published' && r.missing_for_publish?.length > 0 && (
                  <p className="mt-2 text-xs text-amber-600">Needs: {r.missing_for_publish.join(', ')}{r.upstream_challenge_id ? '' : ', linked challenge'}</p>
                )}
                <div className="mt-3 flex gap-2 text-xs">
                  <button type="button" onClick={() => setEditing(r)} className="inline-flex items-center gap-1 rounded-md border border-border px-2 py-1 font-semibold"><Pencil className="h-3 w-3" /> Edit</button>
                  <button type="button" onClick={() => duplicate(r.id)} className="inline-flex items-center gap-1 rounded-md border border-border px-2 py-1 font-semibold"><Copy className="h-3 w-3" /> Duplicate</button>
                  <button type="button" onClick={() => remove(r)} className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-destructive"><Trash2 className="h-3 w-3" /> Delete</button>
                </div>
              </div>
            </div>
          ))}
        </div>
      )}

      <ClearChallengesPanel keepIds={rows.map((r) => r.upstream_challenge_id)} />
    </div>
  );
}
