-- ============================================================
-- VALORACIONES DE EJEMPLO (tabla 'valoraciones').
-- (Las claves 'authors*' de demo_seed conservan el nombre antiguo del fichero.)
-- Cada fila referencia un usuario (reviewer_id), un banco (bench_id)
-- y una foto (photo_id), todos existentes en los scripts anteriores.
-- 'mark' debe estar entre 0 y 10; 'date' es la fecha de la reseña.
-- ============================================================

DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('authors-v2') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    -- Retira solo las reseñas que siguen coincidiendo con los ejemplos anteriores.
    IF EXISTS (SELECT 1 FROM demo_seed WHERE script = 'authors') THEN
        DELETE FROM valoraciones v
        USING (VALUES
    (1, 'user', 1, '2026-06-01 10:00:00', 5, 'Great bench to relax!', 1),
    (2, 'admin', 2, '2026-06-02 15:30:00', 4, 'Nice view, a bit cold.', 2),
    (3, 'user', 3, '2026-06-03 09:15:00', 9, 'Excellent for sunsets.', 3),
    (4, 'admin', 4, '2026-06-04 11:45:00', 6, 'Confortable but crowded.', 4),
    (5, 'user', 5, '2026-06-05 16:20:00', 10, 'Best bench in town.', 5),
    (6, 'admin', 6, '2026-06-06 12:10:00', 3, 'Needs maintenance.', 6),
    (7, 'user', 7, '2026-06-07 08:50:00', 7, 'Good for reading.', 7),
    (8, 'admin', 8, '2026-06-08 17:30:00', 5, 'Decent location.', 8),
    (9, 'user', 9, '2026-06-09 10:30:00', 8, 'Very scenic.', 9),
    (10, 'admin', 10, '2026-06-10 14:00:00', 6, 'Shady in summer.', 10),
    (11, 'user', 11, '2026-06-11 09:00:00', 7, 'Quiet area.', 11),
    (12, 'admin', 12, '2026-06-12 13:15:00', 4, 'A bit windy.', 12),
    (13, 'user', 13, '2026-06-13 15:45:00', 9, 'Perfect after work.', 13),
    (14, 'admin', 14, '2026-06-14 11:00:00', 6, 'Nice park nearby.', 14),
    (15, 'user', 15, '2026-06-15 16:30:00', 8, 'Great view of the bridge.', 15),
    (16, 'admin', 16, '2026-06-16 10:15:00', 2, 'Too much noise.', 16),
    (17, 'user', 17, '2026-06-17 09:20:00', 7, 'Good for a break.', 17),
    (18, 'admin', 18, '2026-06-18 12:45:00', 8, 'Well located.', 18),
    (19, 'user', 19, '2026-06-19 14:30:00', 9, 'Clean and comfy.', 19),
    (20, 'admin', 20, '2026-06-20 16:00:00', 5, 'Average bench.', 20)
        ) AS old(review_id, reviewer_id, bench_id, date, mark, note, photo_id)
        WHERE (v.review_id, v.reviewer_id, v.bench_id, v.date, v.mark, v.note, v.photo_id)
            = (old.review_id, old.reviewer_id, old.bench_id, old.date::date, old.mark, old.note, old.photo_id);
    END IF;

    WITH reviewers AS (
        SELECT *
        FROM unnest(ARRAY[
            'alba.souto', 'xoel.varela', 'iria.pazos', 'bruno.lago',
            'noa.rei', 'martin.vidal', 'sabela.freire', 'breixo.costa',
            'luna.romero', 'mateo.ruiz', 'mar.serra', 'pau.soler',
            'ane.ortiz', 'leire.martin', 'ines.martin', 'hugo.navarro'
        ]) WITH ORDINALITY AS r(user_id, position)
    ),
    comments(id, mark, note) AS (
        VALUES
            (0, 9, 'Muy cómodo para hacer una pausa larga. Volvería.'),
            (1, 7, 'Hay sitio para sentarse con la mochila al lado.'),
            (2, 4, 'A mediodía da el sol de lleno y el asiento se calienta mucho.'),
            (3, 8, 'Estaba limpio y el respaldo se agradece después de caminar.'),
            (4, 6, 'Buena parada si vas de paso, aunque se oye bastante tráfico.'),
            (5, 10, 'Me quedé hasta que se puso el sol. Fue mi parada favorita del día.'),
            (6, 3, 'El asiento estaba mojado bastante rato después de llover.'),
            (7, 8, 'Boa sombra pola tarde. Parei aquí a ler un anaco.'),
            (8, 5, 'El asiento es algo bajo. Cuesta levantarse con la mochila puesta.'),
            (9, 9, 'É doado chegar polo paseo e hai sitio para dúas persoas de sobra.'),
            (10, 7, 'Por la mañana lo encontré libre y pude desayunar aquí.'),
            (11, 2, 'Una tabla se mueve al sentarse. Le vendría bien una reparación.'),
            (12, 9, 'Buen sitio para descansar. Se puede dejar la bici a la vista.'),
            (13, 6, 'Cómodo para una parada breve, aunque el respaldo queda muy recto.'),
            (14, 8, 'Desde aquí se ve bien el paseo sin estar en medio del paso.'),
            (15, 5, 'Hay que llegar pronto si quieres encontrarlo libre el fin de semana.'),
            (16, 10, 'O mellor da volta. Silencio, bo asento e sitio para ler.'),
            (17, 7, 'Fácil de encontrar y con el suelo firme alrededor.'),
            (18, 8, 'Parei a merendar. O asento estaba limpo e seco.'),
            (19, 4, 'En días de viento cuesta quedarse más de unos minutos.'),
            (20, 6, 'Se agradece el descanso, aunque el asiento es estrecho.'),
            (21, 9, 'Por la tarde tiene muy buena luz para hacer fotos.'),
            (22, 7, 'Cómodo y bien situado para quedar antes de dar una vuelta.'),
            (23, 8, 'Está nun treito tranquilo do paseo. Quedei un bo anaco.')
    ),
    visits AS (
        SELECT r.user_id, b.bench_id, c.mark, c.note,
               DATE '2026-07-01' + (r.position * 3 + visit.number * 5)::integer AS date,
               row_number() OVER (PARTITION BY b.bench_id ORDER BY visit.number, r.position) AS visit_order
        FROM reviewers r
        JOIN users u USING (user_id)
        CROSS JOIN LATERAL generate_series(1, 5 + r.position % 7) AS visit(number)
        JOIN benches b ON b.bench_id = 1 + (r.position * 3 + visit.number * 7) % 20
        JOIN comments c ON c.id = (r.position * 11 + visit.number * 5) % 24
    )
    INSERT INTO valoraciones(reviewer_id, bench_id, date, mark, note, photo_id)
    SELECT v.user_id, v.bench_id, v.date, v.mark, v.note, p.photo_id
    FROM visits v
    LEFT JOIN photos p ON v.visit_order = 1 AND p.photo_id = v.bench_id
        AND NOT EXISTS (SELECT 1 FROM valoraciones existing WHERE existing.photo_id = p.photo_id)
    ORDER BY v.date, v.user_id;
END;
$$^^^
