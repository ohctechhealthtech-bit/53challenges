/**
 * The host's consents, one tick each. All are required to send the request;
 * when an admin converts it, the matching launch-checklist ticks start ticked.
 */
export const HOST_CONSENTS = [
  { key: 'consent_terms', label: 'I agree to the 53 Challenges terms, community rules and judging rules for this challenge.' },
  { key: 'consent_prizes', label: 'Any prizes we offer are funded, and we will deliver them to the winners within 30 days of the results.' },
  { key: 'consent_content', label: 'We have the right to use the name, logo and materials we supply. Entrants keep the copyright in their entries.' },
  { key: 'consent_child_safety', label: 'We follow the child-safety and privacy policies: no direct contact with young entrants and no collecting their personal details.' },
  { key: 'consent_review', label: '53 Challenges reviews the challenge before it goes live and may adjust details so it meets these rules.' },
];

export default function ConsentsStep({ answers, set }) {
  const all = HOST_CONSENTS.every((c) => answers[c.key]);
  return (
    <div className="space-y-3">
      {HOST_CONSENTS.map((c) => (
        <label key={c.key} className="flex cursor-pointer items-start gap-3 rounded-xl border border-border p-3 hover:border-primary/50">
          <input type="checkbox" className="mt-1 h-4 w-4 accent-primary" checked={!!answers[c.key]}
            onChange={(e) => set(c.key, e.target.checked)} />
          <span className="text-sm">{c.label}</span>
        </label>
      ))}
      <button type="button" className="text-sm font-semibold text-primary hover:underline"
        onClick={() => HOST_CONSENTS.forEach((c) => set(c.key, !all))}>
        {all ? 'Untick all' : 'I agree to all of the above'}
      </button>
    </div>
  );
}
