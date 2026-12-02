# 53 Challenges — Security, Privacy and Compliance Audit

Date: 26 Nov 2026. Scope: E:\53challenges (React site, Spring Boot API `server/`, MariaDB schema, upload bundles up to 29, live site https://53challenges.com).
Method: read-only code review of all 66 API controllers, git history, archives and bundles; anonymous non-destructive probes of the live site; regulatory research against official sources.
Nothing was changed, no credential was rotated, no payment or production data was touched. No secret value appears in this report (keys are described by type/prefix only).

**Status: NOT production-ready.** Critical and High issues below are unresolved.

Result classes: PASS, FAIL, PARTIAL, NOT IMPLEMENTED, NOT APPLICABLE, NOT VERIFIED.
Paths under `server/` are shortened: `…/X.java` = `server/src/main/java/com/fiftythree/challenges/X.java`.
"Verified" = re-read in the code by the lead auditor, not just reported by a sub-review.

---

## 1. Executive summary

| Severity | Count | Headline |
|---|---|---|
| Critical | 4 | No server-side age check at sign-up; anyone can act as another applicant in the host wizard; guest invoice/payment bypass; Stripe secret key possibly sent to browsers |
| High | 19 | Children's data exposure (name/city, guardian details, EXIF, upstream forwarding), consent gaps, analytics before consent, Google account pre-hijack, payment integrity (no webhook, double charge, invoice reuse), rights/judges registers writable by any user |
| Medium | 17 | Mass assignment, vote leaks, unauthenticated LLM call, no session revocation, session key derived from API key, retention, privacy policy accuracy |
| Low / Info | 17 | Rate limits, SSRF hardening, logging, audit trail, public judge documents |

What is solid (PASS, with evidence): admin-only controllers refuse anonymous callers (live: 401/403); no SQL or shell injection (no native/concatenated SQL; JPA metamodel whitelisting); XSS sinks limited and CSP strict (`script-src` without `unsafe-inline`/`unsafe-eval`); JWT signature checks (jjwt `verifyWith`, ≥32-byte secret enforced); password reset tokens (32 random bytes, hashed, 30 min, single use); no secrets in git history, bundles, zips or the live site; card data never touches the server (Stripe Elements → PCI SAQ A eligible).

Recurring billing does not exist, so subscription cancellation, renewal, pre-debit notice, RBI e-mandate and the California Automatic Renewal Law are NOT APPLICABLE (see §5).

---

## 2. Findings

Columns used per finding: ID · Title · Severity · Area · File:line · Existing → Expected · Evidence · Impact · Regulation/standard · Fix · Effort (S ≤ ½ day, M 1–3 days, L > 3 days) · Test result · Status.
All statuses are **Open** unless stated.

### 2.1 Critical

**C-01 No server-side age check at email sign-up** — Critical
- Area: account registration (`register` / local account). File: `…/auth/LocalAccountService.java` (register, ~105–124; no DOB field anywhere in the class); browser-only 16+ check in the sign-up page; `recordAgeGate` runs after the account exists and its errors are swallowed.
- Existing: an under-16 can create a verified account by calling the API directly or if the age-gate call fails. Expected: the server refuses to create an account without a DOB showing 16+, and records the attestation atomically with the account.
- Evidence (verified): `grep dob|date_of_birth|age` on LocalAccountService finds nothing.
- Impact: accounts for children below the platform's minimum age; exposure under the SMMA self-assessment and children's privacy rules.
- Regulation: Online Safety Act s63C/63D (SMMA, self-assessment); Children's Online Privacy Code (upcoming, if APP entity); COPPA if US children are targeted.
- Fix: require DOB in `register`/`verify` server-side, refuse <16, write the attestation in the same transaction. Effort S–M. Test: FAIL.

**C-02 Host application wizard trusts the email in the request (IDOR)** — Critical
- Area: `hostPortal` guest actions. File: `…/host/HostPortalController.java:300-309`.
- Existing: with no session, identity = `request.email` / `answers.contact_email`. `get_application_draft {email: victim}` returns the victim's draft (contact, organisation, proposal id, invoice id); with the draft id the caller can save, discard, price, pay and submit as the victim. Expected: identity only from a session or a signed email-verification token.
- Evidence (verified in code; live anonymous call returned 200 `{"draft":null}` for a non-existent address — lookup ran without auth; no real user's draft was requested).
- Impact: disclosure and tampering of organisations' commercial proposals and contact data.
- Regulation: APP 11 (security), OWASP A01 Broken Access Control.
- Fix: require session or verified-email token for every GUEST_ACTION. Effort M. Test: FAIL.

**C-03 Guest invoice / payment ownership bypass and paid-invoice reuse** — Critical
- File: `…/host/HostPortalController.java:579-581` (confirm_payment), `:663-666` (submit_application), `:612` (`main_app_invoice_id` from body), `:731-733` (re-link). Payments review F3/F12 (no draftId, consumed or amount check).
- Existing: an anonymous caller holding an invoice id receives the invoice (owner email, amounts) and triggers parent `confirmPayment`; a guest can submit an application against **someone else's** paid invoice, and any paid invoice can be reused for further applications. Expected: `owns || admin`; invoice bound to one draft and amount, marked consumed.
- Evidence (verified): `if (!owns && !identity.admin() && !identity.guest())`; `usable = paid && (identity.guest() || owner match)` — no consumed/draft check.
- Impact: free applications at others' expense, revenue loss, PII disclosure. Combined with C-02, invoice ids are discoverable.
- Regulation: OWASP A01; ACL (accurate billing).
- Fix: drop the guest exemption, never take the parent invoice id from the body, bind invoice→draft→amount, mark consumed atomically. Effort S–M. Test: FAIL.

**C-04 Stripe keys are swapped in the local `.env`; the secret key may be sent to browsers** — Critical if production matches, otherwise Low
- File: `.env:34-35` (local, untracked). `…/payments/StripeClient.java:48-63` accepts any value as the publishable key; it is returned to the browser at `ChallengeFundsController.java:160`, `HostDepositController.java:95`, `HostPortalController.java:522`.
- Existing: `STRIPE_PUBLISHABLE_KEY` holds a value of type `sk_test`, `STRIPE_SECRET_KEY` a value of type `pk_test` (verified by prefix only). No startup validation. Expected: startup refuses a publishable key not starting `pk_` and a secret not starting `sk_`/`rk_`.
- Impact if production is the same: anyone paying receives the Stripe secret key → full control of the Stripe account (refunds, payouts, customer data).
- Regulation: PCI DSS 3.x/8.x key management; APP 11.
- Fix: correct names; startup check; confirm production values by prefix; rotate the test secret key if the file was ever shared. Effort S. Test: FAIL (local), NOT VERIFIED (production).
- **Action for you:** confirm on the server that `STRIPE_PUBLISHABLE_KEY` starts with `pk_`. If it starts with `sk_`, treat the key as exposed and rotate it in Stripe (I will not do this without your approval).

### 2.2 High

| ID | Title | File:line | Existing → Expected | Fix (effort) | Result |
|---|---|---|---|---|---|
| H-01 | Google sign-in allows account pre-hijack | `…/auth/LocalAccountService.java:239-245` (verified) | Attacker registers victim's email + own password (unverified); victim's Google sign-in marks it verified and **keeps the attacker's password** → replace password hash with random secret when Google verifies a pending account | S | FAIL (Google not live yet — fix before enabling) |
| H-02 | Blocked age records can be overwritten; blocked users can still enter | `…/misc/AgeGateController.java:56`; `…/entry/SubmitChallengeEntryController.java:309` | Newest attestation wins → lock once confirmed/blocked, admin-only correction | S | FAIL |
| H-03 | Guardian approval depends on admin-created consent; no verifiable parental consent | guardian controllers (children review A6) | No self-service verifiable consent flow → guardian consent capture tied to the child entry | M | PARTIAL |
| H-04 | Children's entries show full name and city publicly; publication scope not enforced | `…/engine/ChallengeEngineController.java:223,227` (verified) | `creator_name`, `city` returned for every entry → for minors return first name/initial only, no city, honour publication permission scope | S | FAIL |
| H-05 | Entries proxy does not filter minors server-side | children review A8 | Filtering left to the browser → server-side filter | S | FAIL |
| H-06 | Child PII (DOB, guardian address, NDIS reference) forwarded upstream | children review A12 | Sent to upstream API → minimise; never send NDIS/health data unless required | M | FAIL |
| H-07 | Photo EXIF/GPS not stripped from uploads | children review A13 | Location metadata published → strip on upload / resize | M | FAIL |
| H-08 | No account deletion or data export | children review A15; auth review "Account deletion" | NOT IMPLEMENTED → self-service delete (and guardian delete for child data) + export | M | NOT IMPLEMENTED |
| H-09 | No retention or deletion jobs | children review A16 | Data kept indefinitely → retention schedule + scheduled purge | M | NOT IMPLEMENTED |
| H-10 | Base44 analytics / user-tracking runs before consent on every page (incl. auth and payment) | `src/api/base44Client.js:33` (SDK client); children review B2 | No banner, no opt-out → load analytics only after consent; exclude auth/payment pages | S–M | FAIL |
| H-11 | Privacy policy inaccurate | `src/pages/PrivacyPolicy.jsx` | Omits third parties and overseas disclosure; claims "consent at registration" that is not collected → rewrite to match actual flows | S (+ legal review) | FAIL |
| H-12 | Guardian details leak in My votes results | `…/feed/MyStuffController.java:183-184` | Full entry entity minus creator_email → allow-list fields | S | FAIL |
| H-13 | Rights records writable/readable by any signed-in user | `…/rights/RightsManagerController.java:110-116` | No ownership; `is_minor` from body → creator/guardian/admin only; `is_minor` from Entry | M | FAIL |
| H-14 | Any signed-in user can upsert the judges register | `…/judging/JudgesMasterController.java:88-90` | → admin or verified host only | S | FAIL |
| H-15 | No Stripe webhook; payments lost if browser closes | no webhook handler in `server/` (verified: none) | Status set only by client confirm → signed webhook (`payment_intent.succeeded`) as source of truth | M | NOT IMPLEMENTED |
| H-16 | Duplicate charges possible | payment pages create a new PaymentIntent per mount; no idempotency keys | → reuse intent per draft/entry; Idempotency-Key header | S–M | FAIL |
| H-17 | Fee lookup fails open; money held as doubles; currency not rechecked | `…/entry/SubmitChallengeEntryController.java:273-277` | → fail closed; integer cents; check currency | S | PARTIAL |
| H-18 | Paid quote can be superseded; legacy deposit endpoint takes money with no record | `…/pricing/HostQuoteService.java:130-141`; `hostDepositCheckout` | → lock paid quotes; remove or record legacy endpoint | S | FAIL |
| H-19 | 500 test accounts with one shared plaintext-documented password | `upload-dist/test-users/add-500-test-users.sql:2` | If run in production, anyone can log in as them → remove accounts or reset; delete comment | S | NOT VERIFIED (production) |

### 2.3 Medium

| ID | Title | File:line | Fix (effort) | Result |
|---|---|---|---|---|
| M-01 | challengeApi forwards unknown actions anonymously with server API key (`check_email` oracle, `cast_vote` reaches upstream) | `…/upstream/ChallengeApiController.java:294-336` | Allow-list proxied actions; votes only via session `castVote` (M) | PARTIAL |
| M-02 | Entity API mass assignment (draft owner can self-approve; message party can rewrite sender/body) | `…/entityapi/EntityApiController.java:69-70, 260-270, 450-473` | Per-entity writable-field allow-list; re-check policy after patch (M) | FAIL |
| M-03 | Anyone can read any user's votes | `…/vote/ChallengeVotesController.java:60` | Use session email (S) | FAIL (live 200 anonymous) |
| M-04 | AI planner callable anonymously (LLM spend, confidential proposal) | `…/llm/PlanChallengeController.java:76-80` (verified) | Admin-only or shared-secret header (S) | FAIL (live: passed auth) |
| M-05 | Pathway invite gate trusts body email; no guess limit | `…/pathway/PathwaysController.java:360` | Session email; enforce at entry creation (S) | FAIL |
| M-06 | Marketing audience record writable for any email | `…/marketing/MarketingHubController.java:148` | Session email (S) | FAIL |
| M-07 | Pricing quotes: no ownership, totals from client | `…/pricing/PricingCalculatorController.java:84-86,129-133` | Creator from session; server totals (S) | FAIL |
| M-08 | No server-side session revocation (logout, password reset, suspension of tokens) | `src/lib/AuthContext.jsx:212-223`; `LocalAccountService.java:366-383` | `token_version` claim checked in CallerResolver (M) | PARTIAL |
| M-09 | Legacy session HMAC key derived from `CHALLENGE_API_KEY` (key holders can mint any session); no blank-key check | `…/security/CustomSessionVerifier.java:47-48` (verified) | Dedicated `SESSION_SECRET` ≥32 bytes; retire legacy token (S–M) | FAIL |
| M-10 | Duplicate votes possible (no unique index, read-modify-write counter) | `…/vote/CastVoteController.java:124-145` | Unique `(entry_id,user_email)`; atomic counter (S) | PARTIAL |
| M-11 | lifecycleGate status/check open to any signed-in user | `…/lifecycle/LifecycleGateController.java:93-94` | Admin/owning host (S) | FAIL |
| M-12 | resolve_finding not scoped to competition | `…/judging/AuditCompetitionController.java:352-363` | Compare competition id (S) | FAIL |
| M-13 | Other account paths lack age check (sponsor provisioning, upstream login) | children review A3 | Same gate as C-01 (S) | FAIL |
| M-14 | Revoke hides but deletes nothing; finalist copies survive | children review A10/A11 | Cascade revoke to copies; guardian delete (M) | PARTIAL |
| M-15 | Consent records partial (no version/timestamp of text shown) | children review A14 | Record notice version + timestamp (S) | PARTIAL |
| M-16 | Data to Base44, Anthropic and others not disclosed; no overseas disclosure statement | children review A17 | Disclose in policy and collection notice (S) | FAIL |
| M-17 | Pre-payment disclosure incomplete (GST, refund policy, terms link) | payments review F10 | Add to checkout (S) | PARTIAL |

### 2.4 Low / Informational

| ID | Title | Where | Result |
|---|---|---|---|
| L-01 | latestEntries copies upstream entry objects unfiltered | `…/feed/LatestEntriesController.java:134` | NOT VERIFIED (no live entries) |
| L-02 | Rate limiting: in-memory, per-email only, evictable >10k keys; no limits on comments, `suggest_description` (anon LLM), entity API | `…/support/RateLimiter.java`; AuthController:137 | PARTIAL |
| L-03 | OTP: verification token stored plaintext; two purposes share attempts | `…/verification/EmailVerificationController.java:42,84` | PARTIAL |
| L-04 | SSRF hardening in imageResize / VideoProbe (unbounded body buffer, allow-list only on first hop) | `…/media/ImageResizeController.java:80-84,155`; `…/viral/VideoProbe.java:32-40,94` | PARTIAL |
| L-05 | FunctionFallback forwards Authorization and cookies to base44.app | `…/upstream/FunctionFallbackController.java:111-124` | FAIL |
| L-06 | Plesk: cert URL fetch without private-IP check; `host.contains("github.com")` | `…/plesk/SubdomainValidation.java:162` (admin-only) | PARTIAL |
| L-07 | Paid entry claimable when both users lack a User row (`""==""`) | `…/payments/ChallengeFundsController.java:107,201` | FAIL |
| L-08 | Comments bypass suspension; email used as author name | `…/misc/EntryCommentsController.java:101-112` | FAIL |
| L-09 | BCrypt cost 10, no max length, no breached-password check | `…/auth/LocalAccountService.java:54` | PARTIAL |
| L-10 | Logs: token prefix, 600 chars of upstream body, emails; app log level DEBUG in production | `…/entry/SubmitChallengeEntryController.java:432-436,459-461`; `application.yml` | PARTIAL |
| L-11 | Admin actions not in an audit table (suspend, role change, hide/restore, viral delete) | `…/usermgmt/AdminUsersController.java:157,186` | PARTIAL |
| L-12 | Judge application files and Run-a-Challenge attachments stored at public URLs | `src/pages/BecomeJudge.jsx:74`; `RunAChallengeForm.jsx:155` | PARTIAL |
| L-13 | `check_entry_visibility` reveals whether an entry is a child's | children review A18 | FAIL |
| L-14 | Tokens in localStorage (mitigated by strict CSP) | `src/lib/customSession.js:16,31` | PARTIAL |
| L-15 | youtube-nocookie missing from CSP frame-src | `index.html` CSP | FAIL (functional) |
| I-01 | Internal doc served publicly: `/form-api-field-comparison.md` (no key values) | `public/` | Info |
| I-02 | GitHub repository appears public (unauthenticated API 200) — no secrets found in history | remote | Info / NOT VERIFIED |

---

## 3. Mandatory test scenarios

Live tests were limited to anonymous, read-only requests. No staging environment, synthetic production users or Stripe test-mode run was available to this audit, so scenarios that need them are NOT VERIFIED and are listed with the code evidence.

| # | Scenario | Result | Evidence |
|---|---|---|---|
| 1 | Underage user attempting registration | FAIL | Server has no DOB check (C-01); only browser enforces 16+ |
| 2 | Age-verification bypass through social login | PARTIAL | Bundle 29 requires DOB 16+ for new Google accounts (not yet live, not tested against Google); pre-hijack H-01 open; age record overwritable H-02 |
| 3 | Child account without parental consent | PARTIAL | Child entries require DOB/guardian fields server-side (A4), but guardian not verifiable and consent depends on admin (H-03) |
| 4 | Privileged secret key in frontend bundles | PASS (bundles) / NOT VERIFIED (runtime) | No secret patterns in live main bundle, upload bundles, git history; but the runtime "publishable" key could be a secret key (C-04) |
| 5 | Unauthorised database access | PARTIAL | No SQL injection, DB not exposed via API; but IDOR/mass-assignment paths (C-02, M-02, H-13) reach data |
| 6 | Session recording before tracking consent | NOT APPLICABLE (no session replay tool found); analytics before consent FAIL (H-10) |
| 7 | Sensitive data captured by session replay | NOT APPLICABLE | No session-replay vendor in code or CSP |
| 8 | User withdrawing analytics consent | NOT IMPLEMENTED | No consent mechanism exists (H-10) |
| 9 | User cancelling a subscription | NOT APPLICABLE | No recurring billing; all payments are one-off PaymentIntents |
| 10 | Cancelled subscription renewing | NOT APPLICABLE | As 9 |
| 11 | Missing/late renewal notification | NOT APPLICABLE | As 9 |
| 12 | Failed renewal notification delivery | NOT APPLICABLE | As 9 |
| 13 | Duplicate recurring payment | NOT APPLICABLE (recurring); duplicate one-off charge FAIL (H-16) |
| 14 | Unauthorised access to another user's account | FAIL | C-02 (anonymous draft by email), M-03 (votes by email, live 200), H-01 (pre-hijack) |
| 15 | User requesting personal data deletion | NOT IMPLEMENTED | No deletion/export (H-08), no retention jobs (H-09) |

---

## 4. Regulatory applicability (official sources, checked 26 Nov 2026; not legal advice)

| Regime | Applies? | Key point for this product |
|---|---|---|
| Privacy Act 1988 / APPs | Conditional — turnover > A$3m, or exceptions (e.g. trading in personal information, health service) | NDIS/disability details are sensitive information; APP 8 overseas disclosure (Base44, AWS, Anthropic, developers abroad). Recommended to comply regardless. oaic.gov.au/privacy/privacy-legislation/the-privacy-act |
| Privacy Amendment Act 2024 | Penalty tiers in force (11 Dec 2024); **statutory privacy tort in force 10 Jun 2025 for everyone** (minors can sue until 21); automated-decision policy duty from 10 Dec 2026 (APP entities) | legislation.gov.au C2024A00128 |
| Children's Online Privacy Code | Upcoming — registration due 10 Dec 2026; applies to APP entities whose services are likely accessed by children. Start date not confirmed | oaic.gov.au/…/childrens-online-privacy-code |
| Notifiable Data Breaches | Conditional (same as Privacy Act) — assess within 30 days; notify OAIC and individuals | oaic.gov.au NDB scheme |
| Social media minimum age (Online Safety Act s63C/D) | Uncertain — needs a documented self-assessment; public uploads + voting + visible vote counts could meet the test | legislation.gov.au F2025L00889 (ES) |
| Australian Consumer Law | Applies — unfair contract terms (illegal since 9 Nov 2023), accurate prize/judging claims, consumer guarantees on paid entry. Paid entry + any chance element = lottery risk | asic.gov.au UCT reforms |
| PCI DSS v4.0.1 | Applies (contractual) — SAQ A; keep Stripe's script-attack confirmation or 6.4.3/11.6.1 controls on file | pcisecuritystandards.org FAQ 1588 |
| COPPA | Conditional — only if directed at / knowingly collecting from US under-13s | ecfr.gov 16 CFR 312 |
| GDPR | Not applicable unless EU is targeted (Art. 3(2)) | EDPB Guidelines 3/2018 |
| CCPA/CPRA | Not applicable (thresholds not met) | cppa.ca.gov |
| California ARL | Not applicable — no automatic renewal | Bus. & Prof. Code §17600 |
| India DPDP Act/Rules | Not applicable to the service as offered (s17(1)(d) for Indian processors of foreign data; s8(5) security still applies) | meity.gov.in |
| RBI e-mandate | Not applicable — no recurring card/UPI debits | rbi.org.in |

Unconfirmed items: final Children's Code text and start date; exact March 2026 SMMA rules amendment wording; ACT/other state permit rules.

---

## 5. Prioritised remediation plan

Nothing below has been implemented. Items marked ⚠ need your explicit approval because they touch production data, credentials or payment settings.

**Phase 1 — before anything else (≈2–3 days)**
1. C-04 ⚠ Confirm production Stripe key prefixes (you). Add a startup check so a swapped key can never start. Rotate only with your approval.
2. C-02 + C-03 Lock the host wizard: session or verified-email token for guest actions; invoice ownership, binding and consumption.
3. C-01 + M-13 + H-02 Server-side age gate on every account path; lock attestations.
4. H-01 Fix the Google pre-hijack before setting `GOOGLE_CLIENT_ID`.
5. M-04, M-03, H-14, H-13, H-12 Quick authorisation fixes (each S).
6. H-19 ⚠ If the 500 test users were loaded in production, remove them (`remove-test-users.sql`).

**Phase 2 — children's data and privacy (≈1–2 weeks)**
7. H-04, H-05, L-13, L-01 Minimise minors' public data (no surname/city), server-side filtering.
8. H-07 Strip EXIF/GPS from uploads.
9. H-06 Stop forwarding NDIS/guardian address/DOB upstream unless required.
10. H-10 + scenario 8 Consent banner; analytics only after opt-in; none on auth/payment pages.
11. H-11, M-16, M-15 Rewrite privacy policy and collection notices (needs legal review), record consent versions.
12. H-03 Verifiable guardian consent flow.

**Phase 3 — payments integrity (≈1 week)** ⚠ test in Stripe test mode only
13. H-15 Signed Stripe webhook as source of truth.
14. H-16, H-17, H-18, L-07 Idempotency, fail-closed fees, integer cents, lock paid quotes, retire legacy deposit endpoint.
15. M-17 Checkout disclosures (GST, refund, terms).

**Phase 4 — platform hardening (≈1–2 weeks)**
16. M-02 Entity API field allow-lists; M-01 proxy allow-list; M-05..M-07, M-11, M-12.
17. M-08 + M-09 ⚠ Dedicated session secret and token versioning (new env var; existing sessions will be signed out once).
18. M-10 ⚠ Unique vote index (DB change; needs a duplicate check first).
19. H-08, H-09, M-14 Account deletion/export and retention jobs.
20. L-02..L-12, L-14, L-15, I-01 Rate limiter, SSRF bounds, logging level, admin audit log, private storage for judge files.

**Outside the code (you / the business)**
- Decide Privacy Act status (turnover/exceptions) and document it; document the SMMA self-assessment.
- Legal review of T&Cs for unfair terms; confirm no chance element in paid competitions.
- Complete PCI SAQ A and keep Stripe's confirmation on file.
- Prepare a data-breach response plan.
- Check whether the GitHub repository should be private.

After each phase: re-run the failed checks above, run the server test suite (currently 360/361; the one failure, CustomSessionVerifierTest, predates this audit), and produce a before/after table.

---

## 6. Remediation log

### Phase 1 — implemented 26 Nov 2026 (bundle 30, server build 2026-11-26T14:24:51.941Z). Not yet deployed; not yet committed.

| ID | Status | Change |
|---|---|---|
| C-01 | Fixed in code | `register` and `verify_registration` require a 16+ DOB server-side (checked before the code is sent, recorded once the address is proven); Register page sends it. Tests: `TokenExchangeTest.signUpNeedsADateOfBirthOnTheServer`, `anUnderSixteenSignUpIsRefusedBeforeAnyAccountExists` |
| H-02 | Fixed in code | First DOB on record is final (re-evaluated as the person ages); an account on record as under 16 cannot submit entries. Tests: `AgeAttestationServiceTest` (4 new) |
| C-02 | Fixed in code | Guest identity only from `guest_email` + a valid `host_application` verification token; anonymous guests cannot pay/confirm/submit |
| C-03 | Fixed in code | `confirm_payment` requires owner or admin; parent invoice id only from the server-cached draft; a paid invoice is usable only by its owner, for its draft, and for one proposal |
| C-04 | Mitigated in code; production check outstanding | Swapped Stripe keys are corrected at startup and logged; a non-`pk_` key is never sent to browsers. Tests: `StripeKeyCheckTest` |
| H-01 | Fixed in code | Google sign-in on an unverified account replaces its password with a random secret |
| M-04 | Fixed in code | Planner admin-only. Test: `LlmDegradationTest.anAnonymousCallerIsRefusedBeforeAnythingRuns` |
| M-03 | Fixed in code | `challengeVotes` uses the session, not `user_email` |
| H-14 | Fixed in code | Non-admins can only add new judges; existing judges are returned unchanged |
| H-13 | Fixed in code | Entry-scoped rights actions need entrant, guardian or admin; use logs admin-only; `is_minor` taken from the entry |
| H-12 | Fixed in code | My votes returns an allow-list of entry fields; minors show first name only |
| I-01 | Fixed in bundle | `form-api-field-comparison.md` dropped from the website bundle |
| H-19 | Open — needs your approval | Remove the 500 test users from production if they were loaded |

Server tests after Phase 1: 375 run, 374 pass; the one failure (`CustomSessionVerifierTest`) predates this audit.
Not verified: end-to-end in a browser against the live server, the guest host wizard with a real verification code, Stripe test-mode payment.

### Phase 2 — implemented 26 Nov 2026 (bundle 31, server build 2026-11-26T14:36:31.990Z). Not yet deployed; not yet committed.

| ID | Status | Change |
|---|---|---|
| H-04 | Fixed in code | Local engine listing: children show first name only, no city (`ChallengeEngineController.publicEntry`) |
| H-05, L-01 | Fixed in code | New `support/PublicEntryView`: public entry proxy and latestEntries drop unapproved children's entries server-side and strip contact/guardian/DOB/NDIS/reviewer fields; children first name only. Tests: `PublicEntryViewTest` (3) |
| L-13 | Fixed in code | `check_entry_visibility` returns only `visible_to_public` to non-admins |
| H-07 | Fixed in code (images) | `src/lib/uploadFile.js`: every upload redraws images (metadata gone, orientation kept), JPEG segment cut as fallback. **Remaining:** video files (MP4/MOV) can still carry location metadata |
| H-06 | Partly fixed | Guardian address, mobile, relationship and entrant DOB no longer sent upstream. **Remaining (business decision):** NDIS eligibility reference is still forwarded for partner-site challenges, since no one else holds it for those entries |
| H-10 | Fixed in code; verified in browser | Main SDK client has analytics disabled; consent banner (equal Accept / No thanks), analytics client created only after consent and stopped on sign-in/account/entry/payment routes; "Privacy choices" in footer and policy. Verified: no `analytics/track` request before Accept, one after |
| H-11, M-16 | Rewritten; needs legal review | Privacy policy now lists actual data, public display rules, recipients (Base44, Stripe, AWS, Google, Anthropic, partner site), overseas storage, children, rights and OAIC complaints. Retention wording is general because no retention schedule exists yet (H-09) |
| M-15 | Partly fixed | Analytics consent stored with version and time; guardian consent stored with wording hash and version |
| H-03 | Fixed in code | Signed-in guardian (verified email, request addressed to them) ticks the consent statement → `GuardianConsent` granted with defined scopes, wording hash, method `guardian_portal_verified_email`; revoke withdraws it. Promotional reuse, direct contact, prize payment and travel are not granted by this |

Server tests after Phase 2: 378 run, 377 pass (only the pre-existing `CustomSessionVerifierTest`).
Not verified: guardian approval end-to-end with a real account; upstream (partner) entry lists against live data (no live entries existed during the audit).

### Phases 3 and 4 — implemented 26 Nov 2026 (bundle 32, server build 2026-11-26T15:02:02.946Z). Not yet deployed; not yet committed.

| ID | Status | Change |
|---|---|---|
| H-15 | Fixed in code; needs Stripe setup | `payments/StripeWebhookController` at `/api/stripe/webhook`: HMAC-SHA256 `Stripe-Signature` check (5-minute tolerance, constant-time), intent re-read from Stripe, host invoices settled (tax invoice once, parent notified); unrecorded entry fees go on the audit trail. Off until `STRIPE_WEBHOOK_SECRET` is set. Tests: `StripeWebhookControllerTest` (3) |
| H-16 | Fixed in code | Idempotency keys on every PaymentIntent (entry: person+challenge+division+fee+day; host: draft+amount+parent invoice+label); an intent already invoiced reuses that invoice; a paid one answers 409 |
| H-17 | Partly fixed | Fee lookup fails closed (503); intent amount AND currency must match the invoice before it is marked paid. **Remaining:** invoice amounts are stored in a DOUBLE column (whole cents, so no rounding loss today) |
| H-18 | Fixed in code | A paid quote is detected and refuses a new quote instead of being marked superseded; `hostDepositCheckout` retired (410), no page used it |
| L-07 | Fixed in code | Entry payment ownership requires the payer email AND user id to match |
| M-17 | Fixed in code | Payment screens state AUD incl. GST where applicable, one-off, terms links, refund contact, ACL rights |
| M-02 | Fixed in code | Entity API: admin-only fields stripped for non-admins (ChallengeDraft approval/template/publication fields, EntryComment ids); Message: non-admins may only set `read`; hosts may only set review status draft/submitted_for_review |
| M-01 | Fixed in code | challengeApi forwards only an allow-list of write actions; `check_email` / `my_classes` signed-in and about the caller only; proxied `cast_vote` / `submit_entry` refused |
| M-05, M-06, M-07, M-11, M-12 | Fixed in code | Pathway invitation from session email; audience add own email unless admin; saved quotes limited to creator/subject/admin with creator recorded; lifecycle gate status/check admin-only; resolve_finding scoped to the competition |
| M-08 | Fixed in code; needs db/011 | `session_revocation` table; sessions issued before a revocation are refused in CallerResolver (JWT `iat`, legacy token issue time); password reset and "Sign out on all devices" revoke |
| M-09 | Fixed in code (opt-in) | `SESSION_SECRET` (32+ chars) replaces the API-key-derived signing key; blank keys refused at startup |
| M-10 | Fixed in code; needs db/012 | Unique index script; duplicate insert answered as "already voted"; vote counter recounted from the vote table |
| H-08 | Fixed in code | `accountData`: export (JSON download) and delete (typed confirmation, admins excluded); Profile > Privacy and security |
| H-09 | Partly fixed | Daily `RetentionJob`: verification codes and unconfirmed sign-ups > 30 days, old sign-out records. **Remaining (business decision):** retention periods for entries, votes, consents, invoices |
| M-14 | Partly fixed | Account deletion anonymises and withdraws entries. Finalist copies on revoke not changed |
| L-02 | Partly fixed | `suggest_description` rate-limited. Login limiter still in-memory, per email |
| L-04 | Fixed in code | `CappedBody` bounds image and video downloads in memory |
| L-05 | Fixed in code | Bearer tokens issued by this server are not forwarded to base44.app |
| L-06 | Fixed in code | GitHub host must be exactly github.com / www.github.com |
| L-08 | Fixed in code | Comments check CallerResolver (suspension, revocation); no email as author name |
| L-09 | Fixed in code | BCrypt cost 12 for new hashes; 128-character maximum |
| L-10 | Fixed in code | Log level INFO by default (`LOG_LEVEL`); no token prefix or raw upstream bodies logged |
| L-11 | Partly fixed | Suspend/reactivate and admin grant/remove written to the compliance audit trail. Hide/restore, viral delete, media save still log-only |
| L-15 | Fixed in code | `https://www.youtube-nocookie.com` added to CSP frame-src |
| L-03, L-12, L-14, A9 | Open | Plaintext verification token storage; Base44 public storage for judge files (needs a private store); tokens in localStorage (mitigated by CSP); partial latestEntries upstream filtering now covered by PublicEntryView |

Server tests after Phases 3–4: 381 run, 380 pass (only the pre-existing `CustomSessionVerifierTest`).
Not verified: anything against live Stripe (webhook delivery, idempotent reuse), account deletion and export with a real account, the new DB scripts on the live database. Nothing here created a real payment or changed live settings.

### Production readiness

Every Critical item (C-01 to C-04) has a code fix, but none is deployed yet, and C-04 still needs the production Stripe key check. The application should not be called production-ready until bundle 32 is live, the Stripe key prefixes are confirmed, db/011 and db/012 are applied, and the failed checks above are re-run against the live site.
