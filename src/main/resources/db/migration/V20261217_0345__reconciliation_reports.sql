CREATE TABLE reconciliation_report (
    id UUID PRIMARY KEY,
    settlement_day DATE NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    matched INT NOT NULL CHECK (matched >= 0),
    paylink_count INT NOT NULL CHECK (paylink_count >= 0),
    biller_count INT NOT NULL CHECK (biller_count >= 0)
);
CREATE INDEX ix_reconciliation_report_day ON reconciliation_report (settlement_day);

CREATE TABLE reconciliation_discrepancy (
    id UUID PRIMARY KEY,
    report_id UUID NOT NULL REFERENCES reconciliation_report (id),
    reference VARCHAR(50) NOT NULL,
    kind VARCHAR(30) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    review_status VARCHAR(10) NOT NULL DEFAULT 'OPEN',
    paylink_service_id UUID,
    paylink_amount NUMERIC(19,2),
    paylink_status VARCHAR(10),
    biller_service_id UUID,
    biller_amount NUMERIC(19,2),
    biller_status VARCHAR(10)
);
CREATE INDEX ix_reconciliation_discrepancy_report ON reconciliation_discrepancy (report_id);
