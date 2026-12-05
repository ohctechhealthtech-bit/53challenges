import { useState } from 'react';
import { Dialog, DialogContent, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';

const COPY = {
  reject: {
    verb: 'Reject',
    help: 'The entrant is told why their entry wasn’t accepted, so keep it clear and kind.',
    placeholder: 'Explain what needs to change',
    button: 'Reject entry',
  },
  block: {
    verb: 'Block',
    help: 'Blocking hides the entry from everyone. Record why, for the audit trail.',
    placeholder: 'What makes this entry unsafe or unusable?',
    button: 'Block entry',
  },
  disqualify: {
    verb: 'Disqualify',
    help: 'A disqualified entry stays on record but can no longer be a finalist or a winner, whatever its votes. The entrant is told the reason.',
    placeholder: 'Which rule was broken, and how?',
    button: 'Disqualify entry',
  },
};

// Reject, block or disqualify needs a reason, and the entrant is told what it says.
export default function EntryReasonDialog({ open, onOpenChange, decision, entry, busy, onConfirm }) {
  const [reason, setReason] = useState('');
  const c = COPY[decision] || COPY.reject;

  return (
    <Dialog open={open} onOpenChange={(v) => { if (!v) setReason(''); onOpenChange(v); }}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>
            {c.verb} “{entry?.title || 'this entry'}”
          </DialogTitle>
        </DialogHeader>
        <p className="text-sm text-muted-foreground">{c.help}</p>
        {entry?.entry_fee_paid > 0 && decision === 'reject' && (
          <p className="text-sm text-gold">This entry was paid for, so rejecting it raises a refund for review.</p>
        )}
        <label htmlFor="entry-reason" className="mt-2 text-sm font-semibold">Reason</label>
        <textarea
          id="entry-reason"
          className="c53-input min-h-[110px]"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          placeholder={c.placeholder}
        />
        <div className="mt-3 flex justify-end gap-2">
          <Button variant="outline" onClick={() => onOpenChange(false)}>Cancel</Button>
          <Button variant="destructive" disabled={!reason.trim() || !!busy} onClick={() => onConfirm(reason.trim())}>
            {busy ? 'Working…' : c.button}
          </Button>
        </div>
      </DialogContent>
    </Dialog>
  );
}
