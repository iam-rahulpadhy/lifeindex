-- LifeIndex V4: Informed user opt-in for external AI journal analysis

ALTER TABLE users ADD COLUMN ai_analysis_opt_in BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN ai_opt_in_at TIMESTAMP;
