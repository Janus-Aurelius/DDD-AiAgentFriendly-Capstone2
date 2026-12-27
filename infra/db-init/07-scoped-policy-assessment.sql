CREATE TABLE IF NOT EXISTS compliance.scoped_policy_assessment (
    id UUID PRIMARY KEY,
    subject_kind TEXT NOT NULL CHECK (subject_kind IN ('REVISION', 'RELEASE')),
    family_id UUID NOT NULL,
    subject_id UUID NOT NULL,
    category_id UUID NOT NULL,
    content_version BIGINT NOT NULL CHECK (content_version >= 0),
    sku_id UUID,
    sku_version BIGINT CHECK (sku_version >= 0),
    CHECK ((sku_id IS NULL) = (sku_version IS NULL)),
    market TEXT NOT NULL,
    channel TEXT NOT NULL,
    outcome TEXT NOT NULL CHECK (outcome IN ('PASS', 'BLOCKED', 'UNAVAILABLE')),
    rules JSONB NOT NULL,
    assessed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
