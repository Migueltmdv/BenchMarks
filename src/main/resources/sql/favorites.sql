-- Favoritos y «me gusta» de los perfiles de ejemplo: cada banco favorito recibe también
-- un «me gusta», y el contador benches.likes se incrementa solo con los que se insertan
-- de verdad (ON CONFLICT ... RETURNING), para no contar dos veces los que ya existían.
DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('favorites') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    WITH examples(user_id, bench_ids) AS (
        VALUES
            ('alba.souto', ARRAY[3, 6, 9, 11, 15, 17, 20]),
            ('xoel.varela', ARRAY[2, 3, 6, 9, 13, 15, 17, 18]),
            ('iria.pazos', ARRAY[3, 6, 8, 9, 13, 15, 17, 18, 19]),
            ('bruno.lago', ARRAY[1, 3, 6, 11, 15, 20]),
            ('noa.rei', ARRAY[3, 6, 11, 14, 17]),
            ('martin.vidal', ARRAY[5, 6, 7, 9, 11, 12, 15, 19, 20]),
            ('sabela.freire', ARRAY[3, 6, 9, 11, 15, 17]),
            ('breixo.costa', ARRAY[3, 8, 9, 13, 15, 17, 18]),
            ('luna.romero', ARRAY[1, 4, 10, 11, 14, 16, 20]),
            ('mateo.ruiz', ARRAY[4, 5, 8, 10, 12, 14]),
            ('mar.serra', ARRAY[2, 5, 8, 10, 12, 13, 17, 18]),
            ('pau.soler', ARRAY[2, 5, 7, 12, 13, 18]),
            ('ane.ortiz', ARRAY[3, 9, 11, 13, 15, 17]),
            ('leire.martin', ARRAY[3, 6, 9, 13, 15, 17, 18]),
            ('ines.martin', ARRAY[1, 6, 11, 14, 16, 19, 20]),
            ('hugo.navarro', ARRAY[5, 7, 11, 12, 13, 19, 20])
    ),
    favorites AS (
        SELECT e.user_id, b.bench_id
        FROM examples e
        JOIN users u USING (user_id)
        JOIN benches b ON b.bench_id = ANY (e.bench_ids)
    ),
    added_favorites AS (
        INSERT INTO user_favorite_benches(user_id, bench_id)
        SELECT user_id, bench_id FROM favorites
        ON CONFLICT DO NOTHING
    ),
    added_likes AS (
        INSERT INTO bench_likes(user_id, bench_id)
        SELECT user_id, bench_id FROM favorites
        ON CONFLICT (bench_id, user_id) DO NOTHING
        RETURNING bench_id
    ),
    like_counts AS (
        SELECT bench_id, count(*) AS added
        FROM added_likes
        GROUP BY bench_id
    )
    UPDATE benches b
    SET likes = COALESCE(b.likes, 0) + c.added
    FROM like_counts c
    WHERE b.bench_id = c.bench_id;
END;
$$^^^
