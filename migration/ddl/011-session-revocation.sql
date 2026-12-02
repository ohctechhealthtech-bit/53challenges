-- 011 - Server-side sign-out ("sign out everywhere", password reset).
--
-- Additive only: one new, empty table. Safe to run on the live database.
-- Until it exists, the server simply skips the check (and logs that once).

CREATE TABLE IF NOT EXISTS `session_revocation` (
  `email` VARCHAR(191) NOT NULL,
  `valid_after` DATETIME(6) NOT NULL,
  PRIMARY KEY (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
