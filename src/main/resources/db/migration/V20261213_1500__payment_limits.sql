-- Fraud Checks (Thomas William): the limits an admin can change (AC-16-B, AC-29-B).

CREATE TABLE payment_limits (
    id              INT PRIMARY KEY CHECK (id = 1), -- one row only
    basic_daily     NUMERIC(19, 2) NOT NULL CHECK (basic_daily > 0),
    verified_daily  NUMERIC(19, 2) NOT NULL CHECK (verified_daily >= basic_daily),
    min_payment     NUMERIC(19, 2) NOT NULL CHECK (min_payment > 0),
    max_payment     NUMERIC(19, 2) NOT NULL CHECK (max_payment >= min_payment)
);
INSERT INTO payment_limits (id, basic_daily, verified_daily, min_payment, max_payment)
VALUES (1, 5000.00, 30000.00, 5.00, 10000.00);

-- The daily limit and velocity checks read a customer's newest payments before every payment.
CREATE INDEX ix_payment_customer ON payment (customer_id, created_at);
