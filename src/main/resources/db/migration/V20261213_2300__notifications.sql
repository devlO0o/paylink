-- Notifications (Thomas William, FR-27, HC-05). Follows the ER diagram, with UUID ids.

-- One text per event and channel. {reference}, {total} and {reason} are filled in.
CREATE TABLE notification_template (
    id          INT PRIMARY KEY,
    event_type  VARCHAR(20)  NOT NULL CHECK (event_type IN ('COMPLETED', 'FAILED', 'UNKNOWN')),
    channel     VARCHAR(10)  NOT NULL CHECK (channel IN ('SMS', 'PUSH')),
    body        VARCHAR(500) NOT NULL,
    UNIQUE (event_type, channel)
);
INSERT INTO notification_template (id, event_type, channel, body)
SELECT row_number() OVER (), event_type, channel, body
FROM (VALUES
    ('COMPLETED', 'Your payment {reference} of {total} EGP is complete.'),
    ('FAILED', 'Your payment {reference} failed: {reason}. {total} EGP is back in your wallet.'),
    ('UNKNOWN', 'Your payment {reference} is being processed. {total} EGP stays held until the biller answers.')
) AS texts (event_type, body)
CROSS JOIN (VALUES ('SMS'), ('PUSH')) AS channels (channel);

-- No foreign keys to payment and customer: the events will arrive through a message broker.
CREATE TABLE notification (
    id               UUID PRIMARY KEY,
    payment_id       UUID         NOT NULL,
    customer_id      UUID         NOT NULL,
    event_type       VARCHAR(20)  NOT NULL,
    channel          VARCHAR(10)  NOT NULL,
    recipient        VARCHAR(30)  NOT NULL,
    body             TEXT         NOT NULL,
    status           VARCHAR(15)  NOT NULL CHECK (status IN ('PENDING', 'SENT', 'UNDELIVERED')),
    attempts         INT          NOT NULL,
    next_attempt_at  TIMESTAMPTZ, -- null when it was sent or given up
    last_error       VARCHAR(500),
    created_at       TIMESTAMPTZ  NOT NULL,
    sent_at          TIMESTAMPTZ,
    CHECK ((status = 'PENDING') = (next_attempt_at IS NOT NULL)),
    UNIQUE (payment_id, event_type, channel) -- an event that comes twice sends one message
);
CREATE INDEX ix_notification_due ON notification (next_attempt_at) WHERE status = 'PENDING';
