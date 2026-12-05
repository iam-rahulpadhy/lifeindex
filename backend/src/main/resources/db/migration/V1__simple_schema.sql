CREATE TABLE users (
    id uuid PRIMARY KEY,
    username varchar(40) NOT NULL UNIQUE,
    email varchar(254) NOT NULL UNIQUE,
    password_hash text NOT NULL,
    display_name varchar(80) NOT NULL,
    bio varchar(500) NOT NULL DEFAULT '',
    quotation varchar(300) NOT NULL DEFAULT '',
    capture_button_name varchar(40) NOT NULL DEFAULT 'Quick Action',
    custom_disciplines varchar(1000) NOT NULL DEFAULT '',
    timezone varchar(80) NOT NULL DEFAULT 'UTC',
    ai_analysis_opt_in boolean NOT NULL DEFAULT false,
    avatar bytea,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE checkins (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    local_date date NOT NULL,
    timezone varchar(80) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'PLAN_DRAFT' CHECK (status IN ('PLAN_DRAFT','PLAN_COMMITTED','EVALUATED')),
    goals text NOT NULL DEFAULT '[]',
    journal_text text NOT NULL DEFAULT '',
    rest_or_context boolean NOT NULL DEFAULT false,
    context_note text NOT NULL DEFAULT '',
    tags text NOT NULL DEFAULT '',
    revision bigint NOT NULL DEFAULT 0,
    plan_committed_at timestamptz,
    journal_updated_at timestamptz,
    submitted_at timestamptz,
    UNIQUE (user_id, local_date)
);
CREATE TABLE growth_events (
    id uuid PRIMARY KEY REFERENCES checkins(id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    sequence_number bigint NOT NULL,
    effective_date date NOT NULL,
    applied_at timestamptz NOT NULL DEFAULT now(),
    progress_assessment integer NOT NULL CHECK (progress_assessment BETWEEN -2 AND 2),
    rest_or_context boolean NOT NULL,
    ambiguous_or_insufficient boolean NOT NULL,
    goals_total integer NOT NULL,
    goals_completed integer NOT NULL,
    baseline numeric(8,4) NOT NULL,
    progress_component numeric(8,4) NOT NULL,
    baseline_component numeric(8,4) NOT NULL,
    goal_component numeric(8,4) NOT NULL,
    applied_percent numeric(8,4) NOT NULL,
    old_price numeric(20,2) NOT NULL,
    new_price numeric(20,2) NOT NULL,
    price_delta numeric(20,2) NOT NULL,
    summary_points text NOT NULL,
    evidence_explanation text NOT NULL,
    provider text NOT NULL,
    UNIQUE (user_id, sequence_number)
);
CREATE TABLE milestones (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title varchar(200) NOT NULL,
    target_date date NOT NULL,
    is_completed boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX milestones_user ON milestones(user_id);
