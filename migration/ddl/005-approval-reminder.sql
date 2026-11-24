-- When each reviewer was last reminded about entries waiting for their approval.
--
-- A job checks the review queue every 30 minutes. Anyone with entries waiting
-- on them (admins for admin-managed challenges, the host for a host-managed
-- one) is emailed straight away, then at most once every 12 hours while
-- anything is still waiting. The row is removed when their queue is empty, so
-- the next new entry reminds them straight away again.
--
-- Run once against the live database, BEFORE deploying the jar that uses it:
--   mysql -u <user> -p <database> < migration/ddl/005-approval-reminder.sql

CREATE TABLE IF NOT EXISTS `approval_reminder` (
  `recipient_email` VARCHAR(255) NOT NULL,
  `last_sent_at` DATETIME(3) NOT NULL,
  `last_count` INT NOT NULL DEFAULT 0,
  `updated_date` DATETIME(3) NULL,
  PRIMARY KEY (`recipient_email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
