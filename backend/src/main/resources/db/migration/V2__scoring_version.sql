-- Preserve the scoring rule that produced each historical index movement.
ALTER TABLE growth_events ADD COLUMN scoring_version text NOT NULL DEFAULT 'simple-v1';
