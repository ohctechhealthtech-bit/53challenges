-- 009 — Media and play steps for each challenge page.
--
-- One row per challenge (platform challenge id): hero, card and mobile
-- images, demonstration and promotional videos, poster, captions, gallery,
-- alt text, illustrated play steps and a prize image. Edited from
-- Admin > All challenges > Edit > "Page media & play steps". Read publicly
-- by the challenge page; every value is validated when saved and when read.
--
-- Safe to run once on the live database.

CREATE TABLE IF NOT EXISTS `challenge_media` (
  `challenge_id` VARCHAR(64) NOT NULL,
  `content` LONGTEXT NOT NULL,
  `updated_by` VARCHAR(255) NULL,
  `updated_date` DATETIME(3) NOT NULL,
  PRIMARY KEY (`challenge_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
