import { useEffect, useState } from 'react';
import { Loader2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { readinessApi } from '@/lib/readinessApi';
import { Field, Panel } from './ReadinessBits';

// The fields each platform record type is edited with. Challenges inherit
// these records; saving one re-evaluates every upcoming challenge, and any
// material change clears its approval so a person must approve it again.
const FORMS = {
  insurance: [['policy_type', 'select', [['public_liability', 'Public liability'], ['professional_indemnity', 'Professional indemnity'], ['event', 'Event'], ['cyber', 'Cyber']]],
    ['insurer', 'text'], ['policy_number', 'text'], ['cover_amount_cents', 'cents'], ['starts_on', 'date'], ['expires_on', 'date'], ['covers_minors', 'bool']],
  policy: [['policy_key', 'select', [['privacy', 'Privacy'], ['terms_of_use', 'Terms of use'], ['complaints', 'Complaints'], ['child_safety', 'Child safety'], ['refund', 'Refund'], ['host_agreement', 'Host agreement']]],
    ['version', 'text'], ['effective_from', 'date'], ['review_by', 'date'], ['url', 'text']],
  staff: [['name', 'text'], ['email', 'text'], ['roles', 'text'], ['capacity_hours', 'number'], ['wwcc_status', 'select', [['', '—'], ['verified', 'Verified'], ['pending', 'Pending']]], ['wwcc_number', 'text'], ['wwcc_expiry', 'date']],
  payment_config: [['provider', 'text'], ['fee_bps', 'number'], ['fee_fixed_cents', 'number'], ['refund_window_days', 'number']],
  tax_config: [['registered', 'bool'], ['rate_bps', 'number'], ['prices_include_tax', 'bool']],
  child_safety_config: [['adult_minor_private_messaging', 'select', [['', '—'], ['disabled', 'Disabled']]], ['minor_public_display', 'select', [['', '—'], ['first_name_state', 'First name + state only']]]],
  judge_policy: [['training_required', 'bool'], ['max_concurrent_panels', 'number']],
  template: [['key', 'text'], ['channel', 'text'], ['subject', 'text'], ['body', 'text']],
};

export default function PlatformRegister() {
  const [records, setRecords] = useState(null);
  const [types, setTypes] = useState({});
  const [edit, setEdit] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const load = async () => {
    const [l, t] = await Promise.all([readinessApi.platformList(), readinessApi.platformTypes()]);
    setRecords(l.records || []);
    setTypes(t.types || {});
  };
  useEffect(() => { load().catch((e) => setError(e.message)); }, []);
  const run = async (fn) => {
    setBusy(true);
    setError('');
    try { await fn(); await load(); } catch (e) { setError(e.message); } finally { setBusy(false); }
  };
  const save = () => run(async () => {
    const rec = { ...edit };
    if (typeof rec.roles === 'string') rec.roles = rec.roles.split(',').map((s) => s.trim()).filter(Boolean);
    await readinessApi.platformSave(rec);
    setEdit(null);
  });
  if (!records) return <Loader2 className="h-4 w-4 animate-spin" />;
  const today = new Date().toISOString().slice(0, 10);
  return (
    <div className="space-y-4">
      {error && <p className="rounded-lg bg-red-500/10 p-2 text-sm text-red-700">{error}</p>}
      <div className="flex flex-wrap gap-1">
        {Object.keys(types).map((t) => <Button key={t} size="sm" variant="outline" onClick={() => setEdit({ type: t })}>+ {t.replace(/_/g, ' ')}</Button>)}
      </div>
      {edit && (
        <Panel title={`${edit.id ? 'Edit' : 'New'} ${edit.type.replace(/_/g, ' ')}`} right={<span className="text-xs text-muted-foreground">{types[edit.type]}</span>}>
          <div className="grid gap-2 sm:grid-cols-3">
            {(FORMS[edit.type] || []).map(([k, kind, opts]) => (
              <Field key={k} label={k.replace(/_/g, ' ')}>
                {kind === 'select' ? (
                  <select className="c53-input" value={edit[k] ?? ''} onChange={(e) => setEdit({ ...edit, [k]: e.target.value })}>
                    {opts.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
                  </select>
                ) : kind === 'bool' ? (
                  <input type="checkbox" checked={!!edit[k]} onChange={(e) => setEdit({ ...edit, [k]: e.target.checked })} />
                ) : (
                  <input className="c53-input" type={kind === 'date' ? 'date' : kind === 'text' ? 'text' : 'number'}
                    value={Array.isArray(edit[k]) ? edit[k].join(', ') : edit[k] ?? ''}
                    onChange={(e) => setEdit({ ...edit, [k]: ['number', 'cents'].includes(kind) ? Number(e.target.value) : e.target.value })} />
                )}
              </Field>
            ))}
          </div>
          <div className="mt-3 flex gap-2">
            <Button size="sm" disabled={busy} onClick={save}>Save</Button>
            <Button size="sm" variant="ghost" onClick={() => setEdit(null)}>Cancel</Button>
          </div>
        </Panel>
      )}
      {Object.keys(types).map((t) => {
        const list = records.filter((r) => r.type === t);
        if (!list.length) return null;
        return (
          <Panel key={t} title={t.replace(/_/g, ' ')}>
            <ul className="space-y-1">
              {list.map((r) => {
                const expired = r.expires_on && r.expires_on < today;
                return (
                  <li key={r.id} className={`flex flex-wrap items-center justify-between gap-2 rounded-lg border p-2 text-xs ${r.status === 'retired' ? 'opacity-50' : ''}`}>
                    <span>
                      <b>{r.policy_number || r.policy_key || r.name || r.key || r.provider || t}</b>{' '}
                      {r.version && `v${r.version} `}{r.insurer && `${r.insurer} `}{r.expires_on && <span className={expired ? 'text-red-700' : ''}>expires {r.expires_on} </span>}
                      {r.status === 'retired' ? <span className="text-muted-foreground">retired</span>
                        : r.approved_by ? <span className="text-emerald-700">approved by {r.approved_by}</span>
                          : <span className="text-amber-700">awaiting approval</span>}
                    </span>
                    {r.status !== 'retired' && (
                      <span className="flex gap-1">
                        <Button size="sm" variant="outline" onClick={() => setEdit({ ...r })}>Edit</Button>
                        {!r.approved_by && <Button size="sm" disabled={busy} onClick={() => run(() => readinessApi.platformApprove(r.id))}>Approve</Button>}
                        <Button size="sm" variant="ghost" disabled={busy} onClick={() => window.confirm('Retire this record?') && run(() => readinessApi.platformRetire(r.id))}>Retire</Button>
                      </span>
                    )}
                  </li>
                );
              })}
            </ul>
          </Panel>
        );
      })}
    </div>
  );
}
