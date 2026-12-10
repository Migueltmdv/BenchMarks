-- ============================================================
-- AUTORIZACIÓN: permisos, roles, jerarquía y permisos por rol.
-- Se ejecuta el primero porque users.sql necesita que existan los roles.
-- ============================================================

CREATE TABLE IF NOT EXISTS demo_seed (script TEXT PRIMARY KEY)^^^

DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('auth-v2') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    -- Retira los permisos 'books:*' de la plantilla original si quedaron de una
    -- versión anterior de la base de datos.
    DELETE FROM role_permissions WHERE permission LIKE 'books:%';
    DELETE FROM permissions WHERE resource = 'books';

    -- Permisos granulares. El id tiene el formato "recurso:acción" y es el que
    -- AuthenticationService convierte en autoridad de Spring Security.
    -- Describen lo que permite cada rol: un USER crea y edita sus propios
    -- bancos, valoraciones y fotos; un ADMIN puede además modificar o borrar
    -- los de cualquiera y gestionar usuarios.
    INSERT INTO permissions(id, resource, action) VALUES
    ('users:read', 'users', 'read'),
    ('users:create', 'users', 'create'),
    ('users:update', 'users', 'update'),
    ('users:delete', 'users', 'delete'),
    ('benches:read', 'benches', 'read'),
    ('benches:create', 'benches', 'create'),
    ('benches:update', 'benches', 'update'),
    ('benches:delete', 'benches', 'delete'),
    ('reviews:read', 'reviews', 'read'),
    ('reviews:create', 'reviews', 'create'),
    ('reviews:update', 'reviews', 'update'),
    ('reviews:delete', 'reviews', 'delete'),
    ('photos:read', 'photos', 'read'),
    ('photos:create', 'photos', 'create'),
    ('photos:delete', 'photos', 'delete')
    ON CONFLICT DO NOTHING;

    -- Roles disponibles. El nombre se usa como autoridad "ROLE_<nombre>".
    INSERT INTO roles(rolename) VALUES
    ('ADMIN'),
    ('USER')
    ON CONFLICT DO NOTHING;

    -- Jerarquía: ADMIN hereda todos los permisos de USER.
    INSERT INTO role_hierarchy(role, includes) VALUES
    ('ADMIN', 'USER')
    ON CONFLICT DO NOTHING;

    -- Permisos asignados a cada rol (ADMIN hereda además los de USER).
    INSERT INTO role_permissions(role, permission) VALUES
    ('USER', 'users:read'),
    ('USER', 'benches:read'),
    ('USER', 'benches:create'),
    ('USER', 'reviews:read'),
    ('USER', 'reviews:create'),
    ('USER', 'photos:read'),
    ('USER', 'photos:create'),
    ('ADMIN', 'users:create'),
    ('ADMIN', 'users:update'),
    ('ADMIN', 'users:delete'),
    ('ADMIN', 'benches:update'),
    ('ADMIN', 'benches:delete'),
    ('ADMIN', 'reviews:update'),
    ('ADMIN', 'reviews:delete'),
    ('ADMIN', 'photos:delete')
    ON CONFLICT DO NOTHING;
END;
$$^^^
