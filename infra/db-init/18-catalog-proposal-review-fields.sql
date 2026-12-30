ALTER TABLE catalog.proposal_review
    ADD COLUMN IF NOT EXISTS prior_fields JSONB CHECK (jsonb_typeof(prior_fields) = 'object');
