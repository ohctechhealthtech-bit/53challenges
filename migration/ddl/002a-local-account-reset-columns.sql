-- Adds the "Forgot password" columns to local_account.
--
-- They were added to 002-local-account.sql after it may already have been
-- run on the live database. CREATE TABLE IF NOT EXISTS does not add columns to
-- a table that exists, so a database that ran the earlier 002 lacks them and
-- the server fails on every sign-up and sign-in that reads local_account.
--
-- Safe to run whether or not they exist (MariaDB's IF NOT EXISTS). Run after
-- 002-local-account.sql and before deploying the jar:
--   mysql -u <user> -p <database> < migration/ddl/002a-local-account-reset-columns.sql

ALTER TABLE `local_account`
  ADD COLUMN IF NOT EXISTS `reset_token_hash` VARCHAR(64) NULL AFTER `verified_at`,
  ADD COLUMN IF NOT EXISTS `reset_expires_at` DATETIME(3) NULL AFTER `reset_token_hash`;

CREATE INDEX IF NOT EXISTS `idx_local_account_reset` ON `local_account` (`reset_token_hash`);
