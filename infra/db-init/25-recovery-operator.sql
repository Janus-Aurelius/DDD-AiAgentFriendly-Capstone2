-- Provisioned by the database administrator. Grant membership only to named lab operators.
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = 'pim_recovery_operator') THEN
        CREATE ROLE pim_recovery_operator NOLOGIN;
    END IF;
END
$$;

CREATE SCHEMA IF NOT EXISTS recovery_ops;
REVOKE ALL ON SCHEMA recovery_ops FROM PUBLIC;
GRANT USAGE ON SCHEMA recovery_ops TO pim_recovery_operator;

CREATE TABLE IF NOT EXISTS recovery_ops.redrive_audit (
    audit_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operator_name name NOT NULL,
    event_id uuid NOT NULL,
    reason text NOT NULL CHECK (char_length(reason) BETWEEN 1 AND 256),
    outcome text NOT NULL CHECK (outcome IN ('QUEUED', 'NOT_QUEUED')),
    recorded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE OR REPLACE VIEW recovery_ops.failed_delivery AS
SELECT event_id, sequence, attempts, last_failure, recorded_at, redrive_count
FROM catalog.recovery_fact_outbox
WHERE status = 'FAILED';

CREATE OR REPLACE VIEW recovery_ops.quarantine AS
SELECT partition_id, broker_offset, reason
FROM syndication.recovery_quarantine
WHERE resolved_at IS NULL;

CREATE OR REPLACE FUNCTION recovery_ops.redrive(requested_event uuid, operator_reason text)
RETURNS text LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    result text;
BEGIN
    IF requested_event IS NULL OR operator_reason IS NULL
        OR length(btrim(operator_reason)) NOT BETWEEN 1 AND 256 OR length(operator_reason) > 256 THEN
        RAISE EXCEPTION 'Redrive requires an event ID and a reason of 1 to 256 characters';
    END IF;

    UPDATE catalog.recovery_fact_outbox
    SET status = 'PENDING', attempts = 0, retry_at = clock_timestamp(),
        redrive_count = redrive_count + 1, redrive_reason = operator_reason
    WHERE event_id = requested_event AND status = 'FAILED' AND redrive_count = 0;

    result := CASE WHEN FOUND THEN 'QUEUED' ELSE 'NOT_QUEUED' END;
    INSERT INTO recovery_ops.redrive_audit(operator_name, event_id, reason, outcome)
    VALUES (session_user, requested_event, operator_reason, result);
    RETURN result;
END
$$;

REVOKE ALL ON FUNCTION recovery_ops.redrive(uuid, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION recovery_ops.redrive(uuid, text) TO pim_recovery_operator;
GRANT SELECT ON recovery_ops.failed_delivery, recovery_ops.quarantine TO pim_recovery_operator;
