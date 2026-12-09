-- ============================================================
-- USUARIOS DE PRUEBA
-- Contraseña: 1234 para todas las cuentas de prueba.
-- El prefijo {noop} indica al DelegatingPasswordEncoder que no hay hash:
-- es válido solo para datos de ejemplo. En producción se usaría {bcrypt}.
-- ============================================================

DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('users-v2') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    -- user_id es la PK (String) y el nombre de usuario del login.
    WITH profiles(user_id, name, last_name, nickname, birthday, location) AS (
        VALUES
            ('user', 'Regular', 'User', 'user', DATE '1995-01-01', 'Santiago'),
            ('admin', 'Admin', 'User', 'admin', DATE '1990-01-01', 'A Coruna'),
            ('alba.souto', 'Alba', 'Souto', 'Alba no Paseo', DATE '1998-02-14', 'Santiago de Compostela'),
            ('xoel.varela', 'Xoel', 'Varela', 'Xoel do Mar', DATE '1994-06-07', 'A Coruña'),
            ('iria.pazos', 'Iria', 'Pazos', 'Iria ao Sol', DATE '1999-11-03', 'Vigo'),
            ('bruno.lago', 'Bruno', 'Lago', 'Bruno a Pé', DATE '1991-04-22', 'Pontevedra'),
            ('noa.rei', 'Noa', 'Rei', 'Noa Le', DATE '2001-08-16', 'Lugo'),
            ('martin.vidal', 'Martín', 'Vidal', 'Martín en Bici', DATE '1993-09-10', 'Ourense'),
            ('sabela.freire', 'Sabela', 'Freire', 'Sabela sen Présa', DATE '1997-12-01', 'Ferrol'),
            ('breixo.costa', 'Breixo', 'Costa', 'Breixo da Ría', DATE '1996-05-25', 'Cangas'),
            ('luna.romero', 'Luna', 'Romero', 'Luna de Tarde', DATE '2000-03-19', 'Madrid'),
            ('mateo.ruiz', 'Mateo', 'Ruiz', 'Mateo con Mapa', DATE '1992-07-12', 'Sevilla'),
            ('mar.serra', 'Mar', 'Serra', 'Mar al Carrer', DATE '1998-10-04', 'València'),
            ('pau.soler', 'Pau', 'Soler', 'Pau al Parc', DATE '1995-01-29', 'Barcelona'),
            ('ane.ortiz', 'Ane', 'Ortiz', 'Ane Ibiltari', DATE '1999-06-18', 'Bilbao'),
            ('leire.martin', 'Leire', 'Martín', 'Leire con Cámara', DATE '1996-08-09', 'Donostia'),
            ('ines.martin', 'Inés', 'Martín', 'Inés al Aire', DATE '1997-03-06', 'Salamanca'),
            ('hugo.navarro', 'Hugo', 'Navarro', 'Hugo de Ruta', DATE '1994-10-21', 'Zaragoza')
    ),
    created AS (
        INSERT INTO users(user_id, name, last_name, nickname, birthday, location, password)
        SELECT user_id, name, last_name, nickname, birthday, location, '{noop}1234'
        FROM profiles
        ON CONFLICT DO NOTHING
        RETURNING user_id
    )
    INSERT INTO user_roles(user_id, role)
    SELECT user_id, CASE WHEN user_id = 'admin' THEN 'ADMIN' ELSE 'USER' END
    FROM created
    ON CONFLICT DO NOTHING;
END;
$$^^^
