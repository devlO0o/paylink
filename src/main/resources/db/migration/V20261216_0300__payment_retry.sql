-- Asking the biller again about unknown payments (Thomas Sameh). Follows the ER diagram.

ALTER TABLE payment
    ADD COLUMN retry_count   INT NOT NULL DEFAULT 0,
    ADD COLUMN next_retry_at TIMESTAMPTZ; -- null when the biller will not be asked (again)

-- the scheduler searches by these every second
CREATE INDEX ix_payment_retry ON payment (status, next_retry_at);
