-- Seed default SuperAdmin account (change password immediately after first login in production)
-- Email:    superadmin@local.dev
-- Username: superadmin
-- Password: SuperAdmin@123
INSERT INTO users (
    id,
    created_at,
    updated_at,
    name,
    username,
    email,
    password_hash,
    settings,
    role_id
)
SELECT
    gen_random_uuid(),
    NOW(),
    NOW(),
    'Super Admin',
    'superadmin',
    'superadmin@local.dev',
    '$2a$10$n/CRGW8VN6KgQbkJabdxKOPDxT/dgMebtosgPIJRbYFcb9N2wW4re',
    '{}'::jsonb,
    r.id
FROM roles r
WHERE r.name = 'SUPER_ADMIN'
  AND NOT EXISTS (
      SELECT 1 FROM users u WHERE u.email = 'superadmin@local.dev' OR u.username = 'superadmin'
  );
