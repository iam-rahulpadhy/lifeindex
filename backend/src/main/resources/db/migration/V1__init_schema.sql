-- LifeIndex V1 baseline schema (PostgreSQL + H2 PostgreSQL-mode compatible)

CREATE TABLE users (
    id UUID PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    email VARCHAR(255) UNIQUE,
    display_name VARCHAR(100),
    password_hash VARCHAR(255) NOT NULL,
    bio VARCHAR(255),
    quotation VARCHAR(255),
    capture_button_name VARCHAR(50),
    custom_disciplines TEXT,
    avatar BYTEA,
    avatar_content_type VARCHAR(50),
    role VARCHAR(20) NOT NULL,
    initial_index NUMERIC(10, 2) NOT NULL DEFAULT 100.00,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE daily_ledger (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    entry_date DATE NOT NULL,
    closing_price NUMERIC(10, 2) NOT NULL,
    percentage_change NUMERIC(8, 4),
    summary_text TEXT,
    completed_disciplines TEXT,
    tags TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_daily_ledger_user_date UNIQUE (user_id, entry_date)
);

CREATE INDEX idx_daily_ledger_user_date ON daily_ledger(user_id, entry_date);

CREATE TABLE milestones (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(100) NOT NULL,
    target_date DATE NOT NULL,
    is_completed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_milestones_user_target_date ON milestones(user_id, target_date);

CREATE TABLE password_reset_tokens (
    id UUID PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    user_id UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    expires_at TIMESTAMP NOT NULL,
    used_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
