-- Fees & Commissions (Thomas William): one editable rule per biller category (AC-29-B) and
-- promotions that make a biller free between two dates (AC-29-C).

CREATE TABLE fee_rule (
    category   VARCHAR(20) PRIMARY KEY
                   CHECK (category IN ('ELECTRICITY', 'WATER', 'MOBILE', 'INTERNET')),
    type       VARCHAR(10) NOT NULL CHECK (type IN ('FIXED', 'PERCENTAGE', 'TIERED')),
    fixed_fee  NUMERIC(19, 2) CHECK (fixed_fee >= 0),
    percent    NUMERIC(5, 2) CHECK (percent BETWEEN 0 AND 100),
    min_fee    NUMERIC(19, 2) CHECK (min_fee >= 0),
    threshold  NUMERIC(19, 2) CHECK (threshold >= 0), -- the low fee applies up to this amount
    low_fee    NUMERIC(19, 2) CHECK (low_fee >= 0),
    high_fee   NUMERIC(19, 2) CHECK (high_fee >= 0),
    -- each type has its own values
    CHECK ((type = 'FIXED') = (fixed_fee IS NOT NULL)),
    CHECK ((type = 'PERCENTAGE') = (percent IS NOT NULL AND min_fee IS NOT NULL)),
    CHECK ((type = 'TIERED')
        = (threshold IS NOT NULL AND low_fee IS NOT NULL AND high_fee IS NOT NULL))
);

-- The values of brief section 2.6.
INSERT INTO fee_rule (category, type, fixed_fee) VALUES
    ('ELECTRICITY', 'FIXED', 2.50),
    ('WATER', 'FIXED', 2.50);
INSERT INTO fee_rule (category, type, percent, min_fee) VALUES
    ('MOBILE', 'PERCENTAGE', 1.50, 1.00);
INSERT INTO fee_rule (category, type, threshold, low_fee, high_fee) VALUES
    ('INTERNET', 'TIERED', 200.00, 2.00, 4.00);

CREATE TABLE promotion (
    id         UUID PRIMARY KEY,
    biller_id  UUID        NOT NULL, -- no foreign key: the biller tables are not on main yet
    starts_at  TIMESTAMPTZ NOT NULL,
    ends_at    TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CHECK (ends_at >= starts_at) -- equal when it was cancelled before it started
);
CREATE INDEX ix_promotion_biller ON promotion (biller_id, ends_at);
