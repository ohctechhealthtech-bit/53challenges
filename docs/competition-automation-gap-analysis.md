# Competition automation — gap analysis and build plan

Spec: "Automated Public Voting, Finalist Selection, Judging and Result Publication System" (29 sections).
Surveyed 2 December 2026 against branch `security-audit-fixes` (including uncommitted work from today's sessions).

Java paths are relative to `server/src/main/java/com/fiftythree/challenges/`. Frontend paths start with `src/`.

**Key:** ✅ exists · 🟡 partial · ❌ missing

---

## 0. The five things to decide first

These change the shape of everything below, so they come before any code.

1. **The order of the competition doesn't match the spec.**
   - The spec: public vote → top 10 by votes become finalists → judges score only the finalists → results.
   - Today: judges score every approved entry, then `SeasonService.selectFinalists` (`operations/SeasonService.java:200`) picks finalists from the *combined judge + public* ranking. After that, an optional final public round runs among the finalists.
   - Both models are legitimate. The spec's model means the vote decides who gets judged.
   - **Decision needed:** adopt the spec's order for new challenges, keep today's order for challenges already running, and store the model on each challenge.
2. **There are two judging systems and two result calculators.**
   - Judging: the live judging code (`judging/local/*`, the `/judge` page) runs alongside an older one (`judging/JudgeScoringController.java`, the `/judge-portal` page).
   - Results: the main calculator (`results/ResultsService`) runs alongside an older calculator (`judging/CombinedResultsController` + `ScoringService`). The older one writes the `CombinedResult` table, which the audit sign-off and part of the public pages still read.
   - The spec asks for one authoritative calculator.
   - **Recommendation:** retire the older judging system and the older calculator. The vote page, Hall of Fame and home page already read published results first (done earlier today).
3. **Who approves results.** Today only admins can approve, and it takes two different admins (submit, then approve). The spec allows "administrator or authorised challenge host".
   - **Decision needed:** may a host approve, or only admins?
4. **What runs scheduled jobs in production.**
   - The status updater (`lifecycleTick`) is an endpoint that nothing calls in production.
   - Spring `@Scheduled` jobs do run inside the server, but they have no job record or locking.
   - **Recommendation:** run everything from the server with a database job record and a lock. Keep the endpoint so it can be called by hand.
5. **Notifications to minors.** The spec expects guardian-routed communication.
   - **Decision needed:** confirm that every competition email about a minor goes to the verified guardian, with the child copied only where consent allows. Today only approval emails are routed this way (`mail/GuardianNotifyController.java`).

---

## 1. Section-by-section status

### §2 Challenge configuration — 🟡
| Setting | Status | Where / gap |
|---|---|---|
| Voting open / close date-time | ✅ | `voting_starts_at` setting and `voting_ends_at` column; admin form `src/components/admin/ChallengeFormDialog.jsx:450`. The host wizard has dates only (`src/components/host/apply/DatesStep.jsx`). |
| Competition time zone | ❌ | Not stored. A date entered without a time becomes midnight **UTC** (`catalog/ChallengeCatalog.java:794-799`), which is 10–11am in Sydney. |
| Finalist count (default 10) | 🟡 | `influence.finalist_positions` defaults to 10 (`SeasonService.java:173`), but it isn't on the creation form. The feed hard-codes 5 (`feed/LatestEntriesController.java:40`). |
| Judging panel | 🟡 | Invitations and accepted panel exist (`judging/local/JudgingStore.java:436-569`). `judges_required` is for display only. |
| Judging start / deadline | ❌ | The judge console shows the voting end date as the "due date" (`judging/local/JudgePortal.java:331`). |
| Criteria and weights | 🟡 | Four fixed criteria, 0–25 each, unweighted (`JudgingStore.java:55-66`). Not configurable per challenge. |
| Public vs judge weighting | ✅ | 70/30 by default, locked after Draft (`ChallengeCatalog.java:314-320`). |
| Finalist tie-break rules | ❌ | Today every entry tied at the cut-off is included, so the finalist count can be exceeded. |
| Final tie-break rules, places, prize categories, People's Choice | ✅ | `results/CompetitionRules.java:35-77`; editor `src/components/challenges/rules/CompetitionRulesFields.jsx`. |
| Approval authority | 🟡 | Two different admins, fixed. |
| Judge reminder frequency | ❌ | |
| Homepage promotion duration | ❌ | Only a yes/no `is_featured` flag. |
| Validation at creation | 🟡 | Rules are validated (`CompetitionRules`); dates and counts are not cross-checked. |

### §2 Rules shown before entry and locked after — 🟡
- **Shown before entry:** ✅ `src/pages/ChallengeIntro.jsx:201-207` shows the challenge's published rules, its weighting and the rules version.
- **Locked:** rules lock when the challenge **leaves Draft**, not when the first entry arrives (`ChallengeCatalog.java:354-376`). Amendments with a reason are allowed until results are calculated (`results/ResultsService.java:722`).
- **Still editable after entries arrive:** dates, the voting window and `judges_required`.

### §3 Automatic voting closure — 🟡
- **Server rejects late votes:** ✅ `catalog.votingClosedReason` compares server time with the stored close time (`ChallengeCatalog.java:593-611`, called from `vote/CastVoteController.java`).
- **Frontend:** ✅ "Voting closed" messages exist (`src/pages/ChallengeFinalists.jsx:264-292`). The browser clock decides the button state (`src/lib/challenges-data.js:148`), but the server enforces the close regardless.
- **Fraud checks:** 🟡 `vote/VoteFraudController.java` detects duplicate-account inboxes and hourly spikes and **auto-excludes** the votes it flags, with a `VoteAuditLog`. Counts already ignore excluded votes (`vote/VoteRepository.java:25-34`). It only runs when an admin triggers it.
- **Automatic actions at close:** ❌ The status updater (`lifecycle/LifecycleTickController.java:105`) would set the status to `closed`, but nothing calls it.
  - There is no validation run, no frozen vote snapshot, no final leaderboard record and no automatic finalist selection.
  - Admin-managed challenges are never closed automatically (`:128`).
- **Pausing when suspicious votes could change the result:** ❌
- **Other gaps in vote handling:**
  - **Manual exclude and restore:** done in the browser through the entity API (`src/pages/VoteFraudDashboard.jsx`). There is no server endpoint, and a restore leaves `excluded_at` set.
  - **Stale entry counts:** `entry.vote_count` is recalculated only when a vote is cast or removed, so it goes stale after an exclusion. The totals queries themselves are correct.
  - **Fraud thresholds** are hard-coded: 10 or more votes in an hour and over 50% of an entry's votes (`vote/VoteFraudController.java:43-44`).
  - **Locked results:** neither casting votes nor the fraud check looks at `results_locked`.
  - **Final-round voting:** `openFinalRound` says voting is limited to finalists, but `CastVoteController` doesn't enforce that.

### §4 Top-10 finalist selection — 🟡
- **Exists:** `SeasonService.selectFinalists` (`operations/SeasonService.java:200-221`) sets `is_finalist` and the `finalists_confirmed` gate. Admin-triggered.
- **Gaps:**
  - It ranks on the combined official award, not verified votes.
  - It doesn't apply a published tie-break.
  - There is no "Finalist Selection Review Required" status.
  - There is no division-aware selection model.
  - It has no vote-integrity hold.
- **Eligibility:** only approved entries are used (`JudgingStore.round()` :579), and excluded votes are dropped.
  - Entries can only be approved, pending or rejected. There is **no disqualified status**, and "withdrawn" is set only when an account is deleted.
  - The season exclusion list (organiser, judge, staff, family) isn't applied when finalists are selected.
- **Other caps and inconsistencies:**
  - `finalist_week` is never set.
  - The public feed caps finalists at 5 (`feed/LatestEntriesController.java:40`), and the older `src/components/dashboard/FinalistManager.jsx` also hard-codes 5.
  - Pathway `promote_winners` reads the older `CombinedResult` table, not the published winners.

### §5 Finalist recognition (achievements, card, sharing) — ❌
- No achievement or badge entity exists. `src/pages/Profile.jsx` and `src/components/profile/*` show completed challenges, a streak card and growth stats.
- No recognition card or image generation exists. The only document generation is PDF invoices (`host/InvoiceDocument`), which could be reused for certificates.
- Guardian consent scopes for public display exist (`scopes_public_display_name`, `scopes_publication_of_entry_media`, `scopes_promotional_reuse`), along with `GuardianConsentService.isVisibleToPublic` / `maskMinorName`. The sharing rules can build on these.
- **Privacy gap:** the new public winners actions (`challengeEngine` `results` / `champions`) check only `guardian_approval_status`, not these publication scopes. They should check the scopes before any child's winner is shown publicly. This is a quick fix that can go in before Phase 1.
- `Profile.jsx` is private only, and there is no public profile route.
- OpenPDF is already a dependency, so certificates can reuse it.

### §6–7 Finalist and non-finalist emails — ❌
- Mail sending exists (`mail/MailService.java` with send, sendRich and trySend, plus the `mail/BrandedEmail.java` template).
- No competition emails are sent.
- No delivery record, retry or dedupe exists. A failed send is only logged (`MailService.java:109,153`).
- Marketing has its own unsubscribe (`marketing/`). Transactional mail has no separate channel, but it doesn't mix with marketing either.

### §8 Judging stage activation — 🟡
- **Invite, accept and panel sync:** ✅
- **Judge conflict rule:** ✅ (added today) A judge can't enter or vote in their own challenge, and a person who has entered can't be invited to judge it (`judging/JudgeConflictService.java`, `JudgingStore.invite`).
- **Allocating finalists to judges:** ❌ Every accepted judge scores every approved entry. The older system's per-entry assignments are read but never created.
- **Screening and conflict-of-interest declarations:**
  - Screening is advisory only (readiness `judging.screening`, `judging.conflicts`).
  - Attestations are stored but not checked when a score is saved; the check happens only in the browser.
  - The admin views hard-code `recusals:[]` and `with_conflicts:0` (`judging/local/AdminJudgingActions.java:255-257,408`).
- **Judging stage status:** ❌ `lifecycle_status` never becomes `judging` (`ChallengeCatalog.java:707-718` only reads it).

### §9 Judge console — 🟡
- **Shows today:** assignments, entries scored out of total, due date, rubric, panel progress, variance alerts and policies (`judging/local/JudgePortal.java:124-396`).
- **Blind judging is enforced on the server:** entries reach judges with an anonymous label and no name, email or state (`JudgePortal.java:216-240`). Vote counts aren't sent, and other judges appear as "Judge A/B".
- **Gaps:**
  - **Drafts:** saved only in the browser (`src/lib/judgeRubric.js`). Every save on the server is treated as "submitted".
  - **Statuses:** only to_score, scored and locked exist, not the six in the spec.
  - **Locking:** a submitted score is **not** locked; the judge can re-save it until results are locked.
  - **Returned for review:** no such status.
  - **Instructions, remaining time and support:** shown only in part.
- Score input now validates as you type (today, `src/components/judge/ScoreInput.jsx`).

### §10–11 Judge emails and twice-daily reminders — ❌
- Judging sends no email at all.
- Scheduled reminders exist only for host approvals (`moderation/ApprovalReminderService.java`, with its own reminder table). It's a usable pattern.
- Only one job uses a time zone (`readiness/ReadinessScheduler.java`, Australia/Sydney).

### §12 Workload monitoring — 🟡
- Progress per judge and overall exists (`AdminJudgingActions.java:273-289,356-363`).
- Overdue detection, "not started" lists and replacement tracking don't exist.
- A judge who is withdrawn still has their scores counted: `round()` doesn't filter by panel membership (`JudgingStore.java:581-584`).

### §13 Automatic judging completion → calculation — ❌
Calculation is admin-triggered only (`results.calculate`). Nothing detects that judging is complete.

### §14 Result calculator — ✅ (one gap)
- **Supported:** `results/ResultsEngine` + `ResultsService` cover judges-only, combined, People's Choice, divisions, several places, primary and secondary tie-breaks, joint winners, tie-break rounds and votes, and a manual decision needing two admins.
- **Safety:** results are versioned with a SHA-256 hash, guarded by optimistic locking, idempotent, and well tested (`ResultsEngineTest`, `ResultsServiceTest`).
- **Gap:** the calculator ranks **all approved entries** and ignores `is_finalist`. Under the spec's order it must rank only the confirmed finalists, while People's Choice may still use all entries, as the rules say.

### §15 Separate completion and publication statuses — 🟡
- `challenge_result.status` already runs separately from the challenge status: draft → calculating → provisional → tie_break_pending → awaiting_approval → finalized → published (`migration/ddl/016-results-and-winners.sql`).
- **Missing:** the challenge-level statuses "Judging in Progress" and "Completed — Results Pending Approval", and the public message "Results are undergoing final review".

### §16–17 Approval task and console — 🟡
- **Exists:** the two-admin submit/approve flow. Approval re-runs the calculation, refuses if anything changed, and records `approval_refused`. The console (`src/components/admin/ResultsTab.jsx`) shows awards, rows, ties, winners, blockers and the audit history (last 100 entries).
- **Console is missing:** finalists, individual assessments, an integrity report, a conflict-of-interest report, disputes, a publication preview, a hold option, scheduled publication, and an approval task or notification.
- **Score editing:** admins **can** save a score for any judge until results are published (`AdminJudgingActions.java:415-419`, stamped `amendedBy`). §17 forbids this.

### §18 Corrections and disputes — 🟡
- **Exists:** `ResultsService.correct()` needs a reason, creates a new version and withdraws winner badges.
- **Missing:**
  - a formal review request with evidence, reviewer and assessment
  - per-assessment reopening; today the whole panel unlocks
  - score history: corrected scores **overwrite** the old ones
  - a dispute entity

### §19–21 Publication side effects and winner/finalist notices — 🟡
- **`publish()` today:** sets `is_winner`, locks the panel, sets the result to published and writes an audit entry. It refuses unless the result is finalized.
- **Public display:** ✅ (today) the vote page, Hall of Fame and home champions read the published winners (the `challengeEngine` `results` / `champions` actions, `src/components/challenges/PublishedWinners.jsx`).
- **Prize payouts:** 🟡 an admin generates them with the `prizeLedger` `generate_payouts` action (`prize/PrizeLedgerController.java:173-240`), which requires the audit sign-off. They aren't automatic.
  - **Rounding:** joint shares are split down to the cent, so they can add up to less than the prize (100 ÷ 3 = 3 × 33.33).
  - **Storage and display:** amounts are stored as doubles, and `PrizeLedgerCard` has no AUD formatting.
- **Missing:** winner and finalist notifications, achievements, certificates and cards.

### §22 Hall of Fame — 🟡
- Reads published first places, then older audited results, then the Base44-era `SeriesStanding` (`src/hooks/useChampions.js`).
- No stored Hall of Fame record exists, and there are no filters for year, discipline, division, award, level or state.
- The live leaderboard still subscribes to Base44 `Vote` (`src/pages/HallOfFame.jsx:49`).
- **Older sources are invisible to visitors:** `CombinedResult` and `SeriesStanding` are admin-only entities, so signed-out visitors see only the published champions.
- **No limit:** the `champions` action has no filters and no row limit.
- **Homepage:** the strip is the homepage section "fame" (`src/lib/homepageSettings.js:44`) and has no time window.

### §23 Homepage "Celebrating Our Latest Winners" (24h) — ❌
- `src/components/home/LatestWinners.jsx` exists but **isn't used anywhere**.
- There is no showcase record with start and expiry times.

### §24 Event-driven automation matrix — ❌
There is no event bus or job record. Every step is admin-triggered.

### §25 Australian suitability — 🟡
- **Exists:** AUD formatting, consent scopes, child display rules (first name and state only), blind judging, and no random tie-breaks (tie-breaks are rule-based, with a vote or a decision by two admins).
- **Missing:** time-zone and daylight-saving handling per challenge, and a check that competition mail stays separate from marketing under the Spam Act.

### §26 Reliability and security — 🟡
- **Score storage:** no history, no unique key on panel + entry + judge, and no `@Version`. Saving scans the table with `findAll()` (`JudgingStore.java:628`).
- **Jobs and notifications:** no job record, lock, notification-delivery record or retry.
- **Result versioning:** sound.

### §27 Audit trail — 🟡
- Separate logs: `result_audit`, `JudgingAuditLog` (written only by the older judging system), `VoteAuditLog`, `ComplianceAuditEvent` and `ReadinessAudit`.
- No log covers judge notifications, the showcase, Hall of Fame updates or automated actions.

### §28 Tests — 🟡
- Strong coverage for the calculator, approval and payouts.
- None for scheduling, finalist selection, notifications, reminders or the publication side effects.

---

## 2. Cross-cutting risks found

1. **Status updates never run in production.** Nothing calls `lifecycleTick`, so challenges only move between stages when an admin acts.
2. **Background jobs have no lock or record.** If they ran twice they could double-act. This is safe today only because there are no consequential jobs yet.
3. **Two judging systems and two calculators** can disagree about who won.
4. **Scores are overwritten in place**, with no unique key and no history. Two saves at the same moment can create duplicate rows.
5. **Admins can enter or alter judge scores** until results are published.
6. **Drafts are kept only in the judge's browser.**
7. **Finalists aren't allocated to judges**, and the calculator ignores finalist status.
8. **Emails have no delivery record, retry or dedupe**, and only hosts get in-app notifications.
9. **There is no dispute or review-request record.**
10. **Dates without a time are stored as midnight UTC**, and there is no time zone per challenge.
11. **A withdrawn judge's scores still count.**
12. **The Hall of Fame still partly reads Base44-era data**, and the homepage winners component isn't used.
13. **Public winner display ignores the guardian publication scopes** (see §5). This is a quick fix to make before Phase 1.
14. **Vote counts are stale after an exclusion**, and manual exclude and restore happen only in the browser.
15. **There is no disqualified status for entries**, and exclusions aren't applied when finalists are chosen.
16. **Prize splits can add up to less than the prize**, and amounts are stored as doubles.

---

## 3. Proposed phases

Each phase ships on its own with tests and migrations, and doesn't disturb challenges already running (§28.30). Challenges are tagged `automation_version` so the new flow applies only to challenges created after a phase ships, or to ones an admin opts in.

### Phase 1 — Automation backbone, voting closure and finalists
- **Job runner:**
  - a `scheduled_job_run` table, with job, key, status, attempts, timestamps and a unique key per run
  - a database lock, so a job never runs twice at once and restarts are safe
  - one `@Scheduled` runner that checks every minute, replacing the reliance on `lifecycleTick` (the endpoint stays for manual use)
- **Per-challenge time zone:** `Australia/*` zones, defaulting to Australia/Sydney. Dates without a time are read in that zone.
- **Voting close:**
  - Closes at the server's clock and sets the challenge status.
  - Runs the existing fraud checks, then freezes a verified vote snapshot (`vote_snapshot`: totals per entry, excluded count, hash).
  - Records everything in the audit log.
  - Holds for admin review if flagged votes could change the cut-off.
- **Finalist selection by verified votes:**
  - The finalist count comes from settings (default 10, all entries if fewer).
  - Entries that aren't approved or eligible are skipped.
  - The tie-break published for this challenge is applied.
  - If the tie-break can't settle it, the status becomes `finalist_review_required` and admins are notified.
  - The chosen list is stored (`finalist_selection`, versioned) and `is_finalist` is set.
- **Eligibility and vote integrity:**
  - A `disqualified` entry status is added, and the season exclusion list is applied when finalists are chosen.
  - Excluding and restoring votes moves to the server, with an audit entry, and `vote_count` is recalculated afterwards.
  - Votes are refused once the vote snapshot is frozen.
  - The finals-only voting that `openFinalRound` promises is enforced.
- **Forms:** finalist count, finalist tie-break and time zone are added to the admin and host forms, with validation.
- **Tests:** spec scenarios 1–6, 26, 28 and 30.

### Phase 2 — Judging activation and integrity
- Finalists are allocated to panel judges (judges per finalist set in config), and a conflict of interest blocks an allocation.
- Score saving requires attestations. Screening is enforced.
- Drafts are saved on the server, and the full set of statuses is added: Not Started / In Progress / Draft Saved / Submitted / Returned / Completed.
- A submitted score is locked, and every change is kept in a score history table (append-only). A unique key is added and the full-table scan goes.
- Admins can no longer write scores (§17).
- Withdrawn judges' scores are excluded. Replacing a judge reassigns their allocations.
- Progress and overdue tracking per judge and per challenge. The challenge moves to the "Judging in Progress" stage.
- **Tests:** scenarios 8, 9, 11, 12, 13 and 16.

### Phase 3 — Notifications
- **Records:** a `notification` table (in-app) and a `notification_delivery` table (channel, status, attempts, dedupe key), with retry through the Phase 1 job runner.
- **Delivery rules:** minors' mail is routed to their guardian, and competition email stays separate from marketing.
- **Bell inbox:** for every user, not only hosts.
- **Templates:** finalist, non-finalist (sent once), judging open, reminder, overdue escalation, approval required, winner and finalist-not-winner.
- **Judge reminders:** twice daily at 9:00 and 16:00 in the judge's or challenge's Australian zone, accounting for daylight saving. Each judge gets one combined reminder, never two for the same slot, and reminders stop once results are under approval.
- **Tests:** scenarios 10, 21, 27 and 29.

### Phase 4 — Automatic calculation, approval console and corrections
- When judging is detected as complete, scores are locked, a completion report is generated and the calculation runs automatically, ranking finalists only.
- The challenge shows "Completed — Results Pending Approval", with the public message "Results are undergoing final review".
- An approval task and notification go out.
- **Approval console additions:** finalists, assessments, an integrity report, a conflict-of-interest report, disputes, a publication preview, a hold option and scheduled publication.
- **Formal review requests** carry a reason, evidence, the assessment and a reviewer. Only the affected assessment is reopened, the original judge resubmits, and the calculation re-runs as a new version.
- **Tests:** scenarios 14, 15, 17, 18 and 19.

### Phase 5 — Publication side effects
- **On publish:** achievements are created (`participant_achievement`) for finalists and winners. Recognition cards and certificates are generated (image or PDF), with download, link and share controls that respect consent.
- **Hall of Fame:** stored records with filters (year, challenge, discipline, division, award, level, state). Winners without public consent are kept private.
- **Homepage:** a `winner_showcase` record per challenge, from publication time to +24h (configurable), and "Celebrating Our Latest Winners" shows a carousel of the active ones.
- **Prizes:** fulfilment tasks are created automatically.
- **Duplicate protection:** each side effect gets its own record.
- **Clean-up:** the older judging system and older calculator are retired, if agreed in decision 2.
- **Tests:** scenarios 20, 22, 23, 24 and 25.

### Phase 6 — Configuration UI, rule locking and migration
- The remaining §2 settings: judging dates, criteria and weights, approval authority, reminder frequency and showcase duration.
- Material rules lock at the first entry, with amendments versioned and audited.
- A migration report for live challenges, plus per-challenge opt-in.
- An admin audit viewer across all the logs.

Rough size: P1 and P2 are the largest. P3 is medium. P4, P5 and P6 are medium each.

---

## 4. Before Phase 1 starts
- **Commit today's uncommitted work first:** published winners, the role-aware dashboard, the judge conflict rule, the judge scroller and score field, and the Judge scoring screen redesign (still in progress in another session).
- **Database changes:** Phase 1 adds new database tables (DDL `018-…`), which must run on the live database before the jar is deployed (see `migration/ddl/`).

---

## 5. Phase 1 — what was built (2 Dec 2026)

Status: built and tested, **not yet committed or deployed**.

**Deploy order:** run `migration/ddl/018-competition-automation.sql` on the live database (tables `job_run`, `vote_snapshot`, `finalist_selection`), then deploy the jar, then the frontend. The scheduler starts 2 minutes after boot and runs every minute; set `app.automation.enabled=false` to switch it off.

**Who it applies to:** only challenges with `automation.enabled = true`. New challenges get it on by default (with Australia/Sydney time and 10 finalists, earliest submission wins a tie). Every existing challenge has it off and behaves exactly as before (scenario 30).

**Backend (`server/.../automation/`, `vote/`, `catalog/`):**
- `JobRunner`: one row per job and challenge with a unique key; at-most-once claim, a 15-minute lease for crashed runs, back-off retries (1, 2, 4 … 60 minutes), gives up after 5 attempts; admins can retry.
- `CompetitionAutomationService` + `CompetitionAutomationScheduler`: at the closing time it runs the fraud scan, recounts, freezes a vote snapshot (totals per entry plus a SHA-256 fingerprint), audits `voting_closed`, then chooses the finalists.
- `FinalistSelector`: top N by valid votes (overall or per division), skipping disqualified, withdrawn, unapproved and season-excluded entries; applies the published tie rule; a tie the rule can't settle → `review_required`; flagged votes that could change the list → `integrity_review`. Never random, never an admin's pick.
- Admin actions `automation.get / recheck / include_tied / retry` (reasons required, audited).
- `VoteIntegrityService`: exclude / restore / confirm on the server, audited, with `vote_count` recounted. Restore now fully clears the exclusion.
- Votes are refused once the snapshot is frozen; in a final round only finalists can receive votes.
- New entry decision `disqualify` (reason required) → status `disqualified`.
- Challenge `time_zone` (8 Australian zones): dates without an offset are read in it, daylight saving included.
- Privacy fix: a minor's winning entry is shown publicly only with guardian publication consent, and their name only with name consent.

**Frontend:**
- Challenge form: time zone (dates are typed in the challenge's zone), finalist count, the tie rule, per-division and the automatic-close switch (locked with the rules).
- Results tab: new "Voting close & finalists" panel.
- Vote fraud dashboard: exclude / restore / confirm go through the server with a required reason.
- Entries: a Disqualify button (and Approve to reinstate).

**Tests:** `FinalistSelectorTest` (15), `JobRunnerTest` (6), `CompetitionAutomationServiceTest` (10), `ChallengeTimeZoneTest` (4), `VoteIntegrityServiceTest` (4), and 2 new cases in `PublishedResultsTest`. The full backend suite passes except `CustomSessionVerifierTest`, which already failed before this work.

**Still open (later phases):**
- The results calculator still reads live votes and every approved entry, not the frozen snapshot and finalists (Phase 4).
- `votes.setStatus` in the admin Votes tab doesn't write to the vote audit log and isn't blocked after the freeze.
- Admin emails come from a stop-gap `AutomationNotifier` until Phase 3.
- The host form doesn't have the new fields yet.

### Phase 1 addition — automatic challenge status (2 Dec 2026)

Asked for: status should change by itself from readiness and the dates, not from a hand-picked dropdown.

- **Rule (`automation/StatusSchedule`):** Draft before the start → Open at the start → Voting at the submission deadline → Finished when voting closes. Forward only; Archived is never touched.
- **Scheduler (`automation/StatusAutomationService`, every minute, before the voting-close step):**
  - Each move into Open or Voting must pass the readiness gate (`StageGateGuard`).
  - While readiness refuses, the challenge stays put, the blockers are stored and shown in the dialog, and it moves within a minute of them being met. The check is silent, so the readiness audit log isn't flooded.
  - Finishing is never held by readiness.
  - Nothing moves while a challenge is paused, postponed or cancelled (Public availability), or held in Draft.
- **Setting:** `challenge_settings.status_auto` holds enabled, since, the hold, the readiness hold and the last 30 history entries. It is admin-only and never on public pages.
  - The admin form switches it on for every new challenge. The server default stays off, so imports, host conversions and season tools behave as before.
  - An automatic challenge refuses a hand-picked status. The only exceptions are Hold in Draft and Archive (each needs a reason, and both go in the history), Release, and season operations (close voting early, open the final round), which are recorded as admin moves.
- **Migration:** existing challenges stay hand-set. Admin › All challenges › "Challenges with a hand-set status" (`status.migration` / `status.enable`) lists them with what switching on would do now; safe ones are pre-ticked. Switching on never moves a challenge backward: a challenge marked Finished early stays Finished.
- **Dialog:** the dropdown is replaced by the current status, the next change with its date in the challenge's zone (e.g. "Entries close and voting continues on Sun, 6 Dec 2026, 9:00 am AEDT"), any readiness blockers, the exception buttons and the history.
- **Tests:** `StatusScheduleTest` (7) and `StatusAutomationServiceTest` (11, using the real catalogue). `OperationsTest` was updated for the explicit season move.
- **Not changed:** host-run challenges (not admin-managed) still advance through `lifecycleTick` and its gates.

### Lifecycle modes and one lifecycle engine (3 Dec 2026)

**Modes** (stored in `challenge_settings.status_auto.mode`, the existing setting; old `enabled` flags still read):

| Mode | Who moves the status | Waits for |
|---|---|---|
| `automatic` | the server, from the dates | readiness critical requirements |
| `approval_gated` | the server, from the dates | the above, plus every human sign-off (readiness `kind=manual`) for the next stage |
| `manual` | an administrator | the readiness gate still applies to every forward move (`StageGateGuard`); voting integrity, scoring locks and two-admin result approval are unaffected by mode |

- **The server default stays manual.** The admin form selects Automatic for new admin challenges. Imports, host-request conversions (the form in `onSubmit` mode sends status only) and other API callers are unchanged.
- **Host-run challenges** (not admin-managed) are approval-gated, always. Their existing gates (`GateEvaluator`: approval, terms, legal, child safety, insurance and so on) are kept, and the readiness check (including sign-offs) is added on top.

**One engine, one transition.**
- `lifecycle/HostLifecycleDriver` now holds the host gate logic that used to sit in `LifecycleTickController`. The every-minute central scheduler runs it, and the `lifecycleTick` endpoint only triggers the same driver.
- Each host move is a `JobRunner` job (`host_gate:<gate>` or `host_close`, keyed by challenge), so two callers can't move a challenge twice.
- The gate is evaluated silently, and logged and passed only when it can pass, so `gate_evaluated` is no longer written every minute.
- Admin-challenge moves are re-checked inside the catalogue transaction (`advanceStatus` checks the expected from-status). Finalist selection and voting close were already once-only jobs.

**Holds.**
- When a due move is held, what it waits for is stored (`status_auto.held`). Admins, plus the host when there is a sign-off record, get one email per change, not every minute.
- It moves within a minute of the last blocker being resolved. Nothing is ever approved automatically.

**Monitoring (`automation/LifecycleMonitor`, admin action `lifecycle.report`).** Per challenge:
- stage, mode, the public stage visitors see (from `ChallengeLifecycle`), and the next scheduled change;
- conditions met or waiting, in plain words, and the next action.

Example messages: "Waiting for registration opening date (…)", "Waiting for challenge approval", "Waiting for: Insurance verified", "Waiting for 3 outstanding judge assessments", "Waiting for first result approval", "Waiting for second independent administrator approval (submitted by …)", "Results approved and awaiting publication".

**Conversion.**
- **Manual → automatic.** `lifecycle.preview` shows current and dated status, schedule problems, missing configuration, outstanding items, the effect, and what stays untouched. Conversion is recorded in the history with what it found. Nothing already done is repeated, and status never moves backward.
- **Automatic → manual** needs a reason and is recorded. Pausing is "Hold in Draft" (reason required) or Public availability.
- The bulk list ("Challenges with a hand-set status") lets you choose Automatic or Approval-gated and skips host-run challenges.

**Tests added:**
- `StatusAutomationServiceTest` (17): modes, approval-gated sign-offs, imports and no-mode creates stay manual, manual switch needs a reason, the conversion is recorded and repeats nothing, one email per hold.
- `HostLifecycleDriverTest` (6): gates kept, readiness sign-offs, resumes after blockers, the scheduler and the old endpoint can't both pass a gate, voting closes once, admin challenges left alone.
- `LifecycleMonitorTest` (5).
- `CompetitionAutomationServiceTest`: finalists announced exactly once.

**Requested checks not built yet (later phases), so not tested here:**
- Judge reminders stopping when judging completes: there are no automatic judge reminders yet (Phase 3).
- Results calculated only when all assessments are complete: there is no automatic calculation yet (Phase 4). The report already shows outstanding assessments.

Already covered by existing tests: two-admin result approval (`ResultsServiceTest`) and results never public before publication (`PublishedResultsTest`).

**Integration notes for screens not changed here.** Dashboard and homepage files belong to another session; the others weren't needed for this change.
- Public pages that use the `challenges-data.js` helpers already read the server's `lifecycle` object: the hero, cards, Explore, the Vote page, Finalists, and the Active and Pre-voting banners. Homepage grids (`HomeHero`, `LiveChallengesStrip`, `OpenForEntriesGrid`, `ComingSoonGrid`) should keep using those helpers (`getChallengePhase`, `isVotingOpen`, `isEntryOpen`) rather than raw `status` or dates.
- The judge console (`JudgeControlRoom`), `Profile`, `HallOfFame` and `Leaderboard` don't read the lifecycle object. They rely on judging and published-results APIs, which are already gated: Hall of Fame shows published results only. If any of them shows a challenge stage, it should take `challenge.lifecycle.stage` / `label` from the challenge API.
- Notifications: the competition notification system is Phase 3. Until then, holds and finalists email admins through `AutomationNotifier`.
