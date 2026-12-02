import React from 'react';
import { Loader2, UserCheck } from 'lucide-react';
import { base44 } from '@/api/base44Client';

// Who the legal promoter of a challenge is. Clearing a gate needs this record,
// and nothing in the app could create it — so clearance always failed with
// "promoter_appointment" missing, however many boxes were ticked.

const TYPES = [
  { value: 'platform53', label: '53 Challenges (platform)' },
  { value: 'host_organisation', label: 'The host organisation' },
  { value: 'joint', label: 'Joint (53 Challenges and the host)' },
];

const BLANK = { promoter_type: 'platform53', promoter_entity_name: '', abn: '', contact: '', basis_document: '', notes: '' };

const errorOf = (e, fallback) => {
  const data = e?.response?.data ?? e?.data;
  return data?.error || e?.message || fallback;
};

export default function PromoterAppointmentPanel({ challengeId, onAppointed }) {
  const [loading, setLoading] = React.useState(true);
  const [appointment, setAppointment] = React.useState(null);
  const [editing, setEditing] = React.useState(false);
  const [form, setForm] = React.useState(BLANK);
  const [saving, setSaving] = React.useState(false);
  const [error, setError] = React.useState('');

  React.useEffect(() => {
    let active = true;
    base44.functions.invoke('complianceGate', { action: 'promoter', challenge_id: challengeId })
      .then((res) => { if (active) setAppointment(res.data?.appointment || null); })
      .catch(() => {})
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [challengeId]);

  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));
  const needsBasis = form.promoter_type !== 'platform53';

  const save = async () => {
    setSaving(true); setError('');
    try {
      const res = await base44.functions.invoke('complianceGate', { action: 'appoint_promoter', challenge_id: challengeId, ...form });
      if (res.data?.error) throw new Error(res.data.error);
      setAppointment(res.data?.appointment || null);
      setEditing(false);
      onAppointed?.(res.data?.appointment);
    } catch (e) {
      setError(errorOf(e, 'Could not record the promoter.'));
    } finally {
      setSaving(false);
    }
  };

  const typeLabel = (v) => TYPES.find((t) => t.value === v)?.label || v;

  return (
    <div className="rounded-xl border border-border p-4">
      <div className="flex items-center justify-between gap-2">
        <p className="flex items-center gap-2 text-sm font-semibold">
          <UserCheck className="h-4 w-4 text-primary" /> Promoter appointment
          <span className="font-normal text-muted-foreground">(required to clear)</span>
        </p>
        {!loading && appointment && !editing && (
          <button type="button" onClick={() => { setForm({ ...BLANK, ...appointment }); setEditing(true); }} className="text-xs font-semibold text-primary underline">
            Change
          </button>
        )}
      </div>

      {loading ? (
        <Loader2 className="mt-3 h-4 w-4 animate-spin text-muted-foreground" />
      ) : appointment && !editing ? (
        <div className="mt-2 space-y-0.5 text-sm">
          <p><span className="text-muted-foreground">Promoter:</span> {appointment.promoter_entity_name} · {typeLabel(appointment.promoter_type)}</p>
          {appointment.abn && <p><span className="text-muted-foreground">ABN:</span> {appointment.abn}</p>}
          {appointment.basis_document && <p className="break-all"><span className="text-muted-foreground">Basis:</span> {appointment.basis_document}</p>}
          <p className="text-xs text-muted-foreground">
            Appointed by {appointment.appointed_by || '—'}{appointment.appointed_at ? ` on ${new Date(appointment.appointed_at).toLocaleString('en-AU')}` : ''}
          </p>
        </div>
      ) : !editing ? (
        <div className="mt-2 space-y-2">
          <p className="text-xs text-muted-foreground">
            No promoter is recorded for this challenge, so it cannot be cleared. The challenge owner, sponsor or host is never the promoter by assumption.
          </p>
          <button type="button" onClick={() => { setForm(BLANK); setEditing(true); }} className="rounded-lg border border-border px-3 py-1.5 text-sm font-semibold hover:bg-muted">
            Appoint promoter
          </button>
        </div>
      ) : (
        <div className="mt-3 space-y-3">
          <label className="block text-sm">
            <span className="font-medium">Who is the promoter?</span>
            <select className="c53-input mt-1" value={form.promoter_type} onChange={set('promoter_type')}>
              {TYPES.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
            </select>
          </label>
          <label className="block text-sm">
            <span className="font-medium">Legal entity name *</span>
            <input className="c53-input mt-1" value={form.promoter_entity_name} onChange={set('promoter_entity_name')} placeholder="e.g. 53 Challenges Pty Ltd" />
          </label>
          <div className="grid gap-3 sm:grid-cols-2">
            <label className="block text-sm">
              <span className="font-medium">ABN</span>
              <input className="c53-input mt-1" value={form.abn} onChange={set('abn')} />
            </label>
            <label className="block text-sm">
              <span className="font-medium">Contact</span>
              <input className="c53-input mt-1" value={form.contact} onChange={set('contact')} placeholder="Name, email or phone" />
            </label>
          </div>
          <label className="block text-sm">
            <span className="font-medium">Basis document{needsBasis ? ' *' : ''}</span>
            <input className="c53-input mt-1" value={form.basis_document} onChange={set('basis_document')} placeholder="Link or reference to the contract / agreement" />
            {needsBasis && <span className="mt-1 block text-xs text-muted-foreground">Required when the host is promoter, alone or jointly.</span>}
          </label>
          <label className="block text-sm">
            <span className="font-medium">Notes</span>
            <textarea className="c53-input mt-1 min-h-[60px]" value={form.notes} onChange={set('notes')} />
          </label>
          {error && <p className="rounded-lg bg-destructive/10 px-3 py-2 text-xs text-destructive">{error}</p>}
          <div className="flex justify-end gap-2">
            <button type="button" onClick={() => { setEditing(false); setError(''); }} className="rounded-lg px-3 py-1.5 text-sm font-semibold text-muted-foreground hover:bg-muted">
              Cancel
            </button>
            <button type="button" onClick={save} disabled={saving} className="inline-flex items-center gap-2 rounded-lg bg-primary px-3 py-1.5 text-sm font-semibold text-primary-foreground disabled:opacity-50">
              {saving && <Loader2 className="h-4 w-4 animate-spin" />} Save promoter
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
