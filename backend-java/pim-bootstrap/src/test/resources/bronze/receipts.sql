CREATE SCHEMA bronze;
REVOKE ALL ON SCHEMA bronze FROM PUBLIC;

CREATE TABLE bronze.receipt (
    topic text NOT NULL,
    partition_id integer NOT NULL CHECK (partition_id >= 0),
    broker_offset bigint NOT NULL CHECK (broker_offset >= 0),
    source_key bytea,
    source_value bytea,
    event_id uuid,
    family_id uuid,
    family_sequence bigint,
    schema_version integer,
    fact_type text,
    source_occurred_at timestamptz,
    ingested_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    rejection text CHECK (rejection IN ('UNSUPPORTED_SCHEMA', 'INVALID_ENVELOPE')),
    PRIMARY KEY (topic, partition_id, broker_offset)
);

-- The history retains every delivery. A family can only be considered contiguous
-- when each source sequence identifies exactly one stable fact and vice versa.
CREATE VIEW bronze.family_watermark AS
SELECT family_id, count(DISTINCT event_id) AS fact_count, max(family_sequence) AS last_sequence,
       min(family_sequence) = 1
       AND count(DISTINCT event_id) = max(family_sequence)
       AND count(DISTINCT family_sequence) = max(family_sequence)
       AND count(DISTINCT (event_id, source_value)) = count(DISTINCT event_id)
       AND NOT EXISTS (
           SELECT 1 FROM bronze.receipt other
           JOIN bronze.receipt own ON own.event_id = other.event_id
           WHERE own.family_id = receipt.family_id AND other.family_id <> own.family_id
       ) AS contiguous
FROM bronze.receipt
WHERE rejection IS NULL
GROUP BY family_id;

CREATE VIEW bronze.partition_watermark AS
SELECT topic, partition_id, min(broker_offset) AS first_offset, max(broker_offset) AS last_offset,
       count(*) AS receipt_count, count(*) FILTER (WHERE rejection IS NOT NULL) AS rejected_count,
       count(*) = max(broker_offset) - min(broker_offset) + 1 AS contiguous_range
FROM bronze.receipt
GROUP BY topic, partition_id;
