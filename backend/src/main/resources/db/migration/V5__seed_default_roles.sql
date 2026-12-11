-- Seed default application roles matching UserRoleEnum (OWNER, ADMIN, USER)
INSERT INTO roles (id, created_at, updated_at, name, description)
VALUES
    (gen_random_uuid(), NOW(), NOW(), 'OWNER', 'System owner with full access'),
    (gen_random_uuid(), NOW(), NOW(), 'ADMIN', 'Administrator with elevated privileges'),
    (gen_random_uuid(), NOW(), NOW(), 'USER', 'Default standard user role')
ON CONFLICT (name) DO NOTHING;
