-- Event-driven showcase (Thomas William).

-- Payment events wait here until RabbitMQ has them, so nothing is lost while it is down.
CREATE TABLE payment_event_outbox (
    id            UUID PRIMARY KEY,
    type          VARCHAR(20)    NOT NULL CHECK (type IN ('COMPLETED', 'FAILED', 'UNKNOWN')),
    payment_id    UUID           NOT NULL,
    customer_id   UUID           NOT NULL,
    service_id    UUID           NOT NULL,
    reference     VARCHAR(50)    NOT NULL,
    bill_amount   NUMERIC(19, 2) NOT NULL,
    total_amount  NUMERIC(19, 2) NOT NULL,
    reason        VARCHAR(500),
    occurred_at   TIMESTAMPTZ    NOT NULL,
    published_at  TIMESTAMPTZ -- null while it waits
);
CREATE INDEX ix_payment_event_outbox_waiting ON payment_event_outbox (occurred_at)
    WHERE published_at IS NULL;

-- Reconciliation's own list of finished payments, to compare with the billers' settlement files.
CREATE TABLE reconciliation_payment (
    payment_id   UUID PRIMARY KEY, -- an event that comes twice is saved once
    reference    VARCHAR(50)    NOT NULL UNIQUE,
    service_id   UUID           NOT NULL,
    bill_amount  NUMERIC(19, 2) NOT NULL, -- what the biller should list, without our fee
    status       VARCHAR(10)    NOT NULL CHECK (status IN ('COMPLETED', 'FAILED')),
    finished_at  TIMESTAMPTZ    NOT NULL
);
CREATE INDEX ix_reconciliation_payment_day ON reconciliation_payment (finished_at);
