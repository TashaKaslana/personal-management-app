ALTER TABLE notes
    ALTER COLUMN background_color TYPE TEXT;

CREATE TABLE media_assets
(
    id          UUID                        NOT NULL,
    owner_id    UUID                        NOT NULL,
    note_id     UUID,
    scope       VARCHAR(24)                 NOT NULL,
    object_key  TEXT                        NOT NULL,
    mime_type   VARCHAR(128)                NOT NULL,
    size_bytes  BIGINT                      NOT NULL,
    status      VARCHAR(16)                 NOT NULL,
    etag        VARCHAR(128),
    created_at  TIMESTAMPTZ                 NOT NULL,
    updated_at  TIMESTAMPTZ                 NOT NULL,
    deleted_at  TIMESTAMPTZ,
    CONSTRAINT pk_media_assets PRIMARY KEY (id),
    CONSTRAINT fk_media_assets_users FOREIGN KEY (owner_id) REFERENCES users (id),
    CONSTRAINT fk_media_assets_notes FOREIGN KEY (note_id) REFERENCES notes (id) ON DELETE SET NULL,
    CONSTRAINT uq_media_assets_object_key UNIQUE (object_key),
    CONSTRAINT chk_media_assets_scope CHECK (scope IN ('AVATAR', 'NOTE_IMAGE', 'NOTE_THEME', 'NOTE_AUDIO')),
    CONSTRAINT chk_media_assets_status CHECK (status IN ('PENDING', 'READY', 'DELETED'))
);

CREATE INDEX idx_media_assets_owner_id ON media_assets (owner_id);
CREATE INDEX idx_media_assets_note_id ON media_assets (note_id);
CREATE INDEX idx_media_assets_status_created_at ON media_assets (status, created_at);
