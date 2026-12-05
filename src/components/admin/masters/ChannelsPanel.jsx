import { useState } from 'react';
import { Plus, Pencil, Trash2, Loader2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { adminChallengeApi } from '@/lib/adminChallengeApi';
import MasterFormDialog from './MasterFormDialog';
import DeleteMasterDialog from './DeleteMasterDialog';
import { CHANNEL_FIELDS } from './mastersMeta';

/**
 * The social media accounts 53 Challenges posts on. Active ones are offered
 * as tick boxes in a challenge's Marketing tab (all ticked for a new one).
 */
export default function ChannelsPanel({ channels, onReload }) {
  const [editing, setEditing] = useState(null);
  const [deleting, setDeleting] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const add = async () => {
    setBusy(true);
    setError('');
    try {
      const res = await adminChallengeApi.mastersChannelCreate();
      await onReload();
      // Open the new account straight away to fill in.
      if (res?.item?.id) setEditing(res.item);
    } catch (e) { setError(e.message); } finally { setBusy(false); }
  };

  return (
    <section className="mt-6 rounded-2xl border border-border bg-card p-5">
      <div className="flex items-center justify-between gap-3">
        <div>
          <h3 className="font-heading text-lg font-bold">Social media</h3>
          <p className="text-sm text-muted-foreground">
            Where challenges are promoted. Active accounts appear as tick boxes in each challenge's Marketing tab.
          </p>
        </div>
        <Button size="sm" disabled={busy} onClick={add}>
          {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Plus className="h-4 w-4" />} Add account
        </Button>
      </div>
      {error && <p className="mt-3 text-sm text-destructive">{error}</p>}
      <div className="mt-4 overflow-x-auto">
        <table className="w-full text-sm">
          <thead>
            <tr className="border-b border-border text-left text-xs uppercase text-muted-foreground">
              <th className="py-2 pr-3">Name</th>
              <th className="py-2 pr-3">Platform</th>
              <th className="py-2 pr-3">Handle / link</th>
              <th className="py-2 pr-3">Active</th>
              <th className="py-2" />
            </tr>
          </thead>
          <tbody>
            {channels.map((c) => (
              <tr key={c.id} className="border-b border-border/50">
                <td className="py-2 pr-3 font-medium">{c.name || 'Untitled'}</td>
                <td className="py-2 pr-3 capitalize">{c.platform}</td>
                <td className="py-2 pr-3">
                  {c.url ? <a href={c.url} target="_blank" rel="noreferrer" className="text-primary hover:underline">{c.handle || c.url}</a> : c.handle}
                </td>
                <td className="py-2 pr-3">{c.is_active === false ? 'Hidden' : 'Yes'}</td>
                <td className="py-2 text-right">
                  <Button variant="ghost" size="sm" aria-label="Edit" onClick={() => setEditing(c)}><Pencil className="h-4 w-4" /></Button>
                  <Button variant="ghost" size="sm" aria-label="Delete" onClick={() => setDeleting(c)}><Trash2 className="h-4 w-4" /></Button>
                </td>
              </tr>
            ))}
            {channels.length === 0 && <tr><td colSpan={5} className="py-4 text-muted-foreground">No social media accounts yet. Add your Instagram, Facebook, TikTok and so on.</td></tr>}
          </tbody>
        </table>
      </div>
      <MasterFormDialog
        open={!!editing}
        onClose={() => setEditing(null)}
        title={`Edit ${editing?.name || 'account'}`}
        fields={CHANNEL_FIELDS}
        record={editing}
        onSave={async (payload) => { await adminChallengeApi.mastersChannelUpdate({ id: editing.id, channel: payload }); onReload(); }}
      />
      <DeleteMasterDialog
        open={!!deleting}
        onClose={() => setDeleting(null)}
        label={deleting?.name || 'account'}
        onConfirm={async () => { await adminChallengeApi.mastersChannelDelete({ id: deleting.id }); onReload(); }}
      />
    </section>
  );
}
