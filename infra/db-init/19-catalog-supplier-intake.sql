CREATE TABLE IF NOT EXISTS catalog.supplier_submission (
    id UUID PRIMARY KEY,
    supplier_id UUID NOT NULL,
    submission_key UUID NOT NULL,
    external_code TEXT NOT NULL CHECK (char_length(external_code) BETWEEN 1 AND 128),
    category_id UUID NOT NULL,
    schema_version BIGINT NOT NULL CHECK (schema_version > 0),
    evidence_id UUID,
    corrects_id UUID REFERENCES catalog.supplier_submission(id),
    actor_issuer TEXT NOT NULL,
    actor_subject TEXT NOT NULL,
    raw_payload TEXT NOT NULL CHECK (octet_length(raw_payload) <= 65536),
    normalized_attributes JSONB,
    quarantine_reason TEXT CHECK (quarantine_reason IN ('EVIDENCE', 'MALFORMED', 'SCHEMA')),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (supplier_id, submission_key),
    CHECK ((normalized_attributes IS NULL) <> (quarantine_reason IS NULL)),
    CHECK (normalized_attributes IS NULL OR jsonb_typeof(normalized_attributes) = 'object')
);

ALTER TABLE catalog.supplier_submission ADD COLUMN IF NOT EXISTS mapping_evidence JSONB
    CHECK (mapping_evidence IS NULL OR
           (normalized_attributes IS NOT NULL AND jsonb_typeof(mapping_evidence) = 'object'));

ALTER TABLE pim_security.command_failure DROP CONSTRAINT IF EXISTS command_failure_operation_check;
ALTER TABLE pim_security.command_failure ADD CONSTRAINT command_failure_operation_check CHECK (operation IN
    ('DRAFT_CREATE', 'DRAFT_EDIT', 'PROPOSAL_SUBMIT', 'PROPOSAL_REVIEW', 'RELEASE_PUBLISH',
     'HOLD_PLACE', 'HOLD_CLEAR', 'SCHEMA_PUBLISH', 'SUPPLIER_STAGE'));
