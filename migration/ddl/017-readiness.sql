-- 017 — Pre-Competition Readiness System.
--
-- readiness_record holds every readiness document as JSON, keyed by id and
-- typed by kind: platform records (insurance register, policies, staff
-- directory, payment/tax/child-safety configuration, templates), per-challenge
-- approvals, technical check evidence, auto-generated tasks, notifications,
-- the last evaluation snapshot, grandfather markers for challenges that were
-- already live, policy acceptances and admin configuration (category weights).
-- The wizard's own per-challenge answers live in challenge_settings under the
-- "readiness" key, which needs no migration.
--
-- readiness_audit is append-only: one row per evaluation change, approval,
-- stage transition (allowed or refused), check run and platform record change.
--
-- Safe to run once on the live database. Existing challenges are unaffected:
-- any challenge not in Draft when readiness first evaluates it is
-- grandfathered (its gates are advisory) so no live competition is disrupted.

CREATE TABLE IF NOT EXISTS `readiness_record` (
  `id` VARCHAR(191) NOT NULL,
  `kind` VARCHAR(32) NOT NULL,
  `challenge_id` VARCHAR(64) NULL,
  `content` LONGTEXT NOT NULL,
  `updated_by` VARCHAR(255) NULL,
  `updated_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_readiness_record_kind_challenge` (`kind`, `challenge_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `readiness_audit` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `challenge_id` VARCHAR(64) NULL,
  `event` VARCHAR(64) NOT NULL,
  `detail` LONGTEXT NULL,
  `actor` VARCHAR(255) NULL,
  `created_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_readiness_audit_challenge` (`challenge_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
