# Authentication, browser storage and session security audit — 30 Nov 2026

Scope: 53challenges.com. Covers authentication, browser storage, sessions,
consent and API access control. Follows `docs/security-audit-2026-11-26.md`.

Status words used below:
- **Fixed — verified**: the fix is covered by automated tests that pass, or was
  checked in the browser.
- **Fixed — code only**: the fix is in the code and compiles, but no test
  exercises it yet. It is not counted as resolved.
- **Open**: not fixed.

Nothing was tested against the live site. All results below come from unit
tests on the server and the local development build of the website.

## 1. What was in browser storage, and why

| Key | Written by | Read by | What it was |
|---|---|---|---|
| `challengeApi_session_token` | login pages via `customSession.setSessionToken` | every function call (`session_token` in the body) | HMAC-signed session (email, name, uid), valid 30 days, no session id |
| `base44_access_token` | login pages via `setAccessToken`; read by `app-params.js` | the Base44 SDK, sent as `Authorization: Bearer` | Our JWT, valid 14 days, no issuer/audience/id |
| `token` | Base44 SDK (`setToken`), a duplicate | the SDK | Same JWT again |
| `challengeApi_session` | `AuthContext.setChallengeApiSession` | `AuthContext` on load | Profile: id, email, full name, role |
| `base44_from_url`, `base44_app_base_url`, `base44_app_id` | `app-params.js` | the SDK | `from_url` was the full current URL, so on `/reset-password?token=…` it held the reset token |
| `base44_analytics_session_id` | Base44 SDK | the SDK, sent as `X-Base44-Anonymous-Id` on every request | A permanent visitor id, created and sent regardless of consent |

**Two systems were running at once.** This site's own sign-in issued the
session token and the JWT. At the same time, `AuthContext` still called the
Base44 platform (the `public-settings` check and `base44.auth.me()`), and
uploads, AI and mail went to Base44 carrying our JWT.

**Duplicates and leftovers:**
- two credentials for one session, plus the SDK's copy under `token`
- the `exchange_token` action
- `PlatformAuthClient` (sign-in for old Base44 platform accounts)
- the function fallback that forwarded unknown calls to base44.app

## 2. The new design

- **One credential.** The session is a JWT in a cookie named `c53_session`.
- **Cookie settings:**
  - `HttpOnly`: page scripts cannot read it.
  - `Secure`: never sent over plain http.
  - `SameSite=Strict`: other sites cannot make the browser send it.
  - No `Domain`: the main domain and each subdomain keep their own session.
  - Lifetime 14 days.
  - Set only on `/api/apps/<appId>/functions` and `/api/apps/<appId>/entities`.
    nginx still sends other `/api/` paths (uploads, AI) to Base44, and those
    requests never carry the cookie.
- **Token contents.** Issuer `53challenges-api`, audience `53challenges-web`, a
  unique id (`jti`) and `auth_time`. The server requires all of them, plus a
  valid signature and expiry, on every request (`JwtService.verify`).
- **CSRF.** SameSite=Strict, plus: a write (POST, PUT, DELETE) is only treated
  as signed in when its `Origin`, or failing that its `Referer`, is this site
  (`SessionCookies.sameOrigin`). A cross-site write is handled as anonymous.
- **Roles.** Always read from the `user` table, never from the token or the
  request (`JwtAuthFilter`, `CallerResolver`).
- **Logout.** `POST functions/authLogout` records the session id in
  `session_denylist` until it would have expired, and clears the cookie. A
  copied cookie stops working at logout.
- **Sign out everywhere / password reset.** Use the existing
  `session_revocation`. A reset through the parent platform now also ends
  every existing session.
- **Rotation.** A cookie session older than a day is reissued with a fresh
  expiry. No session is extended beyond 30 days after the original sign-in.
- **Migration with no forced sign-out.** On first load, the page sends any old
  stored token once to `functions/authAdopt`. The server checks it exactly as
  before (signature, expiry, sign-out-everywhere, suspension) and sets the
  cookie. The page then deletes every old key, whatever the result.
- **Old body tokens.** A `session_token` in a request body no longer
  authenticates anything. `APP_SESSION_ACCEPT_BODY_TOKEN=true` turns it back
  on, as an emergency rollback only.
- **Our own API client.** `src/api/base44Client.js` replaces `@base44/sdk`
  with the same calls. It:
  - stores no token and sends no Authorization header
  - sends no anonymous id and no page URL
  - makes no `postMessage` calls
  - sends integration calls (which go to Base44) with `credentials: 'omit'`

  `@base44/sdk` and `@base44/vite-plugin` are uninstalled.

## 3. Findings

| # | Vulnerability | Severity | Files | Fix | Status |
|---|---|---|---|---|---|
| A1 | Session credentials in `localStorage` (3 copies), readable by any script on the page | High | `src/lib/customSession.js`, `AuthContext.jsx`, `app-params.js`, `@base44/sdk` | HttpOnly cookie; one-time migration; old keys removed | Fixed — verified: `SessionSecurityTest` (cookie attributes, migration); in the browser, the old keys are gone after one load |
| A2 | When the site is framed, the SDK posted every API request and response, including `session_token` bodies, to the parent window with target `"*"` | High | `@base44/sdk` `axios-client.js` | SDK removed; `frame-ancestors 'self'` and `X-Frame-Options` added in `.htaccess` | Fixed — verified: no `postMessage` in the new bundle. The headers take effect after deploy and were not checked live |
| A3 | `exchange_token` minted a fresh JWT from an old token without revocation or suspension checks, which defeated "sign out everywhere" | High | `ChallengeApiController` | Action retired (410) | Fixed — verified: `TokenExchangeTest` |
| A4 | Logout only cleared the browser; tokens stayed valid up to 14 or 30 days | High | `AuthContext.jsx` | Server-side revocation by session id (`session_denylist`) | Fixed — verified: `SessionSecurityTest.logoutRevokes…`, `aLoggedOutSession…` |
| A5 | JWT had no issuer, audience or id | Medium | `JwtService` | Required on every check | Fixed — verified: `SessionSecurityTest` (wrong issuer, audience, no id, old format, foreign key, modified, expired all rejected) |
| A6 | Page tracker injected by the Base44 Vite plugin posted every page view, ignoring consent | Medium | `vite.config.js` | Plugin removed | Fixed — verified: no tracker in the built `index.html` or bundle |
| A7 | `X-Base44-Anonymous-Id` (a permanent id) sent on every request regardless of consent | Medium | `@base44/sdk` | SDK removed; the stored id is deleted | Fixed — verified: browser (id removed; client sends no such header) |
| A8 | Reset token copied into `localStorage` (`base44_from_url`) and sent in the `X-Origin-URL` header | Medium | `app-params.js`, SDK | Nothing persisted; header gone; `Referrer-Policy` set | Fixed — verified: browser (key removed) |
| A9 | Profile with role kept in `localStorage` | Low | `AuthContext.jsx` | Profile and role come from the server per load | Fixed — verified: browser |
| A10 | Parent-site password reset did not end existing sessions | Medium | `ChallengeApiController.passwordReset` | Reads whose reset it is, then revokes all their sessions | Fixed — code only |
| A11 | `sessionRole` and `/api/auth/me` answered for revoked or suspended sessions | Low | `SmallFunctionsController`, `AuthController` | Both go through `CallerResolver` | Fixed — code only |
| A12 | Function fallback forwarded cookies, bearer tokens and `session_token` to base44.app, for any app id | Low → High once cookies exist | `FunctionFallbackController` | Off by default; when on, pinned to our app id, all credentials stripped, no `Set-Cookie` passed back | Fixed — code only |
| B3 | Anonymous callers could read a judge's full record or look judges up by email | Medium | `JudgesMasterController` | `judge` and email lookups are admin only | Fixed — code only |
| B4 | Any signed-in user could add an active judge at any level, and echo another judge's name and email | Medium | `JudgesMasterController` | Host additions start inactive at state level; only the id is returned | Fixed — code only |
| B5 | Public `public_config` returned the approved-organisation list (the gate's secret) | Medium | `PathwaysController` | Removed from the reply | Fixed — code only |
| B6 | A cheap draft-less invoice could pay for an expensive host application | Medium | `HostPortalController.submitApplication` | Invoice amount must cover the price | Fixed — code only |
| B10 | A host could move a request into someone else's account by editing `contact_email` | Low | `HostRequestsController` | Field no longer editable | Fixed — code only |
| B11 | A vote could be withdrawn after close by naming another, open challenge | Low | `CastVoteController` | The entry's own challenge must match | Fixed — code only |
| B14 | Signed-in users could read unpublished legal documents | Low | `TermsAssemblerController` | Non-admins see published documents only | Fixed — code only |
| C1 | Votes outside the voting window were accepted (earlier today) | Medium | `CastVoteController`, `ChallengeCatalog` | Window enforced on the server | Fixed — verified: `ChallengeCatalogTest` |

## 4. Tests

- **Server:** 409 tests ran. 408 passed; 1 failed. The failure is
  `CustomSessionVerifierTest.verifiesATokenMintedByTheJavaScriptImplementation`.
  Its fixed test token expired on 25 Oct 2026; this is not caused by these
  changes, and the fixture needs regenerating.
- **New `SessionSecurityTest` (14 tests), all passing:**
  - valid cookie accepted
  - modified, expired, wrong-issuer, wrong-audience, no-id, old-format and
    foreign-key tokens rejected
  - a token claiming `role: admin` gets `ROLE_USER` (role taken from the database)
  - a write with no Origin, a cross-site Origin, or another subdomain's Origin
    does not use the cookie; a same-site Origin or Referer does
  - logout revokes the session and clears the cookie; a copied cookie is then refused
  - cookie attributes (HttpOnly, Secure, SameSite=Strict, no Domain, scoped paths)
  - 30-day cap on rotation
  - migration accepts a valid old token and refuses revoked, suspended, forged
    and cross-site ones
  - a body token is ignored by default
- **`TokenExchangeTest`** updated: logins set the cookie and return no token;
  the exchange is retired.
- **Browser (development build):**
  - Seeded the four old keys, then reloaded.
  - The page called `authAdopt`, then `authSession`.
  - Every old key, `base44_*` key and the analytics id was removed.
  - The page rendered with no errors.
- **Not tested:** the live site; each stakeholder role signed in for real
  (admin, host, judge, participant); the nginx and Apache headers.
  - Role checks are covered at unit level: the role comes from the database,
    and admin gates were reviewed in code.
  - A real sign-in for each role needs the deployed site.

## 5. Remaining risks and Base44 limitations

1. **Uploads, AI and mail still go to Base44.** These are the
   `integration-endpoints`, which have no Java implementation. They are now
   sent without credentials. If Base44 requires a signed-in user for them,
   uploads will fail after deploy. **Check one entry upload straight after
   deploying.**
2. **Other `/api/` routes on subdomains still go to Base44.** The generated
   nginx config sends everything except `functions` and `entities` there. The
   cookie is scoped so it is not sent along, but the routes remain. Moving
   uploads and AI to Java removes this.
3. **Pathway entry gate** (private organisation / access code) is checked
   nowhere on the server, and no page uses it. Wire it into entry submission
   before using pathways.
4. **Not fixed from the API review:**
   - B7: anonymous `price_application`, no rate limit
   - B8: `update_proposal` can rewrite owner or routing
   - B9: intake can attach to any organisation
   - B12: guardian consent is self-attested
   - B13: `capture_rights` takes the challenge from the request
   - B17: deleting an account resets the under-16 lock
   - B18: revocation and suspension lookups allow access when the database errors
5. **Logs** include email addresses (not tokens). New log lines mask them.
6. **Consent banner** still asks about measurement, but nothing is measured
   now (Base44 analytics removed). The wording should change, or a
   first-party measure be added.
7. **`APP_SESSION_ACCEPT_BODY_TOKEN`** must stay off; turning it on brings the
   old body tokens back.

## 6. Deploy steps

1. Run `db/014-session-denylist.sql`. Until it exists, logout still clears the
   cookie, but revoking a copied session does not work.
2. Upload the jar and restart, then the website, including `.htaccess`.
3. After deploying:
   - Sign in, then check in the browser's DevTools:
     - Application → Cookies: `c53_session` is shown as HttpOnly, Secure and SameSite Strict.
     - Application → Local Storage: no token keys.
   - Upload a photo on an entry.
   - Sign out, then confirm an old copy of the cookie is refused.
