-- Accounts created on this site through "Create account".
--
-- Sign-up used to go to the Base44 platform, which sent the verification code
-- from its own mailer and held the password itself. Codes arrived late or not
-- at all, and nothing here could read the platform's token, so a new account
-- landed signed out. Sign-up now happens here: the code goes out through our
-- own mail server (SES) and the password hash lives in this table.
--
-- A row exists from the moment someone asks for a code. It is a usable
-- account only once email_verified is 1; until then it is a pending sign-up
-- and a fresh "Create account" for the same address replaces it.
--
-- Run once against the live database, BEFORE deploying the jar that uses it:
--   mysql -u <user> -p <database> < migration/ddl/002-local-account.sql

CREATE TABLE IF NOT EXISTS `local_account` (
  `id` VARCHAR(24) NOT NULL,
  `email` VARCHAR(255) NOT NULL,
  `full_name` VARCHAR(255) NULL,
  -- BCrypt. Never the password itself.
  `password_hash` VARCHAR(100) NOT NULL,
  `email_verified` TINYINT(1) NOT NULL DEFAULT 0,
  -- The current one-time code, as a SHA-256 hash; NULL once used.
  `code_hash` VARCHAR(64) NULL,
  `code_expires_at` DATETIME(3) NULL,
  `code_sent_at` DATETIME(3) NULL,
  `code_attempts` INT NOT NULL DEFAULT 0,
  `verified_at` DATETIME(3) NULL,
  -- "Forgot password": the current reset link's token, as a SHA-256 hash;
  -- NULL once used. One link at a time — asking again replaces it.
  `reset_token_hash` VARCHAR(64) NULL,
  `reset_expires_at` DATETIME(3) NULL,
  `created_date` DATETIME(3) NULL,
  `updated_date` DATETIME(3) NULL,
  PRIMARY KEY (`id`),
  -- One account per address. Addresses are stored lower-cased.
  UNIQUE KEY `uq_local_account_email` (`email`),
  KEY `idx_local_account_reset` (`reset_token_hash`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
