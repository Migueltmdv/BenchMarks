-- Listas de ejemplo (una pública y una privada por perfil) con sus bancos, y las
-- listas públicas que otros perfiles han guardado. Una lista solo se crea si su
-- propietario no tiene ya otra con el mismo nombre.
DO $$
DECLARE
    old_list_ids bigint[];
BEGIN
    INSERT INTO demo_seed(script) VALUES ('bench-lists-v2') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    -- Las cuatro listas de la primera versión ('bench-lists') eran de 'user' y 'admin';
    -- se sustituyen por las de los perfiles de ejemplo.
    IF EXISTS (SELECT 1 FROM demo_seed WHERE script = 'bench-lists') THEN
        SELECT array_agg(id) INTO old_list_ids
        FROM bench_lists
        WHERE (owner_id, name, is_public) IN (
            ('user', 'Bancos para ver o solpor', TRUE),
            ('user', 'Recunchos tranquilos', FALSE),
            ('admin', 'Paradas para pasear', TRUE),
            ('admin', 'Bancos por visitar', FALSE)
        );

        DELETE FROM bench_list_saves WHERE list_id = ANY (old_list_ids);
        DELETE FROM bench_list_items WHERE list_id = ANY (old_list_ids);
        DELETE FROM bench_lists WHERE id = ANY (old_list_ids);
    END IF;

    WITH examples(owner_id, name, is_public, bench_ids) AS (
        VALUES
            ('alba.souto', 'Bancos para ver o solpor', TRUE, ARRAY[3, 6, 15, 17]),
            ('alba.souto', 'Ideas para o domingo', FALSE, ARRAY[9, 11, 20]),
            ('xoel.varela', 'Paradas polos paseos do norte', TRUE, ARRAY[3, 9, 15, 17]),
            ('xoel.varela', 'Onde sentar se vai vento', FALSE, ARRAY[3, 6, 9]),
            ('iria.pazos', 'Paseos con cámara', TRUE, ARRAY[3, 6, 13, 15, 17]),
            ('iria.pazos', 'Bancos por fotografar', FALSE, ARRAY[2, 7, 18]),
            ('bruno.lago', 'Paradas para merendar', TRUE, ARRAY[1, 6, 11, 15]),
            ('bruno.lago', 'Voltas curtas', FALSE, ARRAY[3, 6]),
            ('noa.rei', 'Recunchos para ler', TRUE, ARRAY[3, 6, 11, 14, 17]),
            ('noa.rei', 'Para probar con bo tempo', FALSE, ARRAY[2, 5, 12]),
            ('martin.vidal', 'Descansos en bici', TRUE, ARRAY[6, 7, 11, 15, 19, 20]),
            ('martin.vidal', 'Próximas saídas', FALSE, ARRAY[8, 12, 16]),
            ('sabela.freire', 'Paseos sen présa', TRUE, ARRAY[3, 6, 15]),
            ('sabela.freire', 'Para ir coa familia', FALSE, ARRAY[6, 9, 11, 20]),
            ('breixo.costa', 'Paradas preto da auga', TRUE, ARRAY[3, 9, 15, 17, 18]),
            ('breixo.costa', 'As miñas voltas da tarde', FALSE, ARRAY[3, 15]),
            ('luna.romero', 'Pausas entre recados', TRUE, ARRAY[1, 11, 16, 20]),
            ('luna.romero', 'Sitios para llevar un libro', FALSE, ARRAY[1, 4, 14]),
            ('mateo.ruiz', 'Bancos para el calor', TRUE, ARRAY[4, 5, 10, 14]),
            ('mateo.ruiz', 'Pendientes del próximo viaje', FALSE, ARRAY[8, 12, 19]),
            ('mar.serra', 'Parades prop de la mar', TRUE, ARRAY[5, 8, 12, 13, 18]),
            ('mar.serra', 'Una volta curta', FALSE, ARRAY[5, 8, 12]),
            ('pau.soler', 'Matins de passeig', TRUE, ARRAY[2, 5, 13, 18]),
            ('pau.soler', 'Per al pròxim cap de setmana', FALSE, ARRAY[2, 7, 13]),
            ('ane.ortiz', 'Pausas con vistas', TRUE, ARRAY[3, 9, 15, 17]),
            ('ane.ortiz', 'Paradas para días de lluvia', FALSE, ARRAY[9, 11, 17]),
            ('leire.martin', 'Fotos con luz de tarde', TRUE, ARRAY[3, 9, 13, 17, 18]),
            ('leire.martin', 'Quiero volver con la cámara', FALSE, ARRAY[3, 9, 15]),
            ('ines.martin', 'Bancos para leer al sol', TRUE, ARRAY[1, 11, 14, 19]),
            ('ines.martin', 'Paradas de camino a casa', FALSE, ARRAY[11, 16, 20]),
            ('hugo.navarro', 'Paradas para estirar las piernas', TRUE, ARRAY[7, 11, 12, 19, 20]),
            ('hugo.navarro', 'Rutas por preparar', FALSE, ARRAY[5, 7, 13])
    ),
    saves(user_id, owner_id, name) AS (
        VALUES
            ('alba.souto', 'iria.pazos', 'Paseos con cámara'),
            ('alba.souto', 'noa.rei', 'Recunchos para ler'),
            ('ane.ortiz', 'xoel.varela', 'Paradas polos paseos do norte'),
            ('ane.ortiz', 'leire.martin', 'Fotos con luz de tarde'),
            ('breixo.costa', 'xoel.varela', 'Paradas polos paseos do norte'),
            ('breixo.costa', 'sabela.freire', 'Paseos sen présa'),
            ('bruno.lago', 'martin.vidal', 'Descansos en bici'),
            ('hugo.navarro', 'martin.vidal', 'Descansos en bici'),
            ('hugo.navarro', 'luna.romero', 'Pausas entre recados'),
            ('ines.martin', 'luna.romero', 'Pausas entre recados'),
            ('iria.pazos', 'alba.souto', 'Bancos para ver o solpor'),
            ('iria.pazos', 'breixo.costa', 'Paradas preto da auga'),
            ('iria.pazos', 'mar.serra', 'Parades prop de la mar'),
            ('iria.pazos', 'leire.martin', 'Fotos con luz de tarde'),
            ('leire.martin', 'alba.souto', 'Bancos para ver o solpor'),
            ('leire.martin', 'ane.ortiz', 'Pausas con vistas'),
            ('luna.romero', 'noa.rei', 'Recunchos para ler'),
            ('luna.romero', 'mateo.ruiz', 'Bancos para el calor'),
            ('luna.romero', 'ines.martin', 'Bancos para leer al sol'),
            ('mar.serra', 'iria.pazos', 'Paseos con cámara'),
            ('mar.serra', 'mateo.ruiz', 'Bancos para el calor'),
            ('mar.serra', 'pau.soler', 'Matins de passeig'),
            ('martin.vidal', 'hugo.navarro', 'Paradas para estirar las piernas'),
            ('mateo.ruiz', 'pau.soler', 'Matins de passeig'),
            ('mateo.ruiz', 'hugo.navarro', 'Paradas para estirar las piernas'),
            ('noa.rei', 'bruno.lago', 'Paradas para merendar'),
            ('noa.rei', 'sabela.freire', 'Paseos sen présa'),
            ('noa.rei', 'ines.martin', 'Bancos para leer al sol'),
            ('pau.soler', 'mar.serra', 'Parades prop de la mar'),
            ('sabela.freire', 'bruno.lago', 'Paradas para merendar'),
            ('sabela.freire', 'noa.rei', 'Recunchos para ler'),
            ('xoel.varela', 'alba.souto', 'Bancos para ver o solpor'),
            ('xoel.varela', 'breixo.costa', 'Paradas preto da auga'),
            ('xoel.varela', 'ane.ortiz', 'Pausas con vistas')
    ),
    created AS (
        INSERT INTO bench_lists(owner_id, name, is_public)
        SELECT e.owner_id, e.name, e.is_public
        FROM examples e
        JOIN users u ON u.user_id = e.owner_id
        WHERE NOT EXISTS (
            SELECT 1 FROM bench_lists l WHERE l.owner_id = e.owner_id AND l.name = e.name
        )
        RETURNING id, owner_id, name, is_public
    ),
    items AS (
        INSERT INTO bench_list_items(list_id, bench_id)
        SELECT c.id, b.bench_id
        FROM created c
        JOIN examples e USING (owner_id, name)
        JOIN benches b ON b.bench_id = ANY (e.bench_ids)
    )
    INSERT INTO bench_list_saves(user_id, list_id)
    SELECT u.user_id, c.id
    FROM saves s
    JOIN users u ON u.user_id = s.user_id
    JOIN created c ON c.owner_id = s.owner_id AND c.name = s.name
    WHERE c.is_public AND u.user_id <> c.owner_id;
END;
$$^^^

-- Colaboradores: algunos perfiles pueden añadir y quitar bancos en listas de otros.
DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('bench-list-members-v1') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    WITH members(owner_id, name, user_id) AS (
        VALUES
            ('alba.souto', 'Ideas para o domingo', 'xoel.varela'),
            ('alba.souto', 'Ideas para o domingo', 'iria.pazos'),
            ('xoel.varela', 'Paradas polos paseos do norte', 'breixo.costa'),
            ('noa.rei', 'Para probar con bo tempo', 'alba.souto')
    )
    INSERT INTO bench_list_members(list_id, user_id)
    SELECT l.id, u.user_id
    FROM members m
    JOIN bench_lists l ON l.owner_id = m.owner_id AND l.name = m.name
    JOIN users u ON u.user_id = m.user_id
    WHERE u.user_id <> l.owner_id
      AND NOT EXISTS (SELECT 1 FROM bench_list_members x WHERE x.list_id = l.id AND x.user_id = u.user_id);
END;
$$^^^
