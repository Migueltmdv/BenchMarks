-- Permisos "recurso:acción", roles, jerarquía de roles y permisos de cada rol. Es el
-- primer script (users.sql necesita los roles) y el único que se carga en producción.
-- Crea la tabla demo_seed, que usan todos los scripts para ejecutarse una sola vez por
-- base de datos aunque spring.sql.init.mode=always: cada bloque inserta su clave y
-- termina si ya existía. Para cambiar unos datos ya sembrados se añade una clave nueva
-- (auth-v2, auth-v3...). Los bloques DO se separan con ^^^ porque contienen ';'.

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

    -- El id "recurso:acción" es la autoridad de Spring Security que comprueban los
    -- @PreAuthorize. Un USER crea y edita sus propios bancos, valoraciones y fotos;
    -- un ADMIN puede además modificar o borrar los de cualquiera y gestionar usuarios.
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

    -- ADMIN recibe solo los permisos extra: los de USER los hereda por la jerarquía.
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

-- Permisos de listas, favoritos y «me gusta», asignados a USER (ADMIN los hereda).
-- Los permisos update/delete de bancos, valoraciones, fotos y usuarios siguen siendo
-- solo de ADMIN porque dan acceso a los recursos de cualquiera; el propietario edita
-- los suyos sin ellos. Va en un bloque con clave propia ('auth-v3') para que también
-- se aplique a las bases de datos que ya tenían 'auth-v2'.

DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('auth-v3') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    INSERT INTO permissions(id, resource, action) VALUES
    ('lists:read', 'lists', 'read'),
    ('lists:create', 'lists', 'create'),
    ('lists:update', 'lists', 'update'),
    ('lists:delete', 'lists', 'delete'),
    ('lists:save', 'lists', 'save'),
    ('favorites:read', 'favorites', 'read'),
    ('favorites:create', 'favorites', 'create'),
    ('favorites:delete', 'favorites', 'delete'),
    ('likes:read', 'likes', 'read'),
    ('likes:create', 'likes', 'create'),
    ('likes:delete', 'likes', 'delete')
    ON CONFLICT DO NOTHING;

    INSERT INTO roles(rolename) VALUES ('ADMIN'), ('USER') ON CONFLICT DO NOTHING;
    INSERT INTO role_hierarchy(role, includes) VALUES ('ADMIN', 'USER') ON CONFLICT DO NOTHING;

    INSERT INTO role_permissions(role, permission) VALUES
    ('USER', 'lists:read'),
    ('USER', 'lists:create'),
    ('USER', 'lists:update'),
    ('USER', 'lists:delete'),
    ('USER', 'lists:save'),
    ('USER', 'favorites:read'),
    ('USER', 'favorites:create'),
    ('USER', 'favorites:delete'),
    ('USER', 'likes:read'),
    ('USER', 'likes:create'),
    ('USER', 'likes:delete')
    ON CONFLICT DO NOTHING;
END;
$$^^^
