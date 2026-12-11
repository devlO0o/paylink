-- Accounts & Wallet (Thomas William). Decisions: Thomas-William-decisions.md
-- Balances are stored on the wallet but change only together with a ledger entry (AC-08-B).

CREATE TABLE customer (
    id          UUID PRIMARY KEY,
    name        VARCHAR(255) NOT NULL,
    phone       VARCHAR(30)  NOT NULL UNIQUE,
    level       VARCHAR(20)  NOT NULL CHECK (level IN ('BASIC', 'VERIFIED')),
    created_at  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE agent (
    id           UUID PRIMARY KEY,
    shop_name    VARCHAR(255) NOT NULL,
    terminal_id  VARCHAR(50)  NOT NULL UNIQUE
);

CREATE TABLE wallet (
    id                 UUID PRIMARY KEY,
    wallet_type        VARCHAR(10)    NOT NULL CHECK (wallet_type IN ('CUSTOMER', 'AGENT', 'SYSTEM')),
    owner_id           UUID,
    system_code        VARCHAR(30)    UNIQUE,
    available_balance  NUMERIC(19, 2) NOT NULL DEFAULT 0 CHECK (available_balance >= 0),
    held_balance       NUMERIC(19, 2) NOT NULL DEFAULT 0 CHECK (held_balance >= 0),
    version            BIGINT         NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ    NOT NULL,
    -- system wallets have a code and no owner; customer/agent wallets have an owner and no code
    CHECK ((wallet_type = 'SYSTEM' AND owner_id IS NULL AND system_code IS NOT NULL)
        OR (wallet_type <> 'SYSTEM' AND owner_id IS NOT NULL AND system_code IS NULL)),
    UNIQUE (wallet_type, owner_id)
);

CREATE TABLE ledger_entry (
    id          UUID PRIMARY KEY,
    wallet_id   UUID           NOT NULL REFERENCES wallet (id),
    type        VARCHAR(20)    NOT NULL CHECK (type IN
                    ('TOP_UP', 'HOLD', 'RELEASE', 'CAPTURE', 'FEE_INCOME', 'COMMISSION', 'REFUND')),
    amount      NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    payment_id  UUID,
    reason      VARCHAR(255),
    created_at  TIMESTAMPTZ    NOT NULL
);
CREATE INDEX ix_ledger_entry_wallet ON ledger_entry (wallet_id, created_at);
-- one hold per payment, and it is closed (captured or released) at most once
CREATE UNIQUE INDEX ux_ledger_entry_hold ON ledger_entry (payment_id) WHERE type = 'HOLD';
CREATE UNIQUE INDEX ux_ledger_entry_hold_close ON ledger_entry (payment_id)
    WHERE type IN ('CAPTURE', 'RELEASE');

CREATE TABLE wallet_restriction (
    id          UUID PRIMARY KEY,
    wallet_id   UUID         NOT NULL REFERENCES wallet (id),
    reason      VARCHAR(20)  NOT NULL CHECK (reason IN ('ADMIN_FREEZE', 'SUPPORT_BLOCK', 'VELOCITY')),
    note        VARCHAR(500),
    starts_at   TIMESTAMPTZ  NOT NULL,
    ends_at     TIMESTAMPTZ,
    lifted_at   TIMESTAMPTZ,
    created_by  VARCHAR(100) NOT NULL
);
CREATE INDEX ix_wallet_restriction_wallet ON wallet_restriction (wallet_id);

CREATE TABLE audit_log (
    id           UUID PRIMARY KEY,
    actor        VARCHAR(100)   NOT NULL,
    action       VARCHAR(50)    NOT NULL,
    entity_type  VARCHAR(50)    NOT NULL,
    entity_id    VARCHAR(100)   NOT NULL,
    reason       VARCHAR(500),
    amount       NUMERIC(19, 2),
    outcome      VARCHAR(20)    NOT NULL,
    created_at   TIMESTAMPTZ    NOT NULL
);

-- Ledger and audit records are immutable (FR-08, AC-08-C): the database refuses UPDATE and DELETE.
CREATE FUNCTION refuse_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER ledger_entry_append_only BEFORE UPDATE OR DELETE ON ledger_entry
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER audit_log_append_only BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION refuse_change();

-- PayLink's own wallet for service fees (AC-25-C).
INSERT INTO wallet (id, wallet_type, system_code, created_at)
VALUES (gen_random_uuid(), 'SYSTEM', 'FEE_INCOME', now());
