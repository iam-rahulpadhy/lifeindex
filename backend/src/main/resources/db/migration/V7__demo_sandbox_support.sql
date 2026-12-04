-- LifeIndex V7: Isolated per-session public demo sandbox support

ALTER TABLE users ADD COLUMN is_demo BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_users_demo_created ON users(is_demo, created_at);
