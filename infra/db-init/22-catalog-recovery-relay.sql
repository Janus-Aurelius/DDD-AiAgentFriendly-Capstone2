ALTER TABLE catalog.recovery_fact_outbox
    ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACKNOWLEDGED', 'FAILED')),
    ADD COLUMN IF NOT EXISTS attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 5),
    ADD COLUMN IF NOT EXISTS retry_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    ADD COLUMN IF NOT EXISTS last_failure TEXT CHECK (last_failure IN ('SEND_FAILED', 'ACK_FAILED', 'ACK_TIMEOUT')),
    ADD COLUMN IF NOT EXISTS acknowledged_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS broker_partition INTEGER,
    ADD COLUMN IF NOT EXISTS broker_offset BIGINT,
    ADD COLUMN IF NOT EXISTS redrive_count INTEGER NOT NULL DEFAULT 0 CHECK (redrive_count BETWEEN 0 AND 1),
    ADD COLUMN IF NOT EXISTS redrive_reason TEXT CHECK (char_length(redrive_reason) BETWEEN 1 AND 256);

CREATE INDEX IF NOT EXISTS recovery_fact_pending_idx
    ON catalog.recovery_fact_outbox (retry_at, recorded_at, event_id) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS recovery_fact_unacknowledged_idx
    ON catalog.recovery_fact_outbox (family_id, sequence) WHERE status <> 'ACKNOWLEDGED';
