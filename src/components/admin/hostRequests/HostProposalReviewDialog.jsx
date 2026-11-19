import { Dialog, DialogContent, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Badge } from '@/components/ui/badge';
import ProposalReviewCard from './ProposalReviewCard';
import GoLiveCard from './GoLiveCard';

const APPROVED_STATUSES = ['approved', 'approved_and_signed', 'live'];

const STATUS_CLS = {
  approved: 'bg-emerald-500/10 text-emerald-400 border-emerald-500/30',
  approved_and_signed: 'bg-emerald-500/10 text-emerald-400 border-emerald-500/30',
  live: 'bg-blue-500/10 text-blue-400 border-blue-500/30',
  submitted_for_review: 'bg-amber-500/10 text-amber-400 border-amber-500/30',
  in_review: 'bg-amber-500/10 text-amber-400 border-amber-500/30',
  builder_started: 'bg-sky-500/10 text-sky-400 border-sky-500/30',
  intake_received: 'bg-muted text-muted-foreground border-border',
  changes_requested: 'bg-orange-500/10 text-orange-400 border-orange-500/30',
  terms_pending: 'bg-purple-50 text-purple-700 border-purple-200',
  rejected: 'bg-red-500/10 text-red-400 border-red-500/30',
};

export default function HostProposalReviewDialog({ proposal, org, invoices = [], open, onOpenChange, onRefresh }) {
  if (!proposal) return null;

  const proposalInvoices = invoices.filter(
    (i) => i.proposal_id === proposal.id || i.draft_id === proposal.id
  );
  const status = proposal.review_status || proposal.status || 'submitted_for_review';
  const isApproved = APPROVED_STATUSES.includes(status);

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-4xl max-h-[85vh] overflow-y-auto bg-muted/50 text-foreground border-border shadow-2xl">
        <DialogHeader className="border-b border-border pb-4">
          <div className="flex items-center justify-between gap-3 pr-8">
            <div className="min-w-0">
              <DialogTitle className="text-xl font-bold text-foreground">
                Challenge Application — {proposal.challenge_title || proposal.title || proposal.theme || 'Untitled'}
              </DialogTitle>
              <p className="text-sm text-muted-foreground mt-1 flex items-center gap-1.5">
                <span className="inline-block w-1.5 h-1.5 rounded-full bg-blue-500" />
                {org?.name || proposal.answers?.beneficiary_name || proposal.answers?.organisation_name || 'Unknown org'}
              </p>
            </div>
            <Badge variant="outline" className={`capitalize shrink-0 text-xs font-semibold px-3 py-1 ${STATUS_CLS[status] || STATUS_CLS.intake_received}`}>
              {status.replace(/_/g, ' ')}
            </Badge>
          </div>
        </DialogHeader>
        <div className="space-y-4">
          <ProposalReviewCard proposal={proposal} org={org} onRefresh={onRefresh} />
          {isApproved && (
            <GoLiveCard proposal={proposal} org={org} invoices={proposalInvoices} onRefresh={onRefresh} />
          )}
        </div>
      </DialogContent>
    </Dialog>
  );
}