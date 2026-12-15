-- Biller Catalog (Tarek): billers, their services and the fields a customer must type
-- (FR-6, FR-7, AC-29-E). Addresses and timeouts of the billers are in configuration, not here.

CREATE TABLE biller (
    id          UUID PRIMARY KEY,
    code        VARCHAR(30)  NOT NULL UNIQUE,
    name        VARCHAR(100) NOT NULL,
    -- which adapter talks to this biller; the factory looks it up by this key
    adapter_key VARCHAR(30)  NOT NULL,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE biller_service (
    id               UUID PRIMARY KEY,
    biller_id        UUID         NOT NULL REFERENCES biller (id),
    code             VARCHAR(30)  NOT NULL,
    name             VARCHAR(100) NOT NULL,
    category         VARCHAR(20)  NOT NULL
                         CHECK (category IN ('ELECTRICITY', 'WATER', 'MOBILE', 'INTERNET')),
    min_amount       NUMERIC(19, 2) NOT NULL CHECK (min_amount > 0),
    max_amount       NUMERIC(19, 2) NOT NULL CHECK (max_amount >= min_amount),
    supports_inquiry BOOLEAN      NOT NULL,
    active           BOOLEAN      NOT NULL DEFAULT TRUE,
    UNIQUE (biller_id, code)
);
CREATE INDEX ix_biller_service_biller ON biller_service (biller_id);

CREATE TABLE service_input_field (
    id               UUID PRIMARY KEY,
    service_id       UUID         NOT NULL REFERENCES biller_service (id),
    field_key        VARCHAR(30)  NOT NULL,
    label            VARCHAR(100) NOT NULL,
    validation_regex VARCHAR(200) NOT NULL,
    sort_order       INT          NOT NULL,
    UNIQUE (service_id, field_key)
);

-- The 3 required billers, with fixed ids so tests and the demo can use them.
INSERT INTO biller (id, code, name, adapter_key, created_at, updated_at) VALUES
    ('00000000-0000-0000-0000-0000000000b1', 'ELECTROCO', 'ElectroCo', 'ELECTROCO', now(), now()),
    ('00000000-0000-0000-0000-0000000000b2', 'AQUACO', 'AquaCo', 'AQUACO', now(), now()),
    ('00000000-0000-0000-0000-0000000000b3', 'TOPUPNET', 'TopUpNet', 'TOPUPNET', now(), now());

INSERT INTO biller_service (id, biller_id, code, name, category, min_amount, max_amount,
    supports_inquiry) VALUES
    ('00000000-0000-0000-0000-0000000000a1', '00000000-0000-0000-0000-0000000000b1',
        'ELECTRICITY_BILL', 'Electricity bill', 'ELECTRICITY', 5.00, 10000.00, TRUE),
    ('00000000-0000-0000-0000-0000000000a2', '00000000-0000-0000-0000-0000000000b2',
        'WATER_BILL', 'Water bill', 'WATER', 5.00, 10000.00, TRUE),
    ('00000000-0000-0000-0000-0000000000a3', '00000000-0000-0000-0000-0000000000b3',
        'MOBILE_TOPUP', 'Mobile top-up', 'MOBILE', 5.00, 10000.00, FALSE);

INSERT INTO service_input_field (id, service_id, field_key, label, validation_regex, sort_order)
VALUES
    ('00000000-0000-0000-0000-0000000000f1', '00000000-0000-0000-0000-0000000000a1',
        'meterNumber', 'Meter number', '^[0-9]{6,12}$', 1),
    ('00000000-0000-0000-0000-0000000000f2', '00000000-0000-0000-0000-0000000000a2',
        'accountNumber', 'Water account number', '^[0-9]{6,12}$', 1),
    ('00000000-0000-0000-0000-0000000000f3', '00000000-0000-0000-0000-0000000000a3',
        'phoneNumber', 'Mobile number', '^01[0-9]{9}$', 1);
