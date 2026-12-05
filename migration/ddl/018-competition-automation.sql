-- 018 — Competition automation, phase 1: scheduled jobs, the frozen public
-- vote, and finalist selection.
--
-- job_run
--   One row per (job, run_key): "close voting for challenge X", "select
--   finalists for challenge X". The unique key is the lock: a second copy of
--   the job (a restart, two app instances, a slow previous run) cannot insert
--   the same row, so the work happens once. A failed run is retried with a
--   back-off; a run left "running" by a crash is taken over after its lease.
--
-- vote_snapshot
--   The verified public vote at the moment voting closed, after the fraud
--   checks: totals per entry, how many votes were excluded, and a hash of it
--   all. Once a challenge has a snapshot, no vote is accepted or removed.
--
-- finalist_selection
--   The finalist list chosen from that snapshot, versioned. Only a confirmed
--   selection marks entries as finalists; review_required and
--   integrity_review hold everything until an admin acts.
--
-- Run once against the live database, BEFORE deploying the jar that uses it:
--   mysql -u <user> -p <database> < migration/ddl/018-competition-automation.sql

CREATE TABLE IF NOT EXISTS `job_run` (
  `id` VARCHAR(24) NOT NULL,
  `job` VARCHAR(64) NOT NULL,
  `run_key` VARCHAR(128) NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `attempts` INT NOT NULL DEFAULT 0,
  `started_at` DATETIME(3) NULL,
  `finished_at` DATETIME(3) NULL,
  `next_attempt_at` DATETIME(3) NULL,
  `last_error` TEXT NULL,
  `detail` LONGTEXT NULL,
  `lock_version` BIGINT NOT NULL DEFAULT 0,
  `created_date` DATETIME(3) NOT NULL,
  `updated_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_job_run` (`job`, `run_key`),
  KEY `idx_job_run_status` (`status`, `next_attempt_at`),
  CONSTRAINT `ck_job_run_status` CHECK (`status` IN ('running','done','failed','gave_up'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `vote_snapshot` (
  `challenge_id` VARCHAR(64) NOT NULL,
  `frozen_at` DATETIME(3) NOT NULL,
  `voting_closed_at` DATETIME(3) NULL,
  `total_valid` BIGINT NOT NULL DEFAULT 0,
  `total_excluded` BIGINT NOT NULL DEFAULT 0,
  `totals` LONGTEXT NOT NULL,
  `excluded_totals` LONGTEXT NULL,
  `snapshot_hash` VARCHAR(64) NOT NULL,
  `created_by` VARCHAR(255) NOT NULL,
  PRIMARY KEY (`challenge_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `finalist_selection` (
  `challenge_id` VARCHAR(64) NOT NULL,
  `version` INT NOT NULL DEFAULT 1,
  `status` VARCHAR(24) NOT NULL,
  `finalist_count` INT NOT NULL,
  `tie_break` VARCHAR(32) NOT NULL,
  `finalists` LONGTEXT NOT NULL,
  `ranking` LONGTEXT NULL,
  `reason` TEXT NULL,
  `snapshot_hash` VARCHAR(64) NULL,
  `selected_at` DATETIME(3) NOT NULL,
  `confirmed_at` DATETIME(3) NULL,
  `confirmed_by` VARCHAR(255) NULL,
  `lock_version` BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`challenge_id`),
  CONSTRAINT `ck_finalist_selection_status` CHECK (`status` IN
    ('confirmed','review_required','integrity_review'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
