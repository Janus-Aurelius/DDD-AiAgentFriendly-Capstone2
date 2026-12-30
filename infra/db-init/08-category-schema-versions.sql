CREATE TABLE IF NOT EXISTS taxonomy.category_schema_version (
    category_id UUID NOT NULL REFERENCES taxonomy.category_node(id),
    version BIGINT NOT NULL CHECK (version > 0),
    definitions JSONB NOT NULL CHECK (jsonb_typeof(definitions) = 'object'),
    published_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (category_id, version)
);
