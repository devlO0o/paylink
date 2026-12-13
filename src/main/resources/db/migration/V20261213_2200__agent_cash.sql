-- Agent cash deposits (Thomas William, FR-06 and FR-07).

-- The allowance is the settled cash an agent may still turn into wallet money.
ALTER TABLE agent
    ADD COLUMN active    BOOLEAN        NOT NULL DEFAULT TRUE,
    ADD COLUMN allowance NUMERIC(19, 2) NOT NULL DEFAULT 0 CHECK (allowance >= 0);

CREATE TABLE cash_deposit (
    reference   VARCHAR(50) PRIMARY KEY,
    agent_id    UUID           NOT NULL REFERENCES agent (id),
    wallet_id   UUID           NOT NULL REFERENCES wallet (id),
    amount      NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    status      VARCHAR(10)    NOT NULL CHECK (status IN ('PENDING', 'SUCCESSFUL', 'FAILED')),
    created_at  TIMESTAMPTZ    NOT NULL,
    closed_at   TIMESTAMPTZ, -- when it was confirmed or cancelled
    CHECK ((status = 'PENDING') = (closed_at IS NULL))
);
