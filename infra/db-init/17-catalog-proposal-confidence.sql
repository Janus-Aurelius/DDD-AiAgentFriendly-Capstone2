ALTER TABLE catalog.proposal_submission
    ADD COLUMN IF NOT EXISTS confidence NUMERIC CHECK (confidence >= 0 AND confidence <= 1);
