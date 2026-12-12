#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

read -r -p 'ID de cliente de Google: ' GOOGLE_CLIENT_ID
if [[ -z "$GOOGLE_CLIENT_ID" ]]; then
    printf 'El ID de cliente es obligatorio.\n' >&2
    exit 1
fi

read -r -s -p 'Secreto de cliente de Google: ' GOOGLE_CLIENT_SECRET
printf '\n'
if [[ -z "$GOOGLE_CLIENT_SECRET" ]]; then
    printf 'El secreto de cliente es obligatorio.\n' >&2
    exit 1
fi

export BENCHMARKS_GOOGLE_ENABLED=true GOOGLE_CLIENT_ID GOOGLE_CLIENT_SECRET
exec ./gradlew --no-daemon bootRun
