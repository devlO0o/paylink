-- Day 2, Accounts & Wallet (Thomas William): logins and roles, OTP codes, PIN, upgrade requests.
-- Decisions: Thomas-William-decisions.md (Day 2 section).

CREATE TABLE user_account (
    id             UUID PRIMARY KEY,
    login          VARCHAR(50)  NOT NULL UNIQUE,
    password_hash  VARCHAR(100) NOT NULL,
    role           VARCHAR(10)  NOT NULL
                       CHECK (role IN ('CUSTOMER', 'AGENT', 'SUPPORT', 'ADMIN', 'FINANCE')),
    customer_id    UUID UNIQUE REFERENCES customer (id),
    agent_id       UUID UNIQUE REFERENCES agent (id),
    created_at     TIMESTAMPTZ  NOT NULL,
    -- a customer login points to its customer, an agent login to its agent, staff to neither
    CHECK ((role = 'CUSTOMER' AND customer_id IS NOT NULL AND agent_id IS NULL)
        OR (role = 'AGENT' AND agent_id IS NOT NULL AND customer_id IS NULL)
        OR (role IN ('SUPPORT', 'ADMIN', 'FINANCE') AND customer_id IS NULL AND agent_id IS NULL))
);

-- One-time codes sent by SMS: stored hashed, valid 5 minutes, 3 wrong tries.
CREATE TABLE otp_code (
    id          UUID PRIMARY KEY,
    phone       VARCHAR(30)  NOT NULL,
    purpose     VARCHAR(10)  NOT NULL CHECK (purpose IN ('REGISTER', 'PIN')),
    code_hash   VARCHAR(100) NOT NULL,
    expires_at  TIMESTAMPTZ  NOT NULL,
    attempts    INT          NOT NULL DEFAULT 0,
    used_at     TIMESTAMPTZ,
    created_at  TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_otp_code_phone ON otp_code (phone, purpose, created_at);

-- AC-02-C: a customer asks for VERIFIED with a national ID; an Admin approves or rejects.
CREATE TABLE upgrade_request (
    id               UUID PRIMARY KEY,
    customer_id      UUID         NOT NULL REFERENCES customer (id),
    national_id      VARCHAR(14)  NOT NULL,
    status           VARCHAR(10)  NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    decided_by       VARCHAR(100),
    decision_reason  VARCHAR(500),
    created_at       TIMESTAMPTZ  NOT NULL,
    decided_at       TIMESTAMPTZ
);
-- at most one open request per customer
CREATE UNIQUE INDEX ux_upgrade_request_pending ON upgrade_request (customer_id)
    WHERE status = 'PENDING';

-- FR-02: payment PIN verifier (BCrypt, NFR-01).
ALTER TABLE customer ADD COLUMN pin_hash VARCHAR(100);

-- AC-09-C: staff restrictions carry a case reference (empty only for automatic VELOCITY blocks).
ALTER TABLE wallet_restriction ADD COLUMN case_reference VARCHAR(100);
