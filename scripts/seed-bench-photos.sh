#!/usr/bin/env bash
# Carga un catálogo de demostración: cada imagen de static/img se inserta como foto y
# banco en diez zonas de Galicia. Se ejecuta contra el PostgreSQL de compose.yaml
# (docker compose up -d) y solo una vez: queda registrado en demo_seed.
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

seed_sql() {
    cat <<'SQL'
BEGIN;

CREATE TEMP TABLE bench_seed_images (
    image_number integer GENERATED ALWAYS AS IDENTITY,
    bench_type text NOT NULL,
    resolution text NOT NULL,
    jpeg text NOT NULL
) ON COMMIT DROP;

COPY bench_seed_images (bench_type, resolution, jpeg) FROM STDIN;
SQL

    local file resolution type jpeg
    while read -r file resolution type; do
        # base64 sin -w: la versión de macOS no lo admite.
        jpeg=$(base64 < "src/main/resources/static/img/$file" | tr -d '\n') || return 1
        printf '%s\t%s\t%s\n' "$type" "$resolution" "$jpeg"
    done <<'IMAGES'
img1.jpg 500x333 Wooden
img2.jpg 547x365 Wooden
img3.jpg 447x447 Wooden
img4.jpg 612x500 Wooden
img8.jpg 738x414 Wooden
img10.jpg 1000x750 Metal
img11.jpg 463x348 Metal
img12.jpg 447x447 Wooden
img14.jpg 400x400 Concrete
img15.jpg 680x451 Wooden
img16.jpg 479x640 Wooden
img17.jpg 399x501 Stone
img18.jpg 554x554 Concrete
img19.jpg 447x447 Wooden
img22.jpg 554x554 Concrete
img29.jpg 549x364 Wooden
IMAGES

    cat <<'SQL'
\.

DO $$
DECLARE
    candidate record;
    inserted_photo_id bigint;
    demo_owner text;
BEGIN
    INSERT INTO demo_seed(script) VALUES ('bench-photos-v1') ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN
        RAISE NOTICE 'El catálogo de bancos con fotos ya está cargado.';
        RETURN;
    END IF;

    SELECT user_id INTO demo_owner FROM users WHERE user_id = 'admin';

    -- Diez zonas de Galicia con coordenadas de demostración, no ubicaciones verificadas.
    FOR candidate IN
        WITH areas(latitude, longitude) AS (
            VALUES (42.8759, -8.5480), (43.3609, -8.4102), (43.0115, -7.5580),
                   (42.3393, -7.8653), (42.4310, -8.6464), (42.2349, -8.7270),
                   (43.4846, -8.2356), (42.5940, -8.7655), (42.7809, -8.8883),
                   (43.5348, -7.0408)
        )
        SELECT bench_type, resolution, decode(jpeg, 'base64') AS image_bytes,
               concat_ws(',', latitude + ((image_number - 1) / 4) * 0.0007,
                              longitude + ((image_number - 1) % 4) * 0.0008) AS cords
        FROM areas CROSS JOIN bench_seed_images
        ORDER BY image_number, latitude
    LOOP
        INSERT INTO photos (resolution, size, content_type, image_data, uploader_id)
        VALUES (candidate.resolution, octet_length(candidate.image_bytes), 'image/jpeg',
                candidate.image_bytes, demo_owner)
        RETURNING photo_id INTO inserted_photo_id;

        INSERT INTO benches (cords, type, likes, photo_id, owner_id)
        VALUES (candidate.cords, candidate.bench_type, 0, inserted_photo_id, demo_owner);
    END LOOP;
END;
$$;

COMMIT;
SQL
}

seed_sql | docker compose exec -T sql psql -X -v ON_ERROR_STOP=1 -U admin -d benchMarks
