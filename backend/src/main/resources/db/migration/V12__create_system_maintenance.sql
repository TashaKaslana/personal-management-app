-- Single-row table storing global maintenance mode state
CREATE TABLE system_maintenance
(
    id               SMALLINT                    NOT NULL,
    enabled          BOOLEAN                     NOT NULL DEFAULT FALSE,
    message          TEXT,
    estimated_end_at TIMESTAMP(6) WITH TIME ZONE,
    updated_at       TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_by       UUID,
    CONSTRAINT pk_system_maintenance PRIMARY KEY (id),
    CONSTRAINT chk_system_maintenance_singleton CHECK (id = 1)
);

INSERT INTO system_maintenance (id, enabled, message, updated_at)
VALUES (1, FALSE, 'System is currently under maintenance. Please try again later.', NOW())
ON CONFLICT (id) DO NOTHING;
