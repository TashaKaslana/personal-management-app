CREATE TABLE feedbacks
(
    id            UUID        NOT NULL,
    user_id       UUID        NOT NULL,
    feedback_type VARCHAR(32) NOT NULL,
    content       TEXT        NOT NULL,
    device_info   TEXT,
    status        VARCHAR(24) NOT NULL DEFAULT 'OPEN',
    admin_note    TEXT,
    created_at    TIMESTAMPTZ NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_feedbacks PRIMARY KEY (id),
    CONSTRAINT fk_feedbacks_users FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT chk_feedbacks_type CHECK (feedback_type IN ('BUG_REPORT', 'FEATURE_REQUEST', 'UI_SUGGESTION', 'OTHER')),
    CONSTRAINT chk_feedbacks_status CHECK (status IN ('OPEN', 'IN_REVIEW', 'RESOLVED', 'CLOSED'))
);

CREATE INDEX idx_feedbacks_user_id_created_at ON feedbacks (user_id, created_at DESC);
CREATE INDEX idx_feedbacks_status_created_at ON feedbacks (status, created_at DESC);
CREATE INDEX idx_feedbacks_type_created_at ON feedbacks (feedback_type, created_at DESC);
