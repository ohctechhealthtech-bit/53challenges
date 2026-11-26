-- 010 - Extra indexes for the lookups the server actually runs.
--
-- Generated from the server's repository methods and queries, compared with
-- the indexes the schema already has. Only tables that grow with use are
-- included (votes, entries, scores, codes, messages, drafts, logs...); small
-- settings tables are left alone. Every statement is IF NOT EXISTS, so the
-- script is safe to re-run, and adding an index never changes any data.
--
-- MariaDB 10.1.4+ (Plesk). Run in a quiet period: each index briefly works
-- through its table (seconds at this size). Back up first anyway.
-- The host_signoff (004) and viral_* (007) tables must exist; run those
-- scripts first, or delete their three lines below.
--
-- To remove one later:  DROP INDEX <name> ON <table>;

-- a voter's own votes (My votes, one vote per entry)
CREATE INDEX IF NOT EXISTS `idx_vote_user_email_challenge` ON `vote` (`user_email`, `challenge_id`);

-- live vote totals per challenge, leaving out excluded votes
CREATE INDEX IF NOT EXISTS `idx_vote_challenge_excluded` ON `vote` (`challenge_id`, `excluded`);

-- vote counts per entry
CREATE INDEX IF NOT EXISTS `idx_vote_entry_excluded` ON `vote` (`entry_id`, `excluded`);

-- a challenge's approved entries, newest first
CREATE INDEX IF NOT EXISTS `idx_entry_challenge_status_created` ON `entry` (`challenge_id`, `status`, `created_date`);

-- matching local and platform entries
CREATE INDEX IF NOT EXISTS `idx_entry_challenge_upstream` ON `entry` (`challenge_id`, `upstream_entry_id`);

-- moderation queues by status
CREATE INDEX IF NOT EXISTS `idx_entry_status_created` ON `entry` (`status`, `created_date`);

-- finalists lists
CREATE INDEX IF NOT EXISTS `idx_entry_finalist` ON `entry` (`is_finalist`, `status`);

-- comments under an entry, in order
CREATE INDEX IF NOT EXISTS `idx_entry_comment_entry_created` ON `entry_comment` (`entry_id`, `created_date`);

-- listing admins (alerts, approvals)
CREATE INDEX IF NOT EXISTS `idx_user_role` ON `user` (`role`);

-- the latest code for an address and purpose
CREATE INDEX IF NOT EXISTS `idx_email_verification_email_purpose` ON `email_verification` (`email`, `purpose`, `created_date`);

-- a person's latest age record
CREATE INDEX IF NOT EXISTS `idx_age_attestation_email_created` ON `age_attestation` (`email`, `created_date`);

-- unread admin messages (bell)
CREATE INDEX IF NOT EXISTS `idx_message_sender_read_created` ON `message` (`sender`, `read`, `created_date`);

-- scores per panel and status
CREATE INDEX IF NOT EXISTS `idx_score_panel_status` ON `score` (`panel_id`, `status`);

-- an entry's scores within a panel
CREATE INDEX IF NOT EXISTS `idx_score_panel_entry` ON `score` (`panel_id`, `entry_id`);

-- a judge's scores (long column, so a 191-character prefix)
CREATE INDEX IF NOT EXISTS `idx_score_judge_created` ON `score` (`judge_profile_id`(191), `created_date`);

-- winners per challenge (Hall of Fame)
CREATE INDEX IF NOT EXISTS `idx_combined_result_challenge_rank` ON `combined_result` (`challenge_id`, `combined_rank`);

-- a challenge's judging panel
CREATE INDEX IF NOT EXISTS `idx_judging_panel_competition` ON `judging_panel` (`competition_id`, `created_date`);

-- a challenge's audit
CREATE INDEX IF NOT EXISTS `idx_audit_review_competition` ON `audit_review` (`competition_id`, `created_date`);

-- findings per audit
CREATE INDEX IF NOT EXISTS `idx_audit_finding_review_status` ON `audit_finding` (`review_id`, `status`);

-- a challenge's prize ledger
CREATE INDEX IF NOT EXISTS `idx_prize_ledger_competition` ON `prize_ledger` (`competition_id`, `created_date`);

-- payouts per ledger
CREATE INDEX IF NOT EXISTS `idx_prize_payout_ledger` ON `prize_payout` (`ledger_id`);

-- a pathway's members
CREATE INDEX IF NOT EXISTS `idx_pathway_member_pathway_status` ON `pathway_member` (`pathway_id`, `status`, `created_date`);

-- a challenge's pathway
CREATE INDEX IF NOT EXISTS `idx_pathway_member_challenge_status` ON `pathway_member` (`challenge_id`, `status`);

-- promotions in a pathway
CREATE INDEX IF NOT EXISTS `idx_promotion_pathway` ON `promotion` (`pathway_id`);

-- an entry's promotion
CREATE INDEX IF NOT EXISTS `idx_promotion_from_entry` ON `promotion` (`from_challenge_id`, `source_entry_id`);

-- native challenges list
CREATE INDEX IF NOT EXISTS `idx_challenge_source_created` ON `challenge` (`source`, `created_date`);

-- a host organisation's challenges
CREATE INDEX IF NOT EXISTS `idx_challenge_host_org` ON `challenge` (`host_organisation_id`, `created_date`);

-- host requests by review status
CREATE INDEX IF NOT EXISTS `idx_challenge_draft_review_created` ON `challenge_draft` (`review_status`, `created_date`);

-- requests by origin
CREATE INDEX IF NOT EXISTS `idx_challenge_draft_origin_created` ON `challenge_draft` (`origin`, `created_date`);

-- template versions
CREATE INDEX IF NOT EXISTS `idx_challenge_draft_template_family` ON `challenge_draft` (`is_template`, `template_family_id`, `template_version`);

-- template library
CREATE INDEX IF NOT EXISTS `idx_challenge_draft_template_updated` ON `challenge_draft` (`is_template`, `updated_date`);

-- a challenge's current terms
CREATE INDEX IF NOT EXISTS `idx_terms_document_challenge_status` ON `terms_document` (`challenge_id`, `status`, `created_date`);

-- lifecycle gate checks
CREATE INDEX IF NOT EXISTS `idx_gate_check_challenge_code` ON `gate_check` (`challenge_id`, `gate_code`, `created_date`);

-- a guardian's children (Guardian dashboard)
CREATE INDEX IF NOT EXISTS `idx_guardian_child_guardian` ON `guardian_child` (`guardian_id`, `created_date`);

-- an entry's marketing uses
CREATE INDEX IF NOT EXISTS `idx_marketing_use_log_entry_used` ON `marketing_use_log` (`entry_id`, `used_at`);

-- a challenge's marketing uses
CREATE INDEX IF NOT EXISTS `idx_marketing_use_log_challenge_used` ON `marketing_use_log` (`challenge_id`, `used_at`);

-- a host's sign-offs
CREATE INDEX IF NOT EXISTS `idx_host_signoff_host_created` ON `host_signoff` (`host_email`, `created_date`);

-- entry checks per viral challenge
CREATE INDEX IF NOT EXISTS `idx_viral_entry_check_challenge_created` ON `viral_entry_check` (`challenge_id`, `created_date`);

-- published viral challenges in order
CREATE INDEX IF NOT EXISTS `idx_viral_challenge_status_order` ON `viral_challenge` (`status`, `sort_order`);

-- Check one table:  SHOW INDEX FROM `vote`;
