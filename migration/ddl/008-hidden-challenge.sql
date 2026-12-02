-- 008 — Challenges hidden on this site.
--
-- For platform challenges that cannot be archived or deleted on the parent
-- platform (a challenge in an archived season is permanently read-only
-- there). A row here removes the challenge from every public list and page,
-- hides its entries, and refuses entries and votes. Admins manage the list
-- in Admin > Dashboard > 53 Second Viral > "Hidden on this site".
--
-- Safe to run once on the live database.

CREATE TABLE IF NOT EXISTS `hidden_challenge` (
  `challenge_id` VARCHAR(64) NOT NULL,
  `title` VARCHAR(255) NULL,
  `reason` VARCHAR(255) NULL,
  `hidden_by` VARCHAR(255) NULL,
  `created_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`challenge_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
