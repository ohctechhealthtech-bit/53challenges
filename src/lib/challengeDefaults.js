// The standard prize budget a new challenge starts with. Admins set it in
// Masters > Challenge budget (server: MastersService.challengeDefaults).
export const STANDARD_BUDGET = {
  prize_budget_cents: 10000, split_first: 100, split_second: 0, split_third: 0, funded_by: '53 Challenges',
};

const PLACES = [['split_first', '1st Place'], ['split_second', '2nd Place'], ['split_third', '3rd Place']];

/** Prize rows for the budget: each place's share, paid by the platform and agreed. */
export function defaultPrizes(d = STANDARD_BUDGET) {
  const budget = Math.max(0, Number(d?.prize_budget_cents) || 0);
  if (!budget) return [];
  const rows = PLACES
    .map(([k, label]) => ({ label, share: Number(d?.[k]) || 0 }))
    .filter((x) => x.share > 0)
    .map((x) => ({
      label: x.label,
      amount_cents: Math.round((budget * x.share) / 100),
      type: 'cash',
      funding_status: 'confirmed',
      funding_source: d?.funded_by || '53 Challenges',
    }));
  // Rounding: any odd cent goes to 1st place, so the rows add up to the budget.
  const diff = budget - rows.reduce((s, r) => s + r.amount_cents, 0);
  if (rows.length && diff) rows[0].amount_cents += diff;
  return rows;
}
