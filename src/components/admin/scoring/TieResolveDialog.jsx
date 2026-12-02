import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';

/**
 * Ties are no longer decided here. A tie is settled only as the challenge's
 * published rules say (tie-break judging, tie-break vote, joint winners, or a
 * manual decision with a reason and evidence approved by a second
 * administrator), in Admin > Results.
 */
export default function TieResolveDialog({ open, onOpenChange, row }) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>Settle this tie in Results</DialogTitle>
          <DialogDescription>
            {row?.title ? `${row.title} is tied. ` : ''}Ties are settled only as the challenge&apos;s published rules say:
            a tie-break judging round, a tie-break public vote, joint winners, or a documented decision approved by two
            different administrators. Open the Results tab to settle it.
          </DialogDescription>
        </DialogHeader>
        <div className="flex justify-end gap-2">
          <Button variant="outline" onClick={() => onOpenChange(false)}>Close</Button>
          <Button onClick={() => { onOpenChange(false); window.location.href = '/dashboard?tab=results'; }}>Open Results</Button>
        </div>
      </DialogContent>
    </Dialog>
  );
}
