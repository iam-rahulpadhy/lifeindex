-- LifeIndex V6: Milestone lifecycle, penalty opt-in policy, and ledger locking

ALTER TABLE users ADD COLUMN milestone_penalty_opt_in BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE milestones ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE milestones ADD COLUMN completed_at TIMESTAMP;
ALTER TABLE milestones ADD COLUMN excuse_note VARCHAR(300);
ALTER TABLE milestones ADD COLUMN excused_at TIMESTAMP;
ALTER TABLE milestones ADD COLUMN cancelled_at TIMESTAMP;
ALTER TABLE milestones ADD COLUMN due_at_utc TIMESTAMP;
ALTER TABLE milestones ADD COLUMN settled_at TIMESTAMP;
ALTER TABLE milestones ADD COLUMN applied_event_id UUID;
ALTER TABLE milestones ADD COLUMN applied_percent NUMERIC(8, 4);

ALTER TABLE milestones ADD CONSTRAINT fk_milestones_applied_event
    FOREIGN KEY (applied_event_id) REFERENCES growth_event(id);

UPDATE milestones
SET status = 'COMPLETED',
    completed_at = created_at
WHERE is_completed = TRUE
  AND completed_at IS NULL;

CREATE INDEX idx_milestones_due_unsettled ON milestones(status, due_at_utc);
