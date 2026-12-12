CREATE TABLE notifications (
    id                    UUID          NOT NULL,
    event_id              UUID          NOT NULL,
    event_type            VARCHAR(100)  NOT NULL,
    exception_id          UUID,
    transaction_reference VARCHAR(50),
    channel               VARCHAR(20)   NOT NULL,
    recipient             VARCHAR(200)  NOT NULL,
    subject               VARCHAR(255)  NOT NULL,
    body                  VARCHAR(2000) NOT NULL,
    status                VARCHAR(20)   NOT NULL,
    attempts              INTEGER       NOT NULL DEFAULT 0,
    last_error            VARCHAR(500),
    created_at            TIMESTAMPTZ   NOT NULL,
    sent_at               TIMESTAMPTZ,
    version               BIGINT        NOT NULL DEFAULT 0,

    CONSTRAINT pk_notifications PRIMARY KEY (id),
    -- One notification per source event, even if the event is delivered more than once.
    CONSTRAINT uq_notifications_event UNIQUE (event_id),
    CONSTRAINT ck_notifications_channel CHECK (channel IN ('EMAIL', 'WEBHOOK')),
    CONSTRAINT ck_notifications_status CHECK (status IN ('PENDING', 'SENT', 'FAILED'))
);

CREATE INDEX idx_notifications_status_created ON notifications (status, created_at DESC);

CREATE TABLE processed_events (
    event_id       UUID         NOT NULL,
    consumer_group VARCHAR(100) NOT NULL,
    event_type     VARCHAR(100) NOT NULL,
    processed_at   TIMESTAMPTZ  NOT NULL,

    CONSTRAINT pk_notification_processed_events PRIMARY KEY (event_id)
);
