-- REC-ANL-002 synthetic PostgreSQL assessment. Requires psql.
-- One family and SKU. Arrival offsets and times are fixture metadata, not a consumer checkpoint.
\set ON_ERROR_STOP on
\timing on
BEGIN;
CREATE TEMP TABLE deliveries (
    broker_offset integer PRIMARY KEY,
    event_id text NOT NULL,
    family_sequence integer NOT NULL,
    fact text NOT NULL CHECK (fact IN ('RELEASE', 'HOLD', 'CLEAR')),
    occurred_at timestamptz NOT NULL,
    ingested_at timestamptz NOT NULL
);
INSERT INTO deliveries VALUES
    (0, 'release-1', 1, 'RELEASE', '2026-01-01 08:00Z', '2026-01-01 08:01Z'),
    (1, 'hold-1',    2, 'HOLD',    '2026-01-01 09:00Z', '2026-01-01 09:01Z'),
    (2, 'hold-1',    2, 'HOLD',    '2026-01-01 09:00Z', '2026-01-01 09:02Z'),
    (3, 'release-2', 4, 'RELEASE', '2026-01-01 10:30Z', '2026-01-01 10:31Z'),
    (4, 'clear-1',   3, 'CLEAR',   '2026-01-01 10:00Z', '2026-01-01 11:00Z');
CREATE TEMP TABLE supply_observation (
    effective_at timestamptz PRIMARY KEY, recorded_at timestamptz NOT NULL, sellable_units integer NOT NULL
);
INSERT INTO supply_observation VALUES
    ('2026-01-01 08:00Z','2026-01-01 08:00Z',900),
    ('2026-01-01 09:30Z','2026-01-01 10:20Z',350);

CREATE TEMP TABLE checkpoints (id integer PRIMARY KEY, cutoff timestamptz NOT NULL);
INSERT INTO checkpoints VALUES
    (1,'2026-01-01 08:30Z'), (2,'2026-01-01 10:10Z'),
    (3,'2026-01-01 10:45Z'), (4,'2026-01-01 11:05Z');

-- Independently curated fixed extract for the fixture; refreshed at each cutoff.
CREATE TEMP TABLE fixed_extract (id integer PRIMARY KEY, eligibility text, sellable_units integer, receipt_count bigint);
INSERT INTO fixed_extract VALUES
    (1,'ELIGIBLE',900,1), (2,'WITHHELD',900,2),
    (3,'UNKNOWN',350,3), (4,'ELIGIBLE',350,4);

CREATE TEMP VIEW replay_projection AS
SELECT c.id, CASE
    WHEN state.receipt_count = 0 OR state.receipt_count <> state.highest_sequence
        OR state.receipt_count <> state.sequence_count OR state.conflicting_id
        THEN 'UNKNOWN'
    WHEN state.hold_sequence > state.clear_sequence THEN 'WITHHELD'
    WHEN state.latest_release IS NULL OR state.clear_sequence > state.latest_release THEN 'UNKNOWN'
    ELSE 'ELIGIBLE'
END AS eligibility, supply.sellable_units, state.receipt_count
FROM checkpoints c
CROSS JOIN LATERAL (
    SELECT count(DISTINCT d.event_id) AS receipt_count,
        count(DISTINCT d.family_sequence) AS sequence_count,
        max(d.family_sequence) AS highest_sequence,
        count(DISTINCT (d.event_id, d.family_sequence, d.fact, d.occurred_at)) > count(DISTINCT d.event_id) AS conflicting_id,
        coalesce(max(d.family_sequence) FILTER (WHERE d.fact = 'HOLD'), 0) AS hold_sequence,
        coalesce(max(d.family_sequence) FILTER (WHERE d.fact = 'CLEAR'), 0) AS clear_sequence,
        max(d.family_sequence) FILTER (WHERE d.fact = 'RELEASE') AS latest_release
    FROM deliveries d WHERE d.ingested_at <= c.cutoff AND d.occurred_at <= c.cutoff
) state
LEFT JOIN LATERAL (
    SELECT sellable_units FROM supply_observation
    WHERE effective_at <= c.cutoff AND recorded_at <= c.cutoff
    ORDER BY effective_at DESC LIMIT 1
) supply ON true;

DO $$
BEGIN
    IF EXISTS (
        (SELECT * FROM fixed_extract EXCEPT SELECT * FROM replay_projection)
        UNION ALL
        (SELECT * FROM replay_projection EXCEPT SELECT * FROM fixed_extract)
    ) THEN
        RAISE EXCEPTION 'Fixed extract and replay differ';
    END IF;
END $$;
SELECT * FROM fixed_extract ORDER BY id;
SELECT * FROM replay_projection ORDER BY id;

-- Pause the analytical path after the late clearance, then replay it and inject a
-- conflicting duplicate. Earlier cutoffs stay unchanged as knowledge arrives later.
DELETE FROM deliveries WHERE broker_offset = 4;
DO $$
BEGIN
    IF (SELECT eligibility FROM replay_projection WHERE id = 4) <> 'UNKNOWN' THEN
        RAISE EXCEPTION 'Missing clearance must leave the sequence incomplete';
    END IF;
END $$;
INSERT INTO deliveries VALUES
    (4, 'clear-1', 3, 'CLEAR','2026-01-01 10:00Z','2026-01-01 11:00Z');
DO $$
BEGIN
    IF EXISTS (SELECT * FROM fixed_extract EXCEPT SELECT * FROM replay_projection) THEN
        RAISE EXCEPTION 'Late receipt did not reconcile';
    END IF;
END $$;
INSERT INTO deliveries VALUES
    (5, 'clear-1', 3, 'HOLD','2026-01-01 10:00Z','2026-01-01 11:02Z');
DO $$
BEGIN
    IF (SELECT eligibility FROM replay_projection WHERE id = 4) <> 'UNKNOWN'
        OR (SELECT eligibility FROM replay_projection WHERE id = 3) <> 'UNKNOWN' THEN
        RAISE EXCEPTION 'Conflicting duplicate must withhold eligibility';
    END IF;
END $$;
ROLLBACK;
