-- 015 — Judging details kept on this site (Phase 4 of removing Base44).
--
-- Judging used to run on the parent platform. It now uses this site's
-- judge_profile, competition_assignment, judging_panel and score tables. What
-- those have no column for is kept here as one JSON document per item:
--   kind 'judge'      judge level, bio, phone, sample works, application decision
--   kind 'assignment' why a judge was withdrawn, who invited them
--   kind 'round'      the scoring panel used for a challenge
--   kind 'tie'        an admin's decision on a tied result
--
-- Safe to run once on the live database.

CREATE TABLE IF NOT EXISTS `judging_extra` (
  `kind` VARCHAR(32) NOT NULL,
  `item_id` VARCHAR(64) NOT NULL,
  `content` LONGTEXT NOT NULL,
  `updated_by` VARCHAR(255) NULL,
  `updated_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`kind`, `item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
