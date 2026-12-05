# Pre-Competition Readiness System — deliverables report

Date: 2 December 2026 · Rules version `2026.12-1` · Branch `security-audit-fixes` (uncommitted)

## 1. Gap analysis (what existed, what was reused, what was added)

| Area | Before | Now |
|---|---|---|
| Challenge create/edit | One long dialog (`ChallengeFormDialog.jsx`), AI suggest, judge picker, cover media | Same dialog turned into a 9-step wizard: Details · Structure & Rules · Judges & Judging · Staffing · Finance, Budget & Prizes · Legal, Insurance & Child Safety · Technical Readiness · Marketing · Final Review & Launch Approval. It has a sticky readiness summary, per-step % and issue counts, local autosave plus a "restore draft" prompt, and server autosave of the readiness section (2 s debounce) when editing. All existing fields and the cover-video work are kept. |
| Status changes | Not gated: any admin/host path could set `active`/`voting` | Every forward move is gated **on the server** (`StageGateGuard`). See §6. |
| Judge matching | `src/lib/judgeMatching.js` (client) | Ported to the server (`JudgeMatcher.java`) with the same weights. Hard blocks are added, plus suggest, auto-fill and invite. |
| Compliance | Compliance gate / rules pages, host agreement sign-off | Reused: `legal.compliance_review` reads the existing compliance-gate status. The host agreement acceptance is recorded per policy version. |
| Results | `ResultsService` calculate → approve → publish | Publishing now also needs the `results.*` gate (unresolved ties block it). |
| Platform records | None | Platform register (`readiness_record` kind `platform`) holding insurance, policies, staff, payment config, tax config, child-safety config, judge policy and templates. Challenges inherit these records. Saving a record re-assesses every upcoming challenge, and a material change clears its approval. |
| Admin overview | None | Admin → **Readiness** tab: filters, per-challenge %/blockers/category bars, shared problems, tasks & notices, platform register, weights and manual runs. |
| Public preview | `/coming-soon` lists LaunchCompetition items (unchanged) | New `/coming-soon/:id`: shows approved information only. |

## 2. Entity / schema / API changes

**DDL `migration/ddl/017-readiness.sql` — must be run on the live DB before deploying** (`ddl-auto` is `none`):
- `readiness_record` (id PK, kind, challenge_id, content JSON, updated_by, updated_date; indexed on kind and kind+challenge). Kinds: `platform`, `weights`, `snapshot:<cid>`, `grandfather:<cid>`, `task:<cid>:<code>`, `notification:<cid>:<code>:<status>`, `approval`, `evidence`, `acceptance`.
- `readiness_audit` (identity id, challenge_id, action, actor, detail JSON, created_date). Actions include evaluation_changed, transition_allowed, transition_refused, transition_grandfathered, verify, platform_save and so on.

**Challenge data:** wizard data is stored under the `readiness` key of `challenge_settings`, so no column changes. The pre-launch stage is stored in the `readiness_stage` setting. That setting is write-protected: `ChallengeCatalog.apply()`/`updateSetting()` reject it, and only `updateReadinessStage()` (through the gate) may change it.

**API:** `POST /api/apps/{appId}/functions/readiness` with `action`:
- Owner or admin: `report, evaluate, save_config, verify, run_checks, set_stage, accept_policy, preview_calc, tasks, audit, dashboard, weights_get`. Hosts see only their own challenges.
- Admin only: `suggest_judges, invite_judges, notifications, notification_read, platform_types, platform_list, platform_save, platform_approve, platform_retire, weights_save, daily_run, migrate`
- Public: `public_preview`
- Errors: a gate refusal returns **409** with `blockers[]`; permission errors return 403; bad input returns 400.

**Edited backend:** `ChallengeCatalog` (create/update gate, `readiness_stage` protection, `preview()`), `ResultsService.publish`, `GateEvaluator.advanceChallenge`, `HostSignoffService.openNative`, `HostPortalController`. Each takes the guard through an `ObjectProvider` to avoid a bean cycle.

**Frontend:**
- New: `src/lib/readinessApi.js`, `src/components/readiness/*`, `src/pages/ChallengePreview.jsx`.
- Edited: `ChallengeFormDialog.jsx`, `Dashboard.jsx`, `AdminTabStrip.jsx`, `App.jsx` (route `/coming-soon/:id`).

## 3. Formulas (all money in integer cents; no hard-coded GST)

- **Judge workload**: required judges = ⌈entries × minutes per entry × (100 + contingency %) ÷ (6000 × hours per judge)⌉, computed in integers. The spec example gives 5.
- **Staffing**: moderation hours = entries × moderation minutes ÷ 60, plus support and technical roles at configured ratios. Only *assigned* hours count towards cover; suggested hours never count. Hours a person already has on other challenges are added before the capacity check, which flags over-allocation.
- **Finance**: gross = entries × fee. Payment fees = gross × fee_bps ÷ 10000 + fixed fee × entries. Sponsorship counts only if *confirmed*. Net, break-even entries and prize coverage are reported. Tax is applied only when a tax config is registered (rate in bps).
- **Marketing plan**: milestones at 60/45/30/21/14/7/1/0 days before opening. They compress when the run-up is shorter and are never scheduled in the past.
- **Funnel forecast**: reach → visits → registrations → entries, using configured conversion rates. It is always labelled `forecast`.
- **Readiness %**: an item's credit is 1 if verified, 0.5 if pending review, and 0 otherwise. Critical items weigh 2 and others 1. N/A items are excluded. Category % is weighted credit ÷ weighted maximum. Overall % applies the category weights (defaults: details 10, structure 15, judging 10, staffing 15, finance 15, legal 15, technical 15, marketing 5; editable, must sum to 100). **Any critical blocker caps the overall % at 99, and a critical blocker always blocks.**
- **Permitted stage** = the stage just before the earliest stage that has an unsatisfied critical item.

## 4. Automatic vs human-approved requirements

- **Auto-verified from data or checks.** These cannot be manually approved:
  - details.*
  - structure.weights/criteria/capacity/rounds
  - judging.panel_size/conflicts/agreements/screening/training
  - staffing.*
  - finance.payment_config/budget
  - legal.insurance (against the register, covering the competition's end date)
  - legal.policies
  - child.messaging/pii (platform config)
  - tech.* (from Run Readiness Checks)
  - marketing.plan
  - results.ties
- **Manual sign-off (pending review until a person approves).** The approval is pinned to a config hash, so a later change expires it. Items:
  - structure.rules/tie_break/conflict_policy/results_approver
  - finance.refund_policy/approval/tax/prize_funding
  - legal.compliance_review/risk_register/critical_risks/permit/voting_opinion/copyright
  - marketing.approvals/claims/preview
  - results.approved
  - Restricted items need an administrator, and a host may not approve their own.
- **Statutory items.** These cannot be overridden and need an evidence reference: legal.promoter, legal.terms, child.guardian_consent, staffing.wwcc.
- **AI never certifies compliance.** Legal and child-safety items are produced by rules, and the wording is "requires review" or "verified by <person>".

## 5. Test results

- `ReadinessEngineTest` (28 tests) and `ReadinessGateIntegrationTest` (13 tests) all pass. They cover the 16 scenarios:
  - s01 free adults-only photo competition (N/A items)
  - s02 paid with minors
  - s03 multi-round national
  - s04 public voting
  - s05 insufficient judges
  - s06/s06b expired insurance, and insurance expiring before the end
  - s07 unconfirmed prize
  - s08 missing guardian consent
  - s09 conflicted judge
  - s10 insufficient staff / over-allocation
  - s11 unresolved tie
  - s12 failed technical check
  - s13/s13b all verified = 100%, and a critical blocker always blocks
  - s14/s14b approval invalidated by change, and evidence older than 7 days
  - s15 API bypass (create active, status update, naming the stage directly, pre-launch stage)
  - s16 migration grandfathers live competitions
  - Also: host self-approval, statutory evidence, platform reassessment, idempotent tasks and notifications, task auto-close, closing never gated.
- Full backend suite: 506 tests. All pass except **one pre-existing, unrelated failure**: `CustomSessionVerifierTest.verifiesATokenMintedByTheJavaScriptImplementation`. Its hard-coded token expired on about 25 Oct 2026, so the test needs a fresh fixture.
- Frontend: `npx vite build` succeeds and ESLint is clean on all new and edited files.
- **Not verified in a browser.** The local preview pane could not reach the Vite dev server, and the admin wizard needs the Spring backend and an admin login.

## 6. Migration report

- Run `017-readiness.sql`, deploy, then run Admin → Readiness → Weights & runs → **Run migration** once.
- Migration is non-destructive:
  - Every challenge not in draft (or live) with no snapshot is marked `grandfather:<cid>`. Its gates become advisory: transitions are allowed but audited as `transition_grandfathered`, and blockers still show.
  - Drafts are evaluated normally.
  - No challenge's status, dates or data are changed.
  - A live competition is **never** auto-cancelled or moved back. It gets a `critical_live` notice instead.
- A snapshot record is written on every evaluation. This stops a challenge that was gated once from later being mistaken for a legacy one.
- The daily run (06:15 Australia/Sydney, `app.readiness.daily-cron`) re-evaluates, opens/reopens/closes tasks, and sends insurance reminders at 60/30/14/7 days and at expiry. It is idempotent.

## 7. Known limitations / follow-ups

1. EOI and registration capture flows are not built. The Coming Soon / EOI / Registration Open stages are gated, public-preview states only.
2. Notifications are stored in-app and sent to hosts as `HostNotification`. No email is sent yet (templates exist in the platform register).
3. When `GateEvaluator` (automatic lifecycle) or `HostSignoffService` hits a gate refusal, the challenge is held at its current stage silently. The refusal is audit-logged and raised as a task, but no toast is shown.
4. "Owner" (used for host visibility and the no-self-approval rule) is the union of: the host linked to the challenge through the host portal, `created_by` when the content type is `host_managed`, and any `readiness.host_emails`. An admin-created challenge with none of these has no host owner, so only admins act on it.
5. Technical checks are non-invasive. The payment check validates the Stripe key format without making a charge, and the email check confirms configuration without sending.
6. The pre-existing expired-token test failure noted in §5.
