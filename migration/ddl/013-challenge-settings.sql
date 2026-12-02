-- 013 — Challenge settings kept on this site (Phase 1 of removing Base44).
--
-- Challenges used to live on the parent Base44 platform. They now live in
-- this site's own `challenge` table; the settings that table has no column
-- for (entry fee, accepted entry types, judging weights, judges required,
-- capacity, the intro block, featured flag, and who manages the status) are
-- kept here as one JSON document per challenge.
--
-- managed_by = "admin" means the status is set by an admin in
-- Admin > All challenges. Without it the challenge follows the lifecycle
-- gates (host proposals).
--
-- Safe to run once on the live database.

CREATE TABLE IF NOT EXISTS `challenge_settings` (
  `challenge_id` VARCHAR(64) NOT NULL,
  `content` LONGTEXT NOT NULL,
  `updated_by` VARCHAR(255) NULL,
  `updated_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`challenge_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
