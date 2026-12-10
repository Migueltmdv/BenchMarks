-- ============================================================
-- PROPIETARIOS DE LOS DATOS DE EJEMPLO.
-- Cada banco tiene un propietario (quien lo dio de alta): solo él o un ADMIN
-- pueden editarlo o borrarlo. Los 20 bancos de ejemplo se reparten entre
-- varios usuarios de prueba ('user' es dueño de los bancos 8 y 16, 'admin'
-- de los 4, 12 y 20). Cada foto de ejemplo pasa a ser del autor de la
-- valoración que la usa. Se ejecuta el último: necesita usuarios, bancos,
-- fotos y valoraciones. Solo rellena lo que aún no tiene propietario.
-- ============================================================

DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('owners') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    WITH owners(n, user_id) AS (
        VALUES (0, 'user'), (1, 'alba.souto'), (2, 'xoel.varela'), (3, 'iria.pazos'),
               (4, 'admin'), (5, 'bruno.lago'), (6, 'noa.rei'), (7, 'martin.vidal')
    )
    UPDATE benches b SET owner_id = o.user_id
    FROM owners o
    WHERE b.owner_id IS NULL
      AND b.bench_id BETWEEN 1 AND 20
      AND o.n = b.bench_id % 8
      AND EXISTS (SELECT 1 FROM users u WHERE u.user_id = o.user_id);

    UPDATE photos p SET uploader_id = v.reviewer_id
    FROM valoraciones v
    WHERE p.uploader_id IS NULL
      AND v.photo_id = p.photo_id;
END;
$$^^^
