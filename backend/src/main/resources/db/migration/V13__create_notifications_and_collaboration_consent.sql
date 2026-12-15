-- 1. Extend note_collaborators with invitation consent lifecycle
ALTER TABLE note_collaborators
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACCEPTED'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    ADD COLUMN invited_by UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN invited_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD COLUMN responded_at TIMESTAMPTZ;

CREATE INDEX idx_note_collaborators_user_status
    ON note_collaborators (user_id, status);

-- 2. Multi-device FCM token registry
CREATE TABLE user_fcm_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token TEXT NOT NULL UNIQUE,
    device_id VARCHAR(128),
    platform VARCHAR(16) NOT NULL DEFAULT 'ANDROID'
        CHECK (platform IN ('ANDROID', 'IOS', 'WEB')),
    device_name VARCHAR(120),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_user_fcm_tokens_user_active
    ON user_fcm_tokens (user_id)
    WHERE active = TRUE;

-- 3. Persistent notification center
CREATE TABLE notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    actor_id UUID REFERENCES users(id) ON DELETE SET NULL,
    type VARCHAR(48) NOT NULL,
    category VARCHAR(24) NOT NULL
        CHECK (category IN ('COLLABORATION', 'FEEDBACK', 'REMINDER', 'SYSTEM')),
    title VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    reference_type VARCHAR(32),
    reference_id UUID,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    action_status VARCHAR(16)
        CHECK (action_status IS NULL OR action_status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED')),
    read_at TIMESTAMPTZ,
    push_status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (push_status IN ('PENDING', 'SENT', 'PARTIAL', 'SKIPPED', 'FAILED')),
    push_sent_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_notifications_recipient_created
    ON notifications (recipient_id, created_at DESC);

CREATE INDEX idx_notifications_recipient_unread
    ON notifications (recipient_id)
    WHERE read_at IS NULL;

CREATE INDEX idx_notifications_reference
    ON notifications (reference_type, reference_id, recipient_id);
