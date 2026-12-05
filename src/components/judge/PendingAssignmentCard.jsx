// A judging invitation awaiting the judge's accept / decline. The
// conflict-of-interest declaration is part of accepting: one tick and Accept,
// so the judge is never asked again before scoring.
import { useState } from 'react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Check, X, Loader2, ShieldCheck } from 'lucide-react';
import { setAttested, useAttested } from '@/lib/judgeAttestation';

export default function PendingAssignmentCard({ row, scopeKey, onRespond }) {
  const [busy, setBusy] = useState(false);
  const [declared, setDeclared] = useState(false);
  const attested = useAttested(scopeKey);
  const needsDeclaration = !!scopeKey && !attested;

  const respond = async (response) => {
    setBusy(true);
    const ok = await onRespond(row, response);
    if (response === 'accepted' && ok !== false && needsDeclaration) setAttested(scopeKey);
    setBusy(false);
  };

  return (
    <div className="rounded-2xl border border-gold/40 bg-card p-5">
      <div className="mb-1 flex flex-wrap items-center gap-2">
        <h3 className="font-heading font-bold">
          {row.challenge?.title || row.challenge_title || row.round_title || row.title || 'Challenge'}
        </h3>
        <Badge className="border-gold/40 bg-gold/15 text-gold">Awaiting your response</Badge>
        {row.stage && <Badge variant="outline" className="text-xs capitalize">{String(row.stage).replace(/[_-]/g, ' ')}</Badge>}
        {row.category && <Badge variant="outline" className="text-xs capitalize">{String(row.category).replace(/[_-]/g, ' ')}</Badge>}
      </div>
      <p className="mb-4 text-sm text-muted-foreground">
        You've been asked to judge this challenge. Accepting unlocks its entries for scoring.
      </p>
      {needsDeclaration && (
        <label className="mb-4 flex items-start gap-2 rounded-xl border border-gold/40 bg-gold/10 p-3 text-sm">
          <input type="checkbox" className="mt-0.5 h-4 w-4" checked={declared} onChange={(e) => setDeclared(e.target.checked)} />
          <span>
            <span className="flex items-center gap-1.5 font-semibold"><ShieldCheck className="h-4 w-4 text-gold" /> No conflict of interest</span>
            I have no personal, professional or financial relationship with any entrant that could affect my judgement,
            and I will judge fairly and independently.
          </span>
        </label>
      )}
      <div className="flex gap-2">
        <Button size="sm" disabled={busy || (needsDeclaration && !declared)} onClick={() => respond('accepted')}
          title={needsDeclaration && !declared ? 'Tick the declaration to accept' : undefined}>
          {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Check className="h-4 w-4" />} Accept
        </Button>
        <Button size="sm" variant="outline" disabled={busy} onClick={() => respond('declined')} className="border-destructive/40 text-destructive">
          <X className="h-4 w-4" /> Decline
        </Button>
      </div>
    </div>
  );
}