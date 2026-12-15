-- Metadatos de 20 fotos de ejemplo, sin bytes: image_data queda a NULL y el cliente
-- web muestra las imágenes estáticas /img/imgN.jpg. Va antes que reviews.sql, que
-- asocia cada foto a una valoración. Como los ids se insertan a mano, al final se
-- avanza la secuencia para que los POST /photos no generen ids ya ocupados.

DO $$
BEGIN
    INSERT INTO demo_seed(script) VALUES ('photos') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RETURN;
    END IF;

    INSERT INTO photos(photo_id, resolution, size) VALUES
    (1, '1920x1080', 512000),
    (2, '1280x720', 320000),
    (3, '800x600', 128000),
    (4, '1920x1080', 530000),
    (5, '1280x720', 305000),
    (6, '800x600', 132000),
    (7, '1920x1080', 525000),
    (8, '1280x720', 318000),
    (9, '800x600', 125000),
    (10, '1920x1080', 540000),
    (11, '1280x720', 333000),
    (12, '800x600', 140000),
    (13, '1920x1080', 515000),
    (14, '1280x720', 322000),
    (15, '800x600', 135000),
    (16, '1920x1080', 528000),
    (17, '1280x720', 310000),
    (18, '800x600', 127000),
    (19, '1920x1080', 545000),
    (20, '1280x720', 325000)
    ON CONFLICT DO NOTHING;

    PERFORM setval(pg_get_serial_sequence('photos', 'photo_id'), GREATEST(
        (SELECT MAX(photo_id) FROM photos),
        pg_sequence_last_value(pg_get_serial_sequence('photos', 'photo_id')::regclass)
    ));
END;
$$^^^
