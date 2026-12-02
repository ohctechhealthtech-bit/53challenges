-- 016 — Results, tie-breaks and winners (Phase 4).
--
-- One results record per challenge moves through
--   draft → calculating → provisional → tie_break_pending → awaiting_approval
--   → finalized → published
-- Winners are stored per challenge, award and result version. The unique keys
-- and checks below enforce, in the database itself, that an entry wins an
-- award at most once per version, that a place is held by one entry unless
-- the published rules allow joint winners (joint_index), and that no place
-- falls outside the award's configured number of places.
--
-- Safe to run once on the live database. Run 013 and 015 first.

CREATE TABLE IF NOT EXISTS `challenge_result` (
  `challenge_id` VARCHAR(64) NOT NULL,
  `status` VARCHAR(32) NOT NULL,
  `result_version` INT NOT NULL DEFAULT 1,
  `rules_version` INT NOT NULL DEFAULT 0,
  `calculation` LONGTEXT NULL,
  `calculation_hash` VARCHAR(64) NULL,
  `calculated_at` DATETIME(3) NULL,
  `submitted_by` VARCHAR(255) NULL,
  `submitted_at` DATETIME(3) NULL,
  `approved_by` VARCHAR(255) NULL,
  `approved_at` DATETIME(3) NULL,
  `published_by` VARCHAR(255) NULL,
  `published_at` DATETIME(3) NULL,
  `lock_version` BIGINT NOT NULL DEFAULT 0,
  `updated_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`challenge_id`),
  CONSTRAINT `ck_challenge_result_status` CHECK (`status` IN
    ('draft','calculating','provisional','tie_break_pending','awaiting_approval','finalized','published'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `challenge_winner` (
  `id` VARCHAR(24) NOT NULL,
  `challenge_id` VARCHAR(64) NOT NULL,
  `award_key` VARCHAR(40) NOT NULL,
  `result_version` INT NOT NULL,
  `entry_id` VARCHAR(64) NOT NULL,
  `place` INT NOT NULL,
  `joint_index` INT NOT NULL DEFAULT 0,
  `max_places` INT NOT NULL,
  `score` DECIMAL(12,2) NULL,
  `basis` VARCHAR(255) NULL,
  `created_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_winner_entry` (`challenge_id`, `award_key`, `result_version`, `entry_id`),
  UNIQUE KEY `uk_winner_place` (`challenge_id`, `award_key`, `result_version`, `place`, `joint_index`),
  KEY `idx_winner_challenge` (`challenge_id`, `result_version`),
  CONSTRAINT `ck_winner_place` CHECK (`place` >= 1 AND `place` <= `max_places`),
  CONSTRAINT `ck_winner_joint` CHECK (`joint_index` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `tie_resolution` (
  `id` VARCHAR(24) NOT NULL,
  `challenge_id` VARCHAR(64) NOT NULL,
  `award_key` VARCHAR(40) NOT NULL,
  `result_version` INT NOT NULL,
  `place` INT NOT NULL,
  `entry_ids` LONGTEXT NOT NULL,
  `method` VARCHAR(32) NOT NULL,
  `status` VARCHAR(24) NOT NULL,
  `winner_entry_id` VARCHAR(64) NULL,
  `reason` TEXT NULL,
  `evidence` TEXT NULL,
  `opened_by` VARCHAR(255) NULL,
  `opened_at` DATETIME(3) NULL,
  `round_ends_at` DATETIME(3) NULL,
  `proposed_by` VARCHAR(255) NULL,
  `proposed_at` DATETIME(3) NULL,
  `approved_by` VARCHAR(255) NULL,
  `approved_at` DATETIME(3) NULL,
  `lock_version` BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_tie_challenge` (`challenge_id`, `result_version`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `tie_break_vote` (
  `id` VARCHAR(24) NOT NULL,
  `resolution_id` VARCHAR(24) NOT NULL,
  `entry_id` VARCHAR(64) NOT NULL,
  `voter_email` VARCHAR(191) NOT NULL,
  `created_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tie_vote_voter` (`resolution_id`, `voter_email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `result_audit` (
  `id` VARCHAR(24) NOT NULL,
  `challenge_id` VARCHAR(64) NOT NULL,
  `result_version` INT NOT NULL,
  `at` DATETIME(3) NOT NULL,
  `actor` VARCHAR(255) NOT NULL,
  `action` VARCHAR(64) NOT NULL,
  `reason` TEXT NULL,
  `detail` LONGTEXT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_result_audit_challenge` (`challenge_id`, `at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `competition_rules_version` (
  `challenge_id` VARCHAR(64) NOT NULL,
  `version` INT NOT NULL,
  `content` LONGTEXT NOT NULL,
  `reason` TEXT NULL,
  `created_by` VARCHAR(255) NULL,
  `created_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`challenge_id`, `version`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- A prize is paid once per entry and placing on a ledger. If this fails,
-- duplicate payout rows already exist: remove them, then run it again.
ALTER TABLE `prize_payout`
  ADD UNIQUE KEY IF NOT EXISTS `uk_prize_payout_once` (`ledger_id`, `entry_id`, `placing`);
