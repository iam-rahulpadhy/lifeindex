-- LifeIndex V5: Durable PostgreSQL evaluation job queue

CREATE TABLE evaluation_job (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    checkin_id UUID NOT NULL REFERENCES daily_checkins(id) ON DELETE CASCADE,
    local_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 5,
    available_at TIMESTAMP NOT NULL,
    lease_until TIMESTAMP,
    claim_token UUID,
    claim_generation BIGINT NOT NULL DEFAULT 0,
    error_code VARCHAR(40),
    error_message VARCHAR(300),
    growth_event_id UUID REFERENCES growth_event(id),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    CONSTRAINT uk_evaluation_job_checkin UNIQUE (checkin_id),
    CONSTRAINT uk_evaluation_job_user_date UNIQUE (user_id, local_date)
);

CREATE INDEX idx_evaluation_job_runnable ON evaluation_job(status, available_at, lease_until);
CREATE INDEX idx_evaluation_job_user_created ON evaluation_job(user_id, created_at DESC);
