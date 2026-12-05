# Result verification badges: follow-up changes in files owned by other sessions

The Hall of Fame badge is now decided on the server from records:
`server/.../results/ResultVerification.java` (the rules) and
`ResultVerificationService.java` (loads the records). The public API sends only
`{ level, since }`, never names. In the browser, `src/components/results/VerificationBadge.jsx`
draws it. Nothing else should decide or hard-code a badge.

These files were being edited by other sessions, so they were **not changed**.
Each one needs the change below.

## 1. `src/components/landing/HallOfFameStrip.jsx` (home page)
- The cards already use `ChampionCard`, so they now show the dynamic badge.
- The subtitle still says *"Champions are inducted once a competition closes and its
  results pass independent audit."* Not every result is audited, so change it to:
  *"Champions are inducted once a competition closes and its official results are
  approved and published."* This matches `src/pages/HallOfFame.jsx`.

## 2. `src/components/admin/ScoringTab.jsx` + `src/components/admin/scoring/ScoreEditDialog.jsx`
- The server now refuses `scoring.update` / `save_score` from an admin:
  *"Administrators can't enter or change judge scores…"*
- Remove the admin **Edit score** button and the dialog, or replace them with a note:
  "Ask the judge to rescore; if results are approved, start a correction in Results."

## 3. `src/components/judging/StageScoring.jsx` (legacy `/judging` page): "Order rescore"
- It wrote `Score` rows through the generic entity API (`Score.bulkUpdate`, status
  `amended`). That API no longer allows any writes to `Score`, so this button fails.
- If the feature is still wanted, it needs a server action that only changes the status
  (not the score values) and that calls `ResultsService.assertScoresMayChange` /
  `scoreChanged`.

## 4. `src/pages/Leaderboard.jsx`
- The headings and copy say "Audited champions" and "independently audited competition
  results" for every closed challenge, with no records behind the claim. Either show each
  row's badge through `challengeApi.getVerification(ids)` + `VerificationBadge`, or reword
  the copy. Not changed here because it was outside the Hall of Fame scope.

## Rules now enforced on the server (for reference)
- Verified: the published version's audit log shows `submit` and `approve` by two different
  administrators, and both match the result row. Case and spacing are ignored when comparing.
- Approved: reachable only if a single-approver workflow is permitted
  (`ResultVerificationService.SINGLE_APPROVER_PERMITTED`, currently `false`, because
  `ResultsService.approve` always requires a second administrator).
- Independently Audited: the result is already approved, and an audit review was
  `signed_off` with the full checklist (`AuditCompetitionController.REQUIRED_CHECKS`).
  The sign-off must come after this version was approved, be by neither the submitter nor
  the approver, and not be a sample record.
- Unpublished results return no badge and no winners. Older winners get a badge only if an
  audit record backs it.
- Score changes: the judge endpoints call `assertScoresMayChange` (refused while results
  are finalized or published, so a correction must be started first) and `scoreChanged`
  (a pending submission goes back to provisional, logged as `approval_invalidated`).
  A correction now also clears `submitted_at` / `approved_at`.
