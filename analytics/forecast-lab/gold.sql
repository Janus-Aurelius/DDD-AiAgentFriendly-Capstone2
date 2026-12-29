CREATE SCHEMA gold;

CREATE TABLE gold.training (
    version text PRIMARY KEY,
    artifact jsonb NOT NULL
);

CREATE TABLE gold.forecast (
    version text PRIMARY KEY,
    training_version text NOT NULL REFERENCES gold.training(version),
    family_id uuid NOT NULL,
    sku_id uuid NOT NULL,
    artifact jsonb NOT NULL
);

-- Call only after independently authorizing this family/SKU scope.
-- The artifact contract is versioned independently of the training implementation.
CREATE FUNCTION gold.read_forecast(requested_family uuid, requested_sku uuid, requested_version text)
RETURNS jsonb
LANGUAGE sql STABLE SECURITY INVOKER
AS $$
    SELECT artifact
    FROM gold.forecast
    WHERE family_id = requested_family AND sku_id = requested_sku AND version = requested_version
$$;

REVOKE ALL ON FUNCTION gold.read_forecast(uuid, uuid, text) FROM PUBLIC;
