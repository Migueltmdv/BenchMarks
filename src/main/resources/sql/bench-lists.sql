DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('bench-lists') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    WITH examples(owner_id, name, is_public, bench_ids, saved_by) AS (
        VALUES
            ('user', 'Bancos para ver o solpor', TRUE, ARRAY[1, 4, 17], 'admin'),
            ('user', 'Recunchos tranquilos', FALSE, ARRAY[3, 8, 15], NULL),
            ('admin', 'Paradas para pasear', TRUE, ARRAY[2, 6, 12], 'user'),
            ('admin', 'Bancos por visitar', FALSE, ARRAY[5, 10, 19], NULL)
    ),
    created AS (
        INSERT INTO bench_lists(owner_id, name, is_public)
        SELECT e.owner_id, e.name, e.is_public
        FROM examples e
        JOIN users u ON u.user_id = e.owner_id
        WHERE NOT EXISTS (
            SELECT 1 FROM bench_lists l WHERE l.owner_id = e.owner_id AND l.name = e.name
        )
        RETURNING id, owner_id, name
    ),
    items AS (
        INSERT INTO bench_list_items(list_id, bench_id)
        SELECT c.id, b.bench_id
        FROM created c
        JOIN examples e USING (owner_id, name)
        JOIN benches b ON b.bench_id = ANY (e.bench_ids)
    )
    INSERT INTO bench_list_saves(list_id, user_id)
    SELECT c.id, u.user_id
    FROM created c
    JOIN examples e USING (owner_id, name)
    JOIN users u ON u.user_id = e.saved_by;
END;
$$^^^
