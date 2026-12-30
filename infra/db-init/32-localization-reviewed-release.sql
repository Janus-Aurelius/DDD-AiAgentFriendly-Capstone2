CREATE TABLE IF NOT EXISTS localization.reviewed_item (
    id UUID PRIMARY KEY,
    family_id UUID NOT NULL,
    sku_id UUID NOT NULL,
    base_release_id UUID NOT NULL,
    base_release_version BIGINT NOT NULL,
    market TEXT NOT NULL,
    channel TEXT NOT NULL,
    locale TEXT NOT NULL,
    rule_version BIGINT NOT NULL,
    UNIQUE (sku_id, base_release_id, locale)
);

CREATE TABLE IF NOT EXISTS localization.reviewed_revision (
    item_id UUID NOT NULL REFERENCES localization.reviewed_item(id),
    version BIGINT NOT NULL CHECK (version > 0),
    state TEXT NOT NULL CHECK (state IN ('DRAFT','REVIEWED','PUBLISHED')),
    description TEXT NOT NULL,
    length_mm NUMERIC NOT NULL CHECK (length_mm > 0),
    evidence UUID NOT NULL,
    actor_issuer TEXT NOT NULL,
    actor_subject TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (item_id, version)
);

CREATE TABLE IF NOT EXISTS localization.reviewed_outbox (
    event_id UUID PRIMARY KEY,
    item_id UUID NOT NULL,
    version BIGINT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (item_id, version),
    FOREIGN KEY (item_id, version) REFERENCES localization.reviewed_revision(item_id, version)
);

CREATE TABLE IF NOT EXISTS localization.reviewed_delivery (
    consumer_id TEXT NOT NULL,
    event_id UUID NOT NULL REFERENCES localization.reviewed_outbox(event_id),
    received_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (consumer_id, event_id)
);

CREATE TABLE IF NOT EXISTS localization.reviewed_consumer_projection (
    consumer_id TEXT NOT NULL,
    item_id UUID NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (consumer_id, item_id),
    FOREIGN KEY (item_id, version) REFERENCES localization.reviewed_revision(item_id, version)
);
