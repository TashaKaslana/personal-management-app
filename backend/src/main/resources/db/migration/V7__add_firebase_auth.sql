ALTER TABLE users
    ALTER COLUMN password_hash DROP NOT NULL;

ALTER TABLE users
    ALTER COLUMN avatar_url TYPE TEXT;

ALTER TABLE users
    ADD COLUMN firebase_uid VARCHAR(128);

CREATE UNIQUE INDEX ux_users_firebase_uid
    ON users (firebase_uid)
    WHERE firebase_uid IS NOT NULL;
