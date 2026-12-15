#!/usr/bin/env bash
# Completa el catálogo de demostración en PostgreSQL tras inicializar la aplicación.
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

seed_sql() {
    local catalog=scripts/seed-data/bench-photos
    local file resolution type jpeg

    cat <<'SQL'
BEGIN;

CREATE TEMP TABLE bench_seed_images (
    image_number integer GENERATED ALWAYS AS IDENTITY,
    resolution text NOT NULL,
    bench_type text NOT NULL,
    jpeg text NOT NULL
) ON COMMIT DROP;

COPY bench_seed_images (resolution, bench_type, jpeg) FROM STDIN;
SQL
    while IFS=$'\t' read -r file resolution type; do
        jpeg=$(base64 < "$catalog/$file" | tr -d '\n') || return 1
        printf '%s\t%s\t%s\n' "$resolution" "$type" "$jpeg"
    done < "$catalog/catalog.tsv" || return 1

    printf '\\.%s' $'\n'
    cat scripts/seed-bench-catalog.sql || return 1
    printf '\nCOMMIT;\n'
}

seed_sql | docker compose exec -T sql psql -X -v ON_ERROR_STOP=1 -U admin -d benchMarks
