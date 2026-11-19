import { useState } from 'react';
import { Building2, Lightbulb, Trophy } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import HostRequestDetailDialog from './HostRequestDetailDialog';

const STATUS_STYLES = {
  new: 'bg-red-500/15 text-red-400',
  in_review: 'bg-yellow-100 text-yellow-800',
  contacted: 'bg-blue-500/15 text-blue-400',
  accepted: 'bg-green-500/15 text-green-400',
  declined: 'bg-muted text-muted-foreground',
};

const PROPOSAL_STATUS = {
  submitted: { label: 'Submitted', cls: 'bg-blue-500/15 text-blue-400' },
  in_review: { label: 'In review', cls: 'bg-yellow-100 text-yellow-800' },
  changes_requested: { label: 'Changes requested', cls: 'bg-amber-500/15 text-amber-400' },
  approved: { label: 'Approved', cls: 'bg-green-500/15 text-green-400' },
  live: { label: 'Live', cls: 'bg-green-500/15 text-green-400' },
  rejected: { label: 'Declined', cls: 'bg-muted text-muted-foreground' },
};

function fmtDate(v) {
  if (!v) return '';
  const d = new Date(v);
  if (isNaN(d)) return '';
  return d.toISOString().slice(0, 10);
}

export default function HostRequestsPanel({ requests = [], onChanged }) {
  const [selectedId, setSelectedId] = useState(null);

  const merged = [...requests].sort(
    (a, b) => new Date(b.submitted_at || b.created_date || 0) - new Date(a.submitted_at || a.created_date || 0)
  );

  return (
    <div id="host-requests" className="mb-8">
      <div className="flex items-center gap-2 mb-4">
        <Building2 className="w-5 h-5 text-orange-600" />
        <h2 className="text-lg font-bold text-foreground">Host a Challenge Requests</h2>
        <Badge variant="outline" className="text-foreground">{merged.length}</Badge>
      </div>

      {merged.length === 0 ? (
        <p className="text-sm text-muted-foreground py-4 text-center">No host requests yet.</p>
      ) : (
        <div className="divide-y divide-border">
          {merged.map((r) => {
            const isProposal = r.group === 'proposals' || r.kind === 'proposal';
            const datePart = [fmtDate(r.start_date), fmtDate(r.end_date)].filter(Boolean).join(' → ');
            const proposalLine = [
              r.company_name,
              r.service_package ? `Package: ${r.service_package}` : '',
              datePart,
              r.state,
            ].filter(Boolean).join(' · ');
            const enquiryLine = `${r.company_name || ''} · ${r.contact_name || ''} · ${r.contact_email || ''}`.replace(/^ · | · $/g, '');
            const ps = isProposal && r.proposal_status ? PROPOSAL_STATUS[r.proposal_status] : null;
            const statusLabel = ps ? ps.label : (r.status || 'new').replace(/_/g, ' ');
            const statusCls = ps ? ps.cls : (STATUS_STYLES[r.status] || '');
            return (
              <button
                key={r.id}
                onClick={() => setSelectedId(r.id)}
                className={`w-full text-left flex items-center justify-between gap-4 py-3 px-2 rounded hover:bg-muted/50 ${!r.is_read ? 'bg-orange-500/10' : ''}`}
              >
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className={`inline-flex items-center text-[10px] font-semibold uppercase tracking-wide px-1.5 py-0.5 rounded ${isProposal ? 'bg-sky-500/15 text-sky-400' : 'bg-amber-500/15 text-amber-400'}`}>
                      {isProposal ? <><Trophy className="w-3 h-3 mr-1" />Application</> : <><Lightbulb className="w-3 h-3 mr-1" />Enquiry</>}
                    </span>
                    {r.not_synced && (
                      <span className="inline-flex items-center text-[10px] font-semibold uppercase tracking-wide px-1.5 py-0.5 rounded bg-red-500/15 text-red-400">
                        Not sent to main app
                      </span>
                    )}
                    {!r.is_read && <span className="inline-block w-2 h-2 bg-red-500 rounded-full" />}
                  </div>
                  <p className="font-semibold text-foreground truncate mt-0.5">
                    {r.working_title || r.challenge_title || 'Untitled'}
                  </p>
                  <p className="text-sm text-muted-foreground truncate">
                    {isProposal ? proposalLine : enquiryLine}
                  </p>
                </div>
                <div className="flex items-center gap-3 shrink-0">
                  <span className="text-xs text-muted-foreground">
                    {r.submitted_at ? new Date(r.submitted_at).toLocaleDateString('en-AU') : ''}
                  </span>
                  <Badge className={`text-xs ${statusCls}`}>
                    {statusLabel}
                  </Badge>
                </div>
              </button>
            );
          })}
        </div>
      )}

      <HostRequestDetailDialog
        open={!!selectedId}
        onOpenChange={(o) => { if (!o) setSelectedId(null); }}
        requestId={selectedId}
        row={merged.find((r) => r.id === selectedId)}
        onChanged={onChanged}
      />
    </div>
  );
}