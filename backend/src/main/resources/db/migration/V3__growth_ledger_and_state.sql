-- LifeIndex V3: Authoritative per-user index state lock row and append-only growth_event ledger

CREATE TABLE user_index_state (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    current_price NUMERIC(12, 2) NOT NULL DEFAULT 100.00,
    last_sequence BIGINT NOT NULL DEFAULT 0,
    all_time_high NUMERIC(12, 2),
    all_time_low NUMERIC(12, 2),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO user_index_state (user_id, current_price, last_sequence)
SELECT id, initial_index, 0
FROM users
WHERE NOT EXISTS (
    SELECT 1 FROM user_index_state s WHERE s.user_id = users.id
);

CREATE TABLE growth_event (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    sequence_number BIGINT NOT NULL,
    event_type VARCHAR(30) NOT NULL,
    source_id UUID NOT NULL,
    idempotency_key VARCHAR(120) NOT NULL,
    effective_date DATE NOT NULL,
    applied_at TIMESTAMP NOT NULL,
    scoring_version VARCHAR(20) NOT NULL,
    progress_assessment INTEGER,
    rest_or_context BOOLEAN NOT NULL DEFAULT FALSE,
    ambiguous_or_insufficient BOOLEAN NOT NULL DEFAULT FALSE,
    goals_total INTEGER,
    goals_completed INTEGER,
    baseline NUMERIC(8, 4),
    progress_component NUMERIC(8, 4),
    baseline_component NUMERIC(8, 4),
    goal_component NUMERIC(8, 4),
    milestone_component NUMERIC(8, 4),
    applied_percent NUMERIC(8, 4) NOT NULL,
    old_price NUMERIC(12, 2) NOT NULL,
    price_delta NUMERIC(12, 2) NOT NULL,
    new_price NUMERIC(12, 2) NOT NULL,
    extraction_json TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_growth_event_user_seq UNIQUE (user_id, sequence_number),
    CONSTRAINT uk_growth_event_user_idempotency UNIQUE (user_id, idempotency_key)
);

CREATE INDEX idx_growth_event_user_seq ON growth_event(user_id, sequence_number);
CREATE INDEX idx_growth_event_user_date ON growth_event(user_id, effective_date, sequence_number);
