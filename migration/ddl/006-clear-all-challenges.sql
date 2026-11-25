-- 006 — PERMANENTLY delete every challenge and everything linked to it in
-- this database (entries, votes, judging, results, prizes, compliance,
-- rights/consent records, subdomain rows, pathways, sign-offs).
--
-- IRREVERSIBLE. Take a full database backup first:
--   mysqldump --single-transaction --routines <db> > before-006.sql
--
-- Kept: users, local accounts, guardians and their child links, sponsors
-- (their challenge list is emptied), judges, host requests and templates
-- (their challenge link is cleared), host quotes, categories, site settings.
--
-- The challenges shown on the site live on the upstream platform, not here.
-- Remove those with Admin > Dashboard > 53 Second Viral > "Clear all
-- challenges"; this script only clears what this database holds.
-- Challenge subdomains provisioned in Plesk are not removed from Plesk.
--
-- There are no foreign keys in this schema, so every table is cleared
-- explicitly. Order does not matter; it runs as one transaction.

-- 1. What will be deleted (read this before running step 2).
SELECT 'challenge' AS tbl, COUNT(*) AS n FROM `challenge`
UNION ALL SELECT 'entry', COUNT(*) FROM `entry`
UNION ALL SELECT 'entry_comment', COUNT(*) FROM `entry_comment`
UNION ALL SELECT 'vote', COUNT(*) FROM `vote`
UNION ALL SELECT 'vote_audit_log', COUNT(*) FROM `vote_audit_log`
UNION ALL SELECT 'judging_panel', COUNT(*) FROM `judging_panel`
UNION ALL SELECT 'score', COUNT(*) FROM `score`
UNION ALL SELECT 'combined_result', COUNT(*) FROM `combined_result`
UNION ALL SELECT 'prize_ledger', COUNT(*) FROM `prize_ledger`
UNION ALL SELECT 'prize_payout', COUNT(*) FROM `prize_payout`
UNION ALL SELECT 'guardian_consent', COUNT(*) FROM `guardian_consent`
UNION ALL SELECT 'challenge_domain', COUNT(*) FROM `challenge_domain`
UNION ALL SELECT 'host_signoff', COUNT(*) FROM `host_signoff`;

-- 2. Delete.
START TRANSACTION;

-- Entries and voting
DELETE FROM `entry_comment`;
DELETE FROM `entry`;
DELETE FROM `vote_audit_log`;
DELETE FROM `vote`;
DELETE FROM `voting_configuration`;

-- Judging, audit and results
DELETE FROM `score`;
DELETE FROM `calibration_score`;
DELETE FROM `entry_judge_assignment`;
DELETE FROM `judging_audit_log`;
DELETE FROM `judging_panel`;
DELETE FROM `competition_assignment`;
DELETE FROM `combined_result`;
DELETE FROM `audit_finding`;
DELETE FROM `audit_review`;

-- Prizes and launch
DELETE FROM `prize_payout`;
DELETE FROM `prize_ledger`;
DELETE FROM `launch_competition`;

-- Compliance, permits, promoter, sign-off
DELETE FROM `compliance_assessment_finding`;
DELETE FROM `challenge_compliance_assessment`;
DELETE FROM `compliance_audit_event`;
DELETE FROM `compliance_gate_log`;
DELETE FROM `compliance_gate`;
DELETE FROM `gate_check`;
DELETE FROM `permit_action`;
DELETE FROM `promoter_appointment`;
DELETE FROM `host_signoff`;
UPDATE `permit_or_authority` SET `covered_challenges` = JSON_ARRAY();

-- Rights, releases, consent tied to entries
DELETE FROM `challenge_rights_configuration`;
DELETE FROM `participant_rights_record`;
DELETE FROM `media_release`;
DELETE FROM `music_declaration`;
DELETE FROM `marketing_use_log`;
DELETE FROM `guardian_consent`;
DELETE FROM `guardian_approval_request`;
DELETE FROM `terms_document` WHERE `challenge_id` IS NOT NULL AND `challenge_id` <> '';

-- Promotion, pathways, series, posts, campaigns
DELETE FROM `participant_post`;
DELETE FROM `promotion`;
DELETE FROM `series_standing`;
DELETE FROM `pathway_member`;
DELETE FROM `pathway`;
DELETE FROM `email_campaign` WHERE `competition_id` IS NOT NULL AND `competition_id` <> '';
UPDATE `sponsor_profile` SET `competition_ids` = JSON_ARRAY();

-- Subdomains, host requests, reminders
DELETE FROM `challenge_domain`;
UPDATE `challenge_draft` SET `challenge_id` = '' WHERE `challenge_id` IS NOT NULL AND `challenge_id` <> '';
DELETE FROM `approval_reminder`;

-- The challenges themselves
DELETE FROM `challenge`;

COMMIT;

-- 3. Check: every count should now be 0.
SELECT (SELECT COUNT(*) FROM `challenge`) AS challenges,
       (SELECT COUNT(*) FROM `entry`) AS entries,
       (SELECT COUNT(*) FROM `vote`) AS votes;
