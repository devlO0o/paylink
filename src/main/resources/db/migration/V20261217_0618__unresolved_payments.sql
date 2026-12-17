
CREATE TABLE reconciliation_pending (
    payment_id UUID PRIMARY KEY,
    reference VARCHAR(50) NOT NULL UNIQUE,
    service_id UUID NOT NULL,
    bill_amount NUMERIC(19, 2) NOT NULL CHECK (bill_amount > 0),
    unknown_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_reconciliation_pending_day
    ON reconciliation_pending (unknown_at);
