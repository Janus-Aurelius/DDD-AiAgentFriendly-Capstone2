-- A Catalog SKU can be authored before ERP supplies a commercial observation.
-- Preserve any existing price and currency values.
ALTER TABLE catalog.product_variant
    ALTER COLUMN price DROP NOT NULL,
    ALTER COLUMN currency DROP NOT NULL,
    ALTER COLUMN currency DROP DEFAULT;
