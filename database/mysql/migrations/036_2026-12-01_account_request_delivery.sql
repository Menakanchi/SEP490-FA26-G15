-- Migration 036 (renumbered from 034 when merged into main on 01/12/2026).
-- Delivery lease for durable post-commit account notification; apply after 035.
ALTER TABLE account_request_items
  ADD COLUMN email_lease_token VARCHAR(36) NULL,
  ADD COLUMN email_lease_until DATETIME NULL,
  ADD COLUMN email_attempts INT UNSIGNED NOT NULL DEFAULT 0,
  ADD KEY idx_account_item_delivery (email_status, email_lease_until, id);
