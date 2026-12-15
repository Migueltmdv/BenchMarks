DO $$
DECLARE
    catalog_size CONSTANT integer := 200;
    demo_owner users.user_id%TYPE;
    existing_total integer;
    candidate record;
    inserted_photo_id photos.photo_id%TYPE;
BEGIN
    INSERT INTO demo_seed(script) VALUES ('bench-catalog-200-v1') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RAISE NOTICE 'El catálogo de demostración ya está cargado.';
        RETURN;
    END IF;

    SELECT user_id INTO STRICT demo_owner FROM users WHERE user_id = 'admin';

    IF (SELECT count(DISTINCT md5(decode(jpeg, 'base64'))) FROM bench_seed_images) <> catalog_size
        OR (SELECT count(*) FROM bench_seed_images) <> catalog_size THEN
        RAISE EXCEPTION 'Se requieren % fotos distintas para el catálogo.', catalog_size;
    END IF;

    -- Conserva los ID, las relaciones y las fotos de banco que ya eran únicas.
    LOCK TABLE benches IN SHARE ROW EXCLUSIVE MODE;
    SELECT count(*) INTO existing_total FROM benches;
    IF existing_total > catalog_size THEN
        RAISE EXCEPTION 'Ya hay % bancos. El catálogo de demostración no borra bancos.', existing_total;
    END IF;

    FOR candidate IN
        WITH current_photos AS (
            SELECT b.bench_id, CASE WHEN octet_length(p.image_data) > 0 THEN md5(p.image_data) END AS digest
            FROM benches b
            LEFT JOIN photos p USING (photo_id)
        ),
        duplicates_and_missing AS (
            SELECT bench_id, digest, count(*) OVER (PARTITION BY digest) AS copies
            FROM current_photos
        ),
        replacements AS (
            SELECT b.bench_id, b.type AS bench_type,
                   row_number() OVER (PARTITION BY b.type ORDER BY b.bench_id) AS material_slot
            FROM duplicates_and_missing d JOIN benches b USING (bench_id)
            WHERE d.digest IS NULL OR d.copies > 1
        ),
        usable_images AS (
            SELECT image_number, resolution, bench_type, image_bytes,
                   row_number() OVER (PARTITION BY bench_type ORDER BY image_number) AS material_slot
            FROM (
                SELECT image_number, resolution, bench_type, decode(jpeg, 'base64') AS image_bytes
                FROM bench_seed_images
            ) assets
            WHERE NOT EXISTS (
                SELECT 1 FROM duplicates_and_missing WHERE copies = 1 AND digest = md5(assets.image_bytes)
            )
        ),
        matches AS (
            SELECT r.bench_id, i.image_number, i.resolution, i.bench_type, i.image_bytes
            FROM replacements r JOIN usable_images i USING (bench_type, material_slot)
        ),
        unmatched_benches AS (
            SELECT r.bench_id, row_number() OVER (ORDER BY r.bench_id) AS slot
            FROM replacements r
            WHERE NOT EXISTS (SELECT 1 FROM matches m WHERE m.bench_id = r.bench_id)
        ),
        unused_images AS (
            SELECT i.resolution, i.bench_type, i.image_bytes, row_number() OVER (ORDER BY i.image_number) AS slot
            FROM usable_images i
            WHERE NOT EXISTS (SELECT 1 FROM matches m WHERE m.image_number = i.image_number)
        )
        SELECT bench_id, resolution, bench_type, image_bytes, NULL::bigint AS new_number FROM matches
        UNION ALL
        SELECT b.bench_id, i.resolution, i.bench_type, i.image_bytes, i.slot - totals.unmatched - 1
        FROM unused_images i
        LEFT JOIN unmatched_benches b USING (slot)
        CROSS JOIN (SELECT count(*) AS unmatched FROM unmatched_benches) totals
        WHERE i.slot <= totals.unmatched + catalog_size - existing_total
        ORDER BY bench_id NULLS LAST, new_number
    LOOP
        INSERT INTO photos (resolution, size, content_type, image_data, uploader_id)
        VALUES (candidate.resolution, octet_length(candidate.image_bytes), 'image/jpeg',
                candidate.image_bytes, demo_owner)
        RETURNING photo_id INTO inserted_photo_id;

        IF candidate.bench_id IS NULL THEN
            -- Nuevas coordenadas de demostración en distintos paseos urbanos de Galicia.
            INSERT INTO benches (cords, type, likes, photo_id, owner_id)
            SELECT concat_ws(',', latitude + (placement.number / 10) * 0.0009,
                                  longitude + (placement.number / 10) * 0.0007),
                   candidate.bench_type, 0, inserted_photo_id, demo_owner
            FROM (VALUES (candidate.new_number)) AS placement(number)
            JOIN (VALUES
                (0, 42.8759, -8.5480), (1, 43.3694, -8.4110), (2, 43.0162, -7.5599),
                (3, 42.3441, -7.8721), (4, 42.4439, -8.6568), (5, 42.2304, -8.7310),
                (6, 43.4792, -8.2358), (7, 42.6002, -8.7646), (8, 42.7863, -8.8905),
                (9, 43.5364, -7.0433)
            ) AS area(number, latitude, longitude) ON area.number = placement.number % 10;
        ELSE
            UPDATE benches SET photo_id = inserted_photo_id WHERE bench_id = candidate.bench_id;
        END IF;
    END LOOP;

    IF (SELECT count(*) FROM benches) <> catalog_size OR
       (SELECT count(DISTINCT md5(p.image_data)) FROM benches b JOIN photos p USING (photo_id)) <> catalog_size THEN
        RAISE EXCEPTION 'El catálogo debe tener % bancos con fotos distintas.', catalog_size;
    END IF;

    -- Solo los perfiles recién creados reciben roles, valoraciones y listas de ejemplo.
    CREATE TEMP TABLE bench_seed_profiles ON COMMIT DROP AS
    WITH profiles(position, user_id, name, last_name, nickname, location) AS (
        VALUES
            (1, 'uxia.casal', 'Uxía', 'Casal', 'Uxía no Xardín', 'Santiago de Compostela'),
            (2, 'nuno.mendez', 'Nuno', 'Méndez', 'Nuno a Pé', 'A Coruña'),
            (3, 'lara.novo', 'Lara', 'Novo', 'Lara co Libro', 'Lugo'),
            (4, 'bia.vazquez', 'Bia', 'Vázquez', 'Bia pola Beira', 'Ourense'),
            (5, 'roi.pereira', 'Roi', 'Pereira', 'Roi no Paseo', 'Pontevedra'),
            (6, 'eva.torres', 'Eva', 'Torres', 'Eva en Ruta', 'Vigo'),
            (7, 'miguel.rivas', 'Miguel', 'Rivas', 'Miguel da Ría', 'Ferrol'),
            (8, 'catuxa.silva', 'Catuxa', 'Silva', 'Catuxa sen Présa', 'Vilagarcía de Arousa'),
            (9, 'lara.fernandez', 'Lara', 'Fernández', 'Lara ao Sol', 'Noia'),
            (10, 'gabriel.nieto', 'Gabriel', 'Nieto', 'Gabriel cos Prismáticos', 'Ribadeo'),
            (11, 'olalla.duran', 'Olalla', 'Durán', 'Olalla en Bici', 'Betanzos'),
            (12, 'teo.iglesias', 'Teo', 'Iglesias', 'Teo de Mañá', 'Redondela'),
            (13, 'helena.acuna', 'Helena', 'Acuña', 'Helena co Caderno', 'Cambados'),
            (14, 'brais.lopez', 'Brais', 'López', 'Brais con Cámara', 'Cangas'),
            (15, 'clara.rego', 'Clara', 'Rego', 'Clara a Ler', 'Monforte de Lemos'),
            (16, 'ismael.blanco', 'Ismael', 'Blanco', 'Ismael de Tarde', 'Verín')
    ),
    created AS (
        INSERT INTO users(user_id, name, last_name, nickname, birthday, location, password)
        SELECT user_id, name, last_name, nickname, DATE '1990-01-01' + position * 263, location, '{noop}1234'
        FROM profiles
        ON CONFLICT (user_id) DO NOTHING
        RETURNING user_id
    )
    SELECT p.position, c.user_id FROM created c JOIN profiles p USING (user_id);

    INSERT INTO user_roles(user_id, role)
    SELECT user_id, 'USER' FROM bench_seed_profiles;

    CREATE TEMP TABLE bench_seed_visits ON COMMIT DROP AS
    WITH numbered_benches AS (
        SELECT bench_id, created_at, row_number() OVER (ORDER BY bench_id) - 1 AS position FROM benches
    ),
    comments(number, mark, note) AS (
        VALUES
            (0, 8, 'Buen respaldo y espacio para dejar la mochila al lado.'),
            (1, 6, 'Me senté un rato al volver. Se oye el paso de coches a ratos.'),
            (2, 9, 'Atopámolo libre pola mañá e quedamos alí a almorzar.'),
            (3, 4, 'El asiento seguía húmedo cuando pasé después de la lluvia.'),
            (4, 10, 'Me quedé leyendo hasta que se fue la luz. Volveré con otro libro.'),
            (5, 7, 'Hay sitio para dejar la bici cerca sin interrumpir el paso.'),
            (6, 5, 'Para un descanso corto sirve. El asiento me queda un poco bajo.'),
            (7, 8, 'Hai espazo para dúas persoas e o asento estaba limpo.'),
            (8, 3, 'Le vendría bien una revisión, el asiento se movía al apoyarme.'),
            (9, 9, 'Parada tranquila para hablar y recuperar el aliento.'),
            (10, 7, 'O respaldo agradécese despois de camiñar tanto.'),
            (11, 6, 'Mi sitio para hacer una pausa breve. Con viento cuesta quedarse.'),
            (12, 8, 'Llegué a media tarde y pude sentarme con sitio de sobra.'),
            (13, 5, 'El asiento es estrecho, aunque agradecí encontrarlo de camino.'),
            (14, 9, 'Bo sitio para merendar e deixar os recados a un lado.'),
            (15, 7, 'Se llega fácilmente y deja espacio alrededor para pasar.')
    )
    SELECT p.user_id, b.bench_id, v.visit, c.mark, c.note,
           GREATEST(b.created_at::date, CURRENT_DATE - (p.position * 3 + v.visit * 2)) AS date
    FROM bench_seed_profiles p
    CROSS JOIN generate_series(0, 14) AS v(visit)
    JOIN numbered_benches b ON b.position = ((p.position - 1) * 15 + v.visit) * 37 % catalog_size
    JOIN comments c ON c.number = (p.position + v.visit * 5) % 16;

    INSERT INTO valoraciones(reviewer_id, bench_id, date, mark, note)
    SELECT user_id, bench_id, date, mark, note FROM bench_seed_visits;

    WITH ratings AS (
        SELECT v.bench_id, count(*) AS review_count, avg(v.mark) AS average_mark
        FROM valoraciones v
        JOIN (SELECT DISTINCT bench_id FROM bench_seed_visits) changed USING (bench_id)
        GROUP BY v.bench_id
    )
    UPDATE benches b SET average_mark = r.average_mark, review_count = r.review_count
    FROM ratings r WHERE b.bench_id = r.bench_id;

    WITH list_names(position, public_name, private_name) AS (
        VALUES
            (0, 'Paradas para recomendar', 'Bancos a los que volver'),
            (1, 'Paseos con buenas paradas', 'Para otra vuelta'),
            (2, 'Soségate un rato', 'Pausas pendientes'),
            (3, 'Os meus bancos preferidos', 'Para o próximo paseo'),
            (4, 'Descansos que valen la pena', 'Ideas para el fin de semana'),
            (5, 'Boas paradas da semana', 'Para volver sen présa'),
            (6, 'Pausas entre paseos', 'Para levar un libro'),
            (7, 'Paradas con tiempo', 'Para repetir con calma')
    ),
    created AS (
        INSERT INTO bench_lists(owner_id, name, is_public)
        SELECT p.user_id, list.name, list.is_public
        FROM bench_seed_profiles p
        JOIN list_names n ON n.position = (p.position - 1) % 8
        CROSS JOIN LATERAL (VALUES (n.public_name, TRUE), (n.private_name, FALSE)) AS list(name, is_public)
        RETURNING id, owner_id, is_public
    ),
    ranked_visits AS (
        SELECT user_id, bench_id, row_number() OVER (PARTITION BY user_id ORDER BY mark DESC, visit) AS rank
        FROM bench_seed_visits
    )
    INSERT INTO bench_list_items(list_id, bench_id)
    SELECT c.id, v.bench_id
    FROM created c JOIN ranked_visits v ON v.user_id = c.owner_id
    WHERE (c.is_public AND v.rank <= 5)
       OR (NOT c.is_public AND v.rank BETWEEN 6 AND 9);
END;
$$;
