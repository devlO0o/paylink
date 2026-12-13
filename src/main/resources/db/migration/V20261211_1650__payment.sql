-- Payment Processing (Thomas Sameh). Follows the ER diagram, with UUID ids.

-- The 8 states of brief section 2.5, written once and used by both tables.
CREATE DOMAIN payment_status AS VARCHAR(20) CHECK (VALUE IN
    ('INITIATED', 'FUNDS_HELD', 'SENT_TO_BILLER', 'UNKNOWN',
     'COMPLETED', 'FAILED', 'REJECTED', 'REFUNDED'));

CREATE TABLE payment (
    id                 UUID PRIMARY KEY,
    reference          VARCHAR(50)    NOT NULL UNIQUE,
    channel            VARCHAR(10)    NOT NULL CHECK (channel IN ('APP', 'AGENT')),
    customer_id        UUID           NOT NULL REFERENCES customer (id),
    wallet_id          UUID           NOT NULL REFERENCES wallet (id),
    agent_id           UUID           REFERENCES agent (id),
    service_id         UUID           NOT NULL, -- no foreign key: the biller tables are not on main yet
    input_values       JSONB          NOT NULL,
    bill_amount        NUMERIC(19, 2) NOT NULL CHECK (bill_amount > 0),
    fee_amount         NUMERIC(19, 2) NOT NULL CHECK (fee_amount >= 0),
    commission_amount  NUMERIC(19, 2) NOT NULL DEFAULT 0 CHECK (commission_amount >= 0),
    total_amount       NUMERIC(19, 2) NOT NULL,
    status             payment_status NOT NULL,
    failure_reason     VARCHAR(500),
    biller_reference   VARCHAR(100),
    version            BIGINT         NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ    NOT NULL,
    updated_at         TIMESTAMPTZ    NOT NULL,
    completed_at       TIMESTAMPTZ,
    CHECK (total_amount = bill_amount + fee_amount)
);

CREATE TABLE payment_status_history (
    id           UUID PRIMARY KEY,
    payment_id   UUID           NOT NULL REFERENCES payment (id),
    from_status  payment_status, -- null on the first row, when the payment is created
    to_status    payment_status NOT NULL,
    event        VARCHAR(30)    NOT NULL,
    reason       VARCHAR(500),
    changed_by   UUID, -- no foreign key: there is no users table
    changed_at   TIMESTAMPTZ    NOT NULL
);
CREATE INDEX ix_payment_status_history_payment ON payment_status_history (payment_id, changed_at);

-- One payment per key in each wallet: if two requests come together, the database refuses the second.
CREATE TABLE idempotency_key (
    id               UUID PRIMARY KEY,
    wallet_id        UUID         NOT NULL REFERENCES wallet (id),
    idempotency_key  VARCHAR(100) NOT NULL,
    payment_id       UUID         NOT NULL REFERENCES payment (id),
    created_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ux_idempotency_key UNIQUE (wallet_id, idempotency_key)
);
