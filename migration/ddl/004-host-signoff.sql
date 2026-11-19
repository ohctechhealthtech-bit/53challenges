-- Host sign-off before a host-requested challenge goes live.
--
-- Replaces the admin "interim compliance gate" as the thing that holds a
-- challenge back. A challenge an admin creates directly opens on its own
-- dates. A challenge made from a host's request is registered here when the
-- admin converts or approves the request, and stays closed to entries and
-- votes until the host confirms the policy checklist and signs off from their
-- dashboard.
--
-- A challenge with no row here is not held (that includes every challenge
-- that existed before this table).
--
-- Run once against the live database, BEFORE deploying the jar that uses it:
--   mysql -u <user> -p <database> < migration/ddl/004-host-signoff.sql

CREATE TABLE IF NOT EXISTS `host_signoff` (
  `id` VARCHAR(24) NOT NULL,
  `challenge_id` VARCHAR(64) NOT NULL,
  -- The host request (main site) or proposal (local /host-apply draft).
  `request_id` VARCHAR(64) NULL,
  `request_source` VARCHAR(16) NOT NULL,
  -- Who may sign off: the host's account email, lower-cased.
  `host_email` VARCHAR(255) NOT NULL,
  `challenge_title` VARCHAR(255) NULL,
  -- awaiting_signoff | live
  `status` VARCHAR(24) NOT NULL,
  -- The confirmed checklist, as JSON, exactly as the host ticked it.
  `checklist` TEXT NULL,
  `signed_name` VARCHAR(255) NULL,
  `signed_by` VARCHAR(255) NULL,
  `signed_at` DATETIME(3) NULL,
  `registered_by` VARCHAR(255) NULL,
  `created_date` DATETIME(3) NULL,
  `updated_date` DATETIME(3) NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_host_signoff_challenge` (`challenge_id`),
  KEY `idx_host_signoff_host` (`host_email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
