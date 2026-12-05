import { useState } from 'react';
import { Loader2 } from 'lucide-react';
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import JudgePicker, { inviteJudges } from '@/components/admin/challenges/JudgePicker';

/** "Add judges" from the challenge list: invites judges up to the number required. */
export default function AddJudgesDialog({ challenge, onOpenChange, onDone }) {
  const [selected, setSelected] = useState([]);
  const [withdraw, setWithdraw] = useState([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const save = async () => {
    setBusy(true);
    setError('');
    const failed = await inviteJudges(challenge.id, selected, withdraw);
    setBusy(false);
    if (failed.length) {
      setError(`Some judges could not be invited: ${failed.join('; ')}`);
      onDone?.();
      return;
    }
    onDone?.();
    onOpenChange(false);
  };

  return (
    <Dialog open onOpenChange={onOpenChange}>
      <DialogContent className="max-w-2xl">
        <DialogHeader>
          <DialogTitle>Add judges · {challenge.title || challenge.theme}</DialogTitle>
        </DialogHeader>
        <p className="text-sm text-muted-foreground">
          This challenge needs {challenge.judges_required} judge{Number(challenge.judges_required) === 1 ? '' : 's'};
          {' '}{challenge.judges_invited ?? 0} invited so far ({challenge.judges_accepted ?? 0} accepted).
        </p>
        <JudgePicker
          challengeId={challenge.id}
          challenge={challenge}
          required={challenge.judges_required}
          selected={selected}
          onChange={setSelected}
          withdraw={withdraw}
          onWithdrawChange={setWithdraw}
        />
        {error && <p className="text-sm text-destructive">{error}</p>}
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>Cancel</Button>
          <Button onClick={save} disabled={busy || (selected.length === 0 && withdraw.length === 0)}>
            {busy && <Loader2 className="h-4 w-4 animate-spin" />}
            {withdraw.length ? 'Save changes' : `Invite ${selected.length || ''} judge${selected.length === 1 ? '' : 's'}`}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
