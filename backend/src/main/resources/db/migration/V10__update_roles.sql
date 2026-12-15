-- Replace OWNER role with SUPER_ADMIN and add MODERATION role
-- Matches UserRoleEnum: SUPER_ADMIN, ADMIN, MODERATION, USER

UPDATE roles
SET name        = 'SUPER_ADMIN',
    description = 'Super administrator with full system access',
    updated_at  = NOW()
WHERE name = 'OWNER'
  AND NOT EXISTS (SELECT 1 FROM roles WHERE name = 'SUPER_ADMIN');

INSERT INTO roles (id, created_at, updated_at, name, description)
VALUES
    (gen_random_uuid(), NOW(), NOW(), 'SUPER_ADMIN', 'Super administrator with full system access'),
    (gen_random_uuid(), NOW(), NOW(), 'ADMIN', 'Administrator with elevated privileges'),
    (gen_random_uuid(), NOW(), NOW(), 'MODERATION', 'Moderator with content and feedback review privileges'),
    (gen_random_uuid(), NOW(), NOW(), 'USER', 'Default standard user role')
ON CONFLICT (name) DO NOTHING;

-- Safety cleanup if both OWNER and SUPER_ADMIN existed
UPDATE users
SET role_id = (SELECT id FROM roles WHERE name = 'SUPER_ADMIN')
WHERE role_id = (SELECT id FROM roles WHERE name = 'OWNER');

DELETE FROM roles WHERE name = 'OWNER';
