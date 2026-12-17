ALTER TABLE netco_payment_queue
    ADD COLUMN result_received BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN result_status VARCHAR(20),
    ADD COLUMN result_file_name VARCHAR(255),
    ADD COLUMN result_received_at TIMESTAMPTZ;

CREATE INDEX ix_netco_queue_pending_results
    ON netco_payment_queue(batch_id)
    WHERE result_received = FALSE;

ALTER TABLE netco_payment_queue
    ADD COLUMN result_provider_reference VARCHAR(255),
    ADD COLUMN result_reason VARCHAR(1000);
