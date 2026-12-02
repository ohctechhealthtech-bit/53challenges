import { Link } from 'react-router-dom';

/** What a payer is told before paying. Shown under every card form. */
export default function PaymentDisclosure({ kind = 'entry' }) {
  return (
    <p className="text-xs leading-relaxed text-muted-foreground">
      Prices are in Australian dollars and include GST where it applies. This is a one-off payment:
      nothing renews and you will not be charged again. {kind === 'host' ? 'A tax invoice is emailed to you once payment is confirmed. ' : ''}
      By paying you agree to the <Link to="/terms-of-use" className="underline">Terms of Use</Link>
      {kind === 'entry' ? <> and <Link to="/competition-rules" className="underline">Competition Rules</Link></> : null}.
      Questions or refund requests: <a href="mailto:hello@53challenges.com" className="underline">hello@53challenges.com</a>.
      Your rights under the Australian Consumer Law are not affected.
    </p>
  );
}
