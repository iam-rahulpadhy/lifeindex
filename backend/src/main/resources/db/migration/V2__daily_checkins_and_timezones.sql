-- LifeIndex V2: Per-user timezone and daily commitments/journal workflow

ALTER TABLE users
    ADD COLUMN timezone VARCHAR(64) NOT NULL DEFAULT 'UTC';

CREATE TABLE daily_checkins (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    local_date DATE NOT NULL,
    status VARCHAR(30) NOT NULL,
    plan_committed_at TIMESTAMP,
    journal_text TEXT,
    rest_or_context BOOLEAN NOT NULL DEFAULT FALSE,
    context_note VARCHAR(500),
    tags VARCHAR(500),
    journal_updated_at TIMESTAMP,
    submitted_at TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_daily_checkins_user_date UNIQUE (user_id, local_date)
);

CREATE INDEX idx_daily_checkins_user_date ON daily_checkins(user_id, local_date);

CREATE TABLE daily_goals (
    id UUID PRIMARY KEY,
    checkin_id UUID NOT NULL REFERENCES daily_checkins(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    description VARCHAR(200) NOT NULL,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_daily_goals_checkin_pos ON daily_goals(checkin_id, position);
