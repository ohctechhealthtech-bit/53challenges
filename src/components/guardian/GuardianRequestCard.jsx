import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Loader2, Check, X, Undo2 } from 'lucide-react';

const STATUS_STYLES = {
  pending: 'bg-amber-500/15 text-amber-300',
  approved: 'bg-emerald-500/15 text-emerald-300',
  declined: 'bg-red-500/15 text-red-300',
  revoked: 'bg-muted text-muted-foreground',
};

// Must match GuardianService.PORTAL_CONSENT_WORDING on the server, which
// records this wording (hashed) with the consent.
export const CONSENT_WORDING =
  "I am this child's parent or legal guardian. I agree to them entering this challenge under its "
  + "terms and competition rules; to 53 Challenges using their entry details to run the challenge; "
  + "and to the entry being shown publicly for voting and judging with their first name, state and "
  + "age group only. I understand I can revoke this consent at any time.";

export default function GuardianRequestCard({ request, onDecide }) {
  const [mode, setMode] = useState(null); // 'decline' | 'revoke'
  const [agreed, setAgreed] = useState(false);
  const [error, setError] = useState('');
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);

  const decide = async (action, r) => {
    setBusy(true);
    setError('');
    try {
      await onDecide(request.id, action, r, action === 'approve' ? { consent_confirmed: agreed } : {});
      setMode(null); setReason('');
    } catch (e) {
      setError(e?.message || 'That did not work. Please try again.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="rounded-2xl border border-border bg-card p-4">
      <div className="flex items-start justify-between gap-3">
        <div>
          <p className="font-heading text-sm font-bold">{request.entry_title || 'Entry'}</p>
          <p className="mt-0.5 text-xs text-muted-foreground">
            {request.child_name} · {request.challenge_title || 'Challenge'}
          </p>
        </div>
        <span className={`rounded-full px-2 py-0.5 text-xs font-semibold ${STATUS_STYLES[request.status] || ''}`}>
          {request.status}
        </span>
      </div>
      {request.decline_reason && <p className="mt-2 text-xs text-muted-foreground">Reason: {request.decline_reason}</p>}

      {mode && (
        <textarea
          className="c53-input mt-3 min-h-[70px]"
          placeholder="Reason (required)"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
        />
      )}

      {request.status === 'pending' && !mode && (
        <label className="mt-3 flex items-start gap-2 rounded-xl bg-muted/50 p-3 text-xs leading-relaxed">
          <input type="checkbox" className="mt-0.5" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} />
          <span>{CONSENT_WORDING}</span>
        </label>
      )}
      {error && <p className="mt-2 text-xs text-destructive">{error}</p>}

      <div className="mt-3 flex flex-wrap gap-2">
        {request.status === 'pending' && !mode && (
          <>
            <Button size="sm" disabled={busy || !agreed} onClick={() => decide('approve')}>
              {busy ? <Loader2 className="mr-1 h-4 w-4 animate-spin" /> : <Check className="mr-1 h-4 w-4" />} Approve
            </Button>
            <Button size="sm" variant="outline" onClick={() => setMode('decline')}><X className="mr-1 h-4 w-4" /> Decline</Button>
          </>
        )}
        {request.status === 'approved' && !mode && (
          <Button size="sm" variant="outline" onClick={() => setMode('revoke')}><Undo2 className="mr-1 h-4 w-4" /> Revoke consent</Button>
        )}
        {mode && (
          <>
            <Button size="sm" variant="destructive" disabled={busy || !reason.trim()} onClick={() => decide(mode, reason.trim())}>
              {busy && <Loader2 className="mr-1 h-4 w-4 animate-spin" />} Confirm {mode}
            </Button>
            <Button size="sm" variant="ghost" onClick={() => { setMode(null); setReason(''); }}>Cancel</Button>
          </>
        )}
      </div>
    </div>
  );
}