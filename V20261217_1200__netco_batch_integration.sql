-- NetCo daily CSV batch integration.
-- Queue rows are idempotent by payment reference; batch IDs are persisted before file creation.

INSERT INTO biller (id, code, name, adapter_key, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-0000000000b4',
        'NETCO', 'NetCo', 'NETCO', now(), now());

INSERT INTO biller_service (id, biller_id, code, name, category, min_amount, max_amount,
    supports_inquiry)
VALUES ('00000000-0000-0000-0000-0000000000a4',
        '00000000-0000-0000-0000-0000000000b4',
        'INTERNET_BILL', 'Internet bill', 'INTERNET', 5.00, 10000.00, false);

INSERT INTO service_input_field (id, service_id, field_key, label, validation_regex, sort_order)
VALUES ('00000000-0000-0000-0000-0000000000f4',
        '00000000-0000-0000-0000-0000000000a4',
        'accountNumber', 'Internet account number', '^[0-9]{6,20}$', 1);

CREATE TABLE netco_batch (
    batch_id           VARCHAR(100) PRIMARY KEY,
    created_at         TIMESTAMPTZ NOT NULL,
    file_written       BOOLEAN NOT NULL DEFAULT FALSE,
    file_name          VARCHAR(255),
    results_processed  BOOLEAN NOT NULL DEFAULT FALSE,
    result_file_name   VARCHAR(255)
);

CREATE TABLE netco_payment_queue (
    reference       VARCHAR(50) PRIMARY KEY,
    account_number  VARCHAR(20) NOT NULL,
    bill_amount     NUMERIC(19, 2) NOT NULL CHECK (bill_amount > 0),
    queued_at       TIMESTAMPTZ NOT NULL,
    batch_id        VARCHAR(100),
    CONSTRAINT fk_netco_queue_batch FOREIGN KEY (batch_id) REFERENCES netco_batch(batch_id)
);

CREATE INDEX ix_netco_queue_unbatched ON netco_payment_queue(queued_at)
    WHERE batch_id IS NULL;
CREATE INDEX ix_netco_queue_batch ON netco_payment_queue(batch_id);
