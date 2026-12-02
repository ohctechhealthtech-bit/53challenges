# Removing Base44 completely

Decided 30 November 2026:
- **Start fresh.** Challenges, entries, votes and accounts that exist only on
  the parent platform (Base44 app `69341410…`) are not imported. Accounts
  already in our database keep working; everyone else signs up again.
- **Old file URLs stay.** Existing `base44.app/.../files` URLs are left in
  place; new uploads go to our own storage.

## Status, 30 November 2026: complete

All seven phases are done. The server makes no calls to Base44 and the
frontend has no Base44 SDK or plugin. What remains, deliberately:

- **Old files** on `base44.app` / `media.base44.com` uploaded by people
  before the move, per the decision above. New uploads are stored on this
  server. The site's own images and the host hero video were copied into
  `public/media/` (30 Nov 2026).
- **`CHALLENGE_API_KEY`** is read only as the key of sign-in tokens issued
  before the move to session cookies, so a browser holding one can swap it
  once (`authAdopt`). Remove it (and `SESSION_SECRET` if unused) after
  30 Dec 2026, when every such token has expired. `CHALLENGE_API_BASE_URL`
  is no longer read.
- **`app.base44.app-id`**: the id in this site's own API paths
  (`/api/apps/<id>/functions/...`); the name is historical.
- The one-time "Copy from Base44" import has been removed with the parent
  client.

## Where Base44 was used (before)

The site's own Base44 app (`6a683318…`) has already moved to our Java server.
What is left is the **parent platform**, reached through
`upstream/ChallengeApiClient.java` by about 30 server classes. Nothing on our
side implements its work yet:

- **Challenges.** `challengeEngine` list/get/create still read the parent. The
  only local `source='native'` challenges come from host proposals.
- **84 admin actions** (`adminChallenge` → `AdminProxyController` → parent
  `adminChallengeApi`): challenges, entries, approvals, results, votes,
  sponsors, funds, exclusions, scoring, scrutineer, stage/season config, judge
  panels, judges, judge applications, host requests, masters (categories,
  packages, services, templates), stats, audit export.
- **Public calls**: challenge/entry/vote lists, classes, login, password reset,
  judge and sponsor applications, `check_email`, `my_entries`.
- **Auth**: `UpstreamAuthClient`, `PlatformAuthClient` (base44.app), the
  emailOtp service, and the `forgotPassword` function. `CustomSessionVerifier`
  derives its HMAC key from the parent API key.
- **Host portal**: organisations, members, ideas, idea templates, hostPortal
  judge panel, guest apply/payment push.
- **Judging**: judge-* reads, judge-score, judgesMasterApi.
- **Other**: `FunctionFallbackController` (forwards to base44.app), Plesk
  nginx fallback target, media host allowlists, `@base44/sdk` and
  `@base44/vite-plugin` in the frontend.

## Phases

Each phase ships on its own and drops one part of the parent dependency.

1. **Challenges local.** Add the missing columns to `challenge` (description,
   dates, entry types, divisions, weights, fee, capacity, intro, cover). Back
   `challengeEngine` and admin `challenges.*`, `reference.list`, `meta.actions`
   with our own data, and make the public lists read only our database. This
   phase fixes the "archived season is read-only" problem.
   **Done 30 Nov 2026.** `catalog/ChallengeCatalog` plus the
   `challenge_settings` table (ddl 013); admin actions in
   `catalog/AdminChallengeActions`. `ChallengeApiClient.challenges()` and
   `activeChallenges()` now read the catalogue too, so every server caller
   of them is already local; Phase 2 moves those callers onto the catalogue
   directly, together with their `upstream.entries()` calls.
2. **Entries, votes, approvals, results local.** Most of this already exists
   (`challengeEngine` entries/moderate, `challengeVotes`, `moderateSubmission`,
   `computeCombinedResults`). Re-point the admin tabs to it and remove the
   legacy branches in submit, cast-vote, feeds and reporting.
   **Done 30 Nov 2026.** `catalog/AdminEntryActions`; `ModerationRouting`
   reads the local queue (`parentAdminEmail()` still finds a parent admin
   for the actions not moved yet); paid entries go through
   `SubmitChallengeEntryController.submitPaid`; `ChallengeApiClient.entries()`
   reads the local table. Also added `catalog/Base44Import` ("Copy from
   Base44" in Admin > All challenges): a one-time copy of the parent's
   challenges, entries and votes with their ids, so viral links survive. This
   replaces the earlier "start fresh" decision for challenge data.
3. **Auth local.** Login, reset and OTP go only through `LocalAccountService`
   and `MailService`. Remove `UpstreamAuthClient` and `PlatformAuthClient`,
   and give `CustomSessionVerifier` its own secret.
   **Done 30 Nov 2026.** Login checks `local_account` only; the parent and
   Base44 platform logins are gone (`UpstreamAuthClient`, `PlatformAuthClient`
   deleted, `AuthenticatedUser` is its own record). "Forgot password" and
   every reset link are local; a member who exists in the `user` table but
   has no local password gets a link that sets one (claims the account).
   Email codes for entries, guardian consent and host applications are
   generated, mailed and checked here. Two purposes still use the parent's
   emailOtp because their forms still submit to the parent, which checks the
   token itself: `judge_application` (moves in Phase 4) and
   `sponsor_application` (Phase 6). The session itself moved to an HttpOnly
   cookie in the security work the same day (`CustomSessionVerifier` now only
   reads old tokens once, in `authAdopt`).
4. **Judging local.** Judges master, judge panels, assignments, applications
   and scoring move onto the local `JudgeProfile`, `JudgingPanel`,
   `CompetitionAssignment` and `Score` tables.
   **Done 30 Nov 2026.** `judging/local/JudgingStore` (register, applications,
   invitations, one scoring panel per challenge, scores), `AdminJudgingActions`
   (Judge roster, Judge panel, Judge scoring tabs), `JudgePortal` (the /judge
   workspace), `judgesMaster` and the host wizard's judge list on the local
   register, "Become a judge" applications stored locally (ddl 015). Results
   moved to one server-side engine with a full winner lifecycle:
   `results/` (ResultsEngine, ResultsService, competition rules locked and
   versioned on publish, tie-break judging/voting rounds, two-admin approval,
   winner records with database constraints, audit trail, corrections; ddl
   016). Prize payouts come only from published winner records.
5. **Seasons, stages, funds, exclusions, scrutineer, influence.** There is no
   local equivalent for these yet, so they have to be designed and built.
   **Done 30 Nov 2026.** `operations/` — `SeasonService` (stage tracker,
   finalists from the results engine with ties at the cut-off included,
   final round, influence locked after Draft, season planning, scrutineer
   sign-off per result version, required to publish a grand final),
   `FundsService` (per-season ledger in `judging_extra`: entry fees recorded
   on every paid entry and split between the pools, contributions,
   disbursements capped by the pool balance, Stripe refunds once per
   rejected entry, public report at `functions/fundsReport`),
   `ExclusionService` (enforced at entry, paid entry, voting and
   `exclusionGuard`), stats, audit export and field guides, all through
   `OperationsAdminActions`. No new table.
6. **Host and sponsor side.** Host requests, ideas, organisations, packages,
   services, templates, sponsors and sponsor applications move onto local
   tables.
   **Done 30 Nov 2026.** JSON documents in `judging_extra` through
   `support/DocStore` (no new table): `host/HostRequestStore` (enquiries,
   ideas and /host-apply proposals with their messages and invoices),
   `HostRequestAdminActions` (`hostRequests.*`: list, get, status, emailed
   messages, convert into a draft challenge held for host sign-off),
   `HostRequestPushService` (applications priced by `HostPricing`, the one
   rate card, and marked paid when Stripe confirms), `HostOrganisationService`
   (created with the host as owner on their first application),
   `MastersService` (`masters.*`: categories in the `category` table,
   packages and add-on services seeded from the rate card, idea templates;
   also behind `hostPackages`, `hostServices` and the template library),
   `sponsor/SponsorStore` + `SponsorAdminActions` (`sponsors.*`,
   `sponsorApplications.*`; approval creates the sponsor, emails the
   applicant and records the sponsor profile; rejection needs a reason; a
   decision is final). Sponsor email codes are issued here. Classes (a
   parent-only feature with no data here) answer an empty list.
7. **Frontend and config.** Replace `@base44/sdk` with a small client of our
   own that has the same shape, drop the Vite plugin, and delete
   `ChallengeApiClient`, `FunctionFallbackController`, the `base44`/`upstream`
   settings, the Plesk fallback target and the `base44-*.md` prompt files.
   **Done 30 Nov 2026.** Own API client (`src/api/base44Client.js`, the name
   kept so imports did not change), no Vite plugin. Uploads
   (`functions/integration/UploadFile`, stored in `UPLOADS_DIR`, served from
   `functions/files/<name>`), AI (`InvokeLLM` via `LLM_API_KEY`) and admin
   email (`SendEmail`) are this server's. `FunctionFallbackController`,
   `catalog/Base44Import`, `ModerationRouting.parentAdminEmail` and every
   HTTP method of `ChallengeApiClient` are deleted (what remains of that class
   is two local reads). `AdminProxyController` refuses unknown actions instead
   of forwarding them. Plesk gives new subdomains one `/api/` location to this
   app. `app.upstream.*` and `app.base44.fallback-url` are gone; the base44
   prompt files and the unused MCP consent page are deleted.
