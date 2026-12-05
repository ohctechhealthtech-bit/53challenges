import { useState } from 'react';
import { ChevronDown, Loader2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { adminChallengeData } from '@/lib/adminChallengeApi';
import { statusLabel } from '@/components/admin/challenges/challengeMeta';

// Challenges from before automatic status still have a hand-set status. This
// lists them with what switching each one on would do right now (server:
// StatusAutomationService.migrationReport), so nothing live jumps state by
// surprise. Switching on never moves a challenge backward; one whose dates are
// past its status moves forward within a minute, through the readiness gate.

export default function StatusMigrationPanel({ onDone }) {
  const [open, setOpen] = useState(false);
  const [rows, setRows] = useState(null);
  const [picked, setPicked] = useState(new Set());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [done, setDone] = useState('');
  const [mode, setMode] = useState('automatic');

  const load = async () => {
    setBusy(true);
    setError('');
    try {
      const d = await adminChallengeData('status.migration', {});
      const list = d?.challenges || [];
      setRows(list);
      setPicked(new Set(list.filter((r) => r.safe).map((r) => r.id)));
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  const toggleOpen = () => {
    const next = !open;
    setOpen(next);
    if (next && !rows) load();
  };

  const enable = async () => {
    const ids = [...picked];
    if (!ids.length) return;
    const moving = (rows || []).filter((r) => picked.has(r.id) && r.would_move_to);
    if (moving.length && !window.confirm(
      `${moving.length} of these will change status within a minute (if readiness allows):\n\n`
      + moving.map((r) => `• ${r.title}: ${statusLabel(r.status)} → ${statusLabel(r.would_move_to)}`).join('\n')
      + '\n\nSwitch them on anyway?')) return;
    setBusy(true);
    setError('');
    try {
      const d = await adminChallengeData('status.enable', { challengeIds: ids, mode });
      setRows(d?.challenges || []);
      setPicked(new Set());
      setDone(`${(d?.enabled || []).length} challenge(s) switched to ${mode === 'approval_gated' ? 'approval-gated automatic' : 'automatic'} management.`);
      onDone?.();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  const note = (r) => {
    if (!r.by_dates) return 'No start date, so nothing would move.';
    if (r.would_move_to) return `Would move to ${statusLabel(r.would_move_to)} now.`;
    if (r.ahead_of_dates) return `Stays ${statusLabel(r.status)} (ahead of its dates; never moved back).`;
    return 'Nothing changes now.';
  };

  return (
    <section className="mt-4 rounded-2xl border border-border bg-card">
      <button type="button" onClick={toggleOpen} aria-expanded={open}
        className="flex w-full items-center justify-between gap-2 px-4 py-3 text-left">
        <span>
          <span className="block text-sm font-semibold">Challenges with a hand-set status</span>
          <span className="block text-xs text-muted-foreground">Switch them to automatic status, which follows the dates and readiness.</span>
        </span>
        <ChevronDown className={`h-4 w-4 shrink-0 transition-transform ${open ? 'rotate-180' : ''}`} />
      </button>
      {open && (
        <div className="border-t border-border px-4 py-3">
          {error && <p role="alert" className="mb-2 text-sm text-destructive">{error}</p>}
          {done && <p className="mb-2 text-sm text-emerald-600 dark:text-emerald-300">{done}</p>}
          {!rows && busy && <p className="text-sm text-muted-foreground"><Loader2 className="mr-1 inline h-3.5 w-3.5 animate-spin" />Checking…</p>}
          {rows && rows.length === 0 && <p className="text-sm text-muted-foreground">Every challenge already follows its dates.</p>}
          {rows && rows.length > 0 && (
            <>
              <p className="mb-2 text-xs text-muted-foreground">Ticked: the ones where switching on changes nothing now. Tick others only if their move below is what you want.</p>
              <ul className="max-h-80 space-y-1 overflow-y-auto">
                {rows.map((r) => (
                  <li key={r.id}>
                    <label className="flex items-start gap-2 rounded-lg px-2 py-1.5 text-sm hover:bg-muted/40">
                      <input type="checkbox" className="mt-0.5" checked={picked.has(r.id)}
                        onChange={(e) => setPicked((p) => { const n = new Set(p); if (e.target.checked) n.add(r.id); else n.delete(r.id); return n; })} />
                      <span className="min-w-0">
                        <span className="font-semibold">{r.title || r.id}</span>
                        <span className="text-muted-foreground"> · {statusLabel(r.status)}{r.by_dates ? `, dates say ${statusLabel(r.by_dates)}` : ''}</span>
                        <span className={`block text-xs ${r.would_move_to ? 'text-amber-700 dark:text-amber-300' : 'text-muted-foreground'}`}>{note(r)}</span>
                      </span>
                    </label>
                  </li>
                ))}
              </ul>
              <div className="mt-3 flex flex-wrap items-center gap-2">
                <select aria-label="Lifecycle mode to switch to" className="c53-input w-auto py-1 text-sm" value={mode} onChange={(e) => setMode(e.target.value)}>
                  <option value="automatic">Automatic</option>
                  <option value="approval_gated">Approval-gated automatic</option>
                </select>
                <Button size="sm" disabled={busy || picked.size === 0} onClick={enable}>
                  {busy && <Loader2 className="h-3.5 w-3.5 animate-spin" />} Switch {picked.size}
                </Button>
                <Button size="sm" variant="outline" disabled={busy} onClick={load}>Check again</Button>
              </div>
            </>
          )}
        </div>
      )}
    </section>
  );
}
