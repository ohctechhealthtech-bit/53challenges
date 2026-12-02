-- 014 — Sessions ended by logout.
--
-- Each session token has an id (jti). Logging out records that id here until
-- the token would have expired anyway, so a copied token stops working at
-- logout instead of living on for up to 14 days. Rows past expires_at are
-- removed by the daily clean-up.
--
-- Safe to run once on the live database.

CREATE TABLE IF NOT EXISTS `session_denylist` (
  `jti` VARCHAR(64) NOT NULL,
  `email` VARCHAR(191) NULL,
  `expires_at` DATETIME(3) NOT NULL,
  `created_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`jti`),
  KEY `idx_session_denylist_expires` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
