import { safeExternalUrl } from '@/lib/safeUrl';
import { useEffect, useState } from 'react';
import { base44 } from '@/api/base44Client';
import { getSessionToken } from '@/lib/appSession';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { toast } from 'sonner';
import { Send, RefreshCw, CheckCircle2, Clock, XCircle, FileText, Sparkles } from 'lucide-react';

const STATUS_STYLE = {
  none: 'bg-muted text-muted-foreground',
  pending: 'bg-amber-500/15 text-amber-400',
  paid: 'bg-emerald-500/15 text-emerald-400',
  expired: 'bg-rose-500/15 text-rose-400',
};
const STATUS_LABEL = { none: 'No quote sent', pending: 'Awaiting payment', paid: 'Paid', expired: 'Link expired' };
const STATUS_ICON = { none: FileText, pending: Clock, paid: CheckCircle2, expired: XCircle };

/** The server's own message from a refused call, not axios's "status code 400". */
function errorText(e, fallback) {
  const data = e?.response?.data ?? e?.data;
  const err = data?.error;
  if (typeof err === 'string') return err;
  if (err?.message) return err.message;
  return fallback;
}

const callQuote = async (body) => {
  const res = await base44.functions.invoke('hostRequestQuote', { ...body, session_token: getSessionToken() });
  return res.data;
};

export default function HostRequestQuotePanel({ request, onChanged }) {
  const [amount, setAmount] = useState(request.quote_amount ? String(request.quote_amount) : '');
  const [notes, setNotes] = useState(request.quote_notes || '');
  const [busy, setBusy] = useState('');
  const [aiNote, setAiNote] = useState('');
  // Quotes are made by this app's server now (see HostQuoteService); a quote
  // sent before that is still described by the request's own fields.
  const [quote, setQuote] = useState(request.payment_link_url ? {
    payment_status: request.payment_status || 'pending',
    payment_link_url: request.payment_link_url,
    payment_link_expires_at: request.payment_link_expires_at,
    quote_sent_at: request.quote_sent_at,
    payment_paid_at: request.payment_paid_at,
  } : null);
  const status = quote?.payment_status || 'none';

  const applyQuote = (q) => {
    if (!q || q.payment_status === 'none') return;
    setQuote(q);
    if (q.quote_amount) setAmount(String(q.quote_amount));
    if (q.quote_notes) setNotes(q.quote_notes);
  };

  useEffect(() => {
    let active = true;
    callQuote({ action: 'status', request_id: request.id })
      .then((q) => { if (active) applyQuote(q); })
      .catch(() => { /* the panel still works without the saved state */ });
    return () => { active = false; };
  }, [request.id]);

  const StatusIcon = STATUS_ICON[status] || FileText;

  const aiEstimate = async () => {
    setBusy('ai');
    setAiNote('');
    try {
      const ctx = [
        `Working title: ${request.working_title || '—'}`,
        `Company: ${request.company_name || '—'}`,
        `Industry: ${request.industry || '—'}`,
        `Challenge type: ${request.challenge_type || '—'}`,
        `Description: ${request.description || '—'}`,
        `Main goal: ${request.main_goal || '—'}`,
        `Participants: ${request.participants || '—'}`,
        `Expected participants: ${request.expected_participants || '—'}`,
        `Geographic scope: ${request.geographic_scope || '—'}`,
        `Launch timeframe: ${request.launch_timeframe || '—'}`,
        `Budget range: ${request.budget_range || '—'}`,
        `Prize format: ${request.prize_format || '—'}`,
        `Additional notes: ${request.additional_notes || '—'}`,
      ].join('\n');
      const res = await base44.integrations.Core.InvokeLLM({
        prompt: `You are a pricing specialist for "53 Challenges", an Australian creative-challenge platform that runs hosted creative challenges for organisations. Estimate a fair hosting quote in AUD, including GST, for this enquiry.\n\nEnquiry details:\n${ctx}\n\nTypical platform pricing reference: self-serve challenges start around $1,500–$3,000; assisted/managed challenges $4,000–$12,000; large national or enterprise campaigns $15,000+. Add for extra participants, longer runs, public voting, prize administration, marketing boost.\n\nReturn a recommended quote amount (number, AUD including GST), a short notes line describing what the quote covers, and a one-line reasoning. Be conservative and realistic.`,
        response_json_schema: {
          type: 'object',
          properties: {
            amount: { type: 'number' },
            notes: { type: 'string' },
            reasoning: { type: 'string' },
          },
          required: ['amount', 'notes'],
        },
      });
      const data = typeof res === 'string' ? JSON.parse(res) : res;
      if (data?.amount) setAmount(String(Number(data.amount).toFixed(2)));
      if (data?.notes) setNotes(data.notes);
      setAiNote(data?.reasoning || '');
      toast.success('AI estimate ready — review before sending');
    } catch (e) {
      toast.error(e?.message || 'AI estimate failed');
    } finally {
      setBusy('');
    }
  };

  const send = async () => {
    const amt = Number(amount);
    if (!amt || amt <= 0) { toast.error('Enter a valid quote amount'); return; }
    setBusy('send');
    try {
      const q = await callQuote({ action: 'send_quote', request_id: request.id, amount: amt, notes });
      applyQuote(q);
      if (q?.email_sent === false) {
        toast.warning(`Payment link created, but the email to ${q.contact_email} could not be sent. Copy the link below and send it yourself.`);
      } else {
        toast.success(`Quote sent to ${q?.contact_email || request.contact_email}`);
      }
      onChanged?.();
    } catch (e) {
      toast.error(errorText(e, 'Failed to send quote'));
    } finally {
      setBusy('');
    }
  };

  const refresh = async () => {
    setBusy('refresh');
    try {
      applyQuote(await callQuote({ action: 'check_status', request_id: request.id }));
      onChanged?.();
    } catch (e) {
      toast.error(errorText(e, 'Could not refresh payment status'));
    } finally {
      setBusy('');
    }
  };

  return (
    <div className="border rounded-lg p-4 bg-card space-y-3">
      <div className="flex items-center justify-between gap-2 flex-wrap">
        <h3 className="font-semibold text-sm flex items-center gap-2"><FileText className="w-4 h-4" /> Quote & Payment Link</h3>
        <span className={`inline-flex items-center gap-1 text-xs font-medium px-2.5 py-1 rounded-full ${STATUS_STYLE[status]}`}>
          <StatusIcon className="w-3.5 h-3.5" /> {STATUS_LABEL[status]}
        </span>
      </div>

      <div className="grid sm:grid-cols-[140px_1fr] gap-2 items-start">
        <div>
          <label className="text-xs font-medium text-muted-foreground">Quote amount (A$, incl. GST)</label>
          <Input type="number" min="0" step="0.01" value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="0.00" className="h-9" />
          <Button size="sm" variant="outline" onClick={aiEstimate} disabled={busy === 'ai'} className="mt-1.5 gap-1.5 text-xs w-full">
            <Sparkles className={`w-3.5 h-3.5 ${busy === 'ai' ? 'animate-spin' : ''}`} /> {busy === 'ai' ? 'Estimating…' : 'AI estimate'}
          </Button>
        </div>
        <div>
          <label className="text-xs font-medium text-muted-foreground">Notes / inclusions (optional)</label>
          <Textarea rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="e.g. Self-serve package, 4-week run, public voting…" />
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <Button size="sm" onClick={send} disabled={busy === 'send'} className="gap-2 bg-orange-600 hover:bg-orange-700 text-white">
          <Send className="w-4 h-4" /> {quote?.payment_link_url ? 'Resend quote & link' : 'Send quote & payment link'}
        </Button>
        {quote?.payment_link_url && (
          <Button size="sm" variant="outline" onClick={refresh} disabled={busy === 'refresh'} className="gap-2">
            <RefreshCw className={`w-4 h-4 ${busy === 'refresh' ? 'animate-spin' : ''}`} /> Refresh payment status
          </Button>
        )}
      </div>

      {quote?.payment_link_url && (
        <div className="text-xs text-muted-foreground space-y-1 border-t pt-2">
          <p><span className="font-medium text-muted-foreground">Sent:</span> {quote?.quote_sent_at ? new Date(quote.quote_sent_at).toLocaleString('en-AU') : '—'}</p>
          <p><span className="font-medium text-muted-foreground">Link expires:</span> {quote?.payment_link_expires_at ? new Date(quote.payment_link_expires_at).toLocaleString('en-AU') : '—'}</p>
          {status === 'paid' && quote?.payment_paid_at && (
            <p className="text-emerald-600 font-medium"><CheckCircle2 className="w-3.5 h-3.5 inline" /> Paid on {new Date(quote.payment_paid_at).toLocaleString('en-AU')}</p>
          )}
          <p className="break-all"><span className="font-medium text-muted-foreground">Payment link:</span> <a href={safeExternalUrl(quote?.payment_link_url)} target="_blank" rel="noreferrer" className="text-blue-600 hover:underline">{quote?.payment_link_url}</a></p>
        </div>
      )}

      {aiNote && (
        <p className="text-[11px] text-muted-foreground bg-muted/50 border rounded p-2"><span className="font-medium text-muted-foreground">AI reasoning:</span> {aiNote}</p>
      )}

      <p className="text-[11px] text-muted-foreground">The payment link expires 24 hours after sending. Edit the amount and resend any time — a fresh link replaces the old one.</p>
    </div>
  );
}