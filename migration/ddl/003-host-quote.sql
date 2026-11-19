-- Quotes and payment links sent to host applicants from the admin dashboard.
--
-- These used to be created by the main 53 site's hostRequestQuote, which only
-- accepts a session the main site issued itself. Sign-in now happens on this
-- site, so every admin was refused ("Admin access required"). Quotes are now
-- made here: a Stripe Checkout link, emailed through our own mail server.
--
-- One row per quote sent. Resending makes a new row and marks the earlier
-- open one 'superseded' (its Stripe link is cancelled), so the latest row for
-- a request is its current quote.
--
-- Run once against the live database, BEFORE deploying the jar that uses it:
--   mysql -u <user> -p <database> < migration/ddl/003-host-quote.sql

CREATE TABLE IF NOT EXISTS `host_quote` (
  `id` VARCHAR(24) NOT NULL,
  -- The host request: a local ChallengeDraft id or the main site's request id.
  `request_id` VARCHAR(64) NOT NULL,
  `request_source` VARCHAR(16) NOT NULL,
  `contact_email` VARCHAR(255) NOT NULL,
  `contact_name` VARCHAR(255) NULL,
  `title` VARCHAR(255) NULL,
  -- What Stripe charges, in cents, GST included.
  `amount_cents` BIGINT NOT NULL,
  `currency` VARCHAR(8) NOT NULL DEFAULT 'aud',
  `notes` TEXT NULL,
  `stripe_session_id` VARCHAR(255) NULL,
  `payment_url` TEXT NULL,
  `expires_at` DATETIME(3) NULL,
  -- pending | paid | expired | superseded
  `status` VARCHAR(16) NOT NULL,
  `email_sent` TINYINT(1) NOT NULL DEFAULT 0,
  `sent_at` DATETIME(3) NULL,
  `paid_at` DATETIME(3) NULL,
  `sent_by` VARCHAR(255) NULL,
  `created_date` DATETIME(3) NULL,
  `updated_date` DATETIME(3) NULL,
  PRIMARY KEY (`id`),
  KEY `idx_host_quote_request` (`request_id`, `created_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
