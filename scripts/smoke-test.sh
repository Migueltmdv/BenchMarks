#!/usr/bin/env bash
# Prueba de humo de BenchMarks: recorre los flujos principales de la API contra una
# app en marcha y termina con código distinto de 0 si falla alguna comprobación.
#
#   scripts/smoke-test.sh                       # contra http://localhost:18080
#   BASE_URL=https://bench.example.org scripts/smoke-test.sh
#   scripts/smoke-test.sh --jar                 # genera el jar con bootJar, lo arranca en
#                                               # el puerto $PORT (18081) y lo prueba
#                                               # (necesita PostgreSQL: docker compose up -d)
#
# Requisitos: bash, curl y jq. Usa los usuarios de prueba (user/admin con contraseña 1234)
# y crea un usuario, un banco, una valoración y una foto que borra al terminar.
set -uo pipefail

BASE_URL="${BASE_URL:-http://localhost:18080}"
TMP="$(mktemp -d)"
APP_PID=""
PASSED=0
FAILED=0

cleanup() {
    if [[ -n "$APP_PID" ]]; then kill "$APP_PID" 2>/dev/null; wait "$APP_PID" 2>/dev/null; fi
    rm -rf "$TMP"
}
trap cleanup EXIT

for tool in curl jq; do
    command -v "$tool" >/dev/null || { echo "Falta $tool" >&2; exit 2; }
done

if [[ "${1:-}" == "--jar" ]]; then
    cd "$(dirname "$0")/.." || exit 2
    echo "Generando el jar..."
    ./gradlew -q bootJar || exit 2
    JAR="$(ls build/libs/*.jar | grep -v -- '-plain' | head -1)"
    PORT="${PORT:-18081}"
    BASE_URL="http://localhost:$PORT"
    echo "Arrancando $JAR en el puerto $PORT..."
    java -jar "$JAR" --server.port="$PORT" > "$TMP/app.log" 2>&1 &
    APP_PID=$!
fi

ok()   { PASSED=$((PASSED + 1)); echo "  ok    $1"; }
fail() { FAILED=$((FAILED + 1)); echo "  FALLO $1"; [[ -s "$TMP/body" ]] && head -c 400 "$TMP/body" | sed 's/^/        /'; echo; }

# req MÉTODO RUTA [args de curl...]: deja el código en $CODE, el cuerpo en $TMP/body y las cabeceras en $TMP/headers.
req() {
    local method=$1 path=$2; shift 2
    CODE=$(curl -s -o "$TMP/body" -D "$TMP/headers" -w '%{http_code}' -X "$method" "$BASE_URL$path" "$@")
}
expect_code() { if [[ "$CODE" == "$1" ]]; then ok "$2 ($CODE)"; else fail "$2: se esperaba $1 y llegó $CODE"; fi; }
expect_jq()   { if jq -e "$1" "$TMP/body" >/dev/null 2>&1; then ok "$2"; else fail "$2: no se cumple $1"; fi; }
header()      { grep -i "^$1:" "$TMP/headers" | head -1 | cut -d' ' -f2- | tr -d '\r'; }
refresh_cookie() { grep -i '^set-cookie: RefreshToken=' "$TMP/headers" | head -1 | sed -E 's/^[^:]*: (RefreshToken=[^;]*).*/\1/' | tr -d '\r'; }

JSON=(-H 'Content-Type: application/json')
PATCH=(-H 'Content-Type: application/json-patch+json')
PNG_1X1='iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYGAAAAAEAAH2FzhVAAAAAElFTkSuQmCC'

# Espera hasta 90 s a que la app responda (cubre el arranque con --jar).
echo "Comprobando $BASE_URL"
for _ in $(seq 1 90); do
    if curl -s -o /dev/null "$BASE_URL/actuator/health"; then break; fi
    if [[ -n "$APP_PID" ]] && ! kill -0 "$APP_PID" 2>/dev/null; then echo "La app no arrancó:"; tail -40 "$TMP/app.log"; exit 1; fi
    sleep 1
done

echo "Servicio"
req GET /actuator/health
expect_code 200 "health"
expect_jq '.status == "UP"' "health UP"
req GET /
expect_code 200 "cliente web (index.html)"
req GET /docs/oas
expect_jq '.info.title == "BenchMarks API"' "OpenAPI con metadatos reales"

echo "Acceso sin cuenta"
req GET '/benches?size=2'
expect_code 200 "el catálogo se puede consultar sin token"
expect_jq '(._embedded.benches | length) == 2 and .page.size == 2' "listado HAL (_embedded.benches + page)"
expect_jq '._links.next.href != null and ._links.prev == null' "enlaces de paginación: next sí, prev no en la primera página"

echo "Autenticación"
req GET /benches/favorites
expect_code 401 "los favoritos de la cuenta activa sin token -> 401"
[[ "$(header WWW-Authenticate)" == "Bearer" ]] && ok "WWW-Authenticate: Bearer" || fail "falta WWW-Authenticate: Bearer"
[[ "$(header Content-Type)" == application/problem+json* ]] && ok "error como application/problem+json" || fail "el error no es application/problem+json"
expect_jq '.status == 401 and (.detail | type == "string") and .instance == "/benches/favorites"' "ProblemDetail con status, detail e instance"
req POST /benches "${JSON[@]}" -d '{"cords":"42,-8","type":"Anónimo"}'
expect_code 401 "dar de alta un banco sin token -> 401"

req GET /benches -H 'Authorization: Bearer token.non.valido'
expect_code 401 "token inválido -> 401"

req POST /auth/login "${JSON[@]}" -d '{"userID":"user","password":"mala"}'
expect_code 401 "credenciales incorrectas -> 401"

USER_ID="smoke.$RANDOM$RANDOM"
req POST /auth/register "${JSON[@]}" -d "{\"userID\":\"$USER_ID\",\"password\":\"debil\"}"
expect_code 400 "registro con contraseña débil -> 400"
expect_jq '.errors.password' "errores de validación por campo"
req POST /auth/register "${JSON[@]}" -d "{\"userID\":\"$USER_ID\",\"name\":\"Smoke\",\"password\":\"Contrasinal1\"}"
expect_code 201 "registro"
expect_jq '.password == null' "el registro no devuelve la contraseña"
req POST /auth/register "${JSON[@]}" -d "{\"userID\":\"$USER_ID\",\"password\":\"Contrasinal1\"}"
expect_code 409 "registro duplicado -> 409"

req POST /auth/login "${JSON[@]}" -d "{\"userID\":\"$USER_ID\",\"password\":\"Contrasinal1\"}"
expect_code 204 "login"
TOKEN="$(header Authorization)"
COOKIE="$(refresh_cookie)"
[[ "$TOKEN" == Bearer* ]] && ok "JWT en Authorization" || fail "no llegó el JWT"
[[ -n "$COOKIE" ]] && ok "cookie de refresh" || fail "no llegó la cookie de refresh"
AUTH=(-H "Authorization: $TOKEN")

req POST /auth/login "${JSON[@]}" -d '{"userID":"user","password":"1234"}'
OTHER=(-H "Authorization: $(header Authorization)")

echo "Bancos"
req GET '/benches?size=5&sort=-reviews' "${AUTH[@]}"
expect_code 200 "listado de bancos"
expect_jq '._embedded.benches | length > 0' "hay bancos"
req GET '/benches?sort=noexiste' "${AUTH[@]}"
expect_code 400 "ordenar por un campo inexistente -> 400"
req GET '/benches?sort=owner.password' "${AUTH[@]}"
expect_code 400 "ordenar por un campo no permitido -> 400"
req POST /benches "${AUTH[@]}" "${JSON[@]}" -d '{"cords":"200, abc","type":""}'
expect_code 400 "banco con coordenadas inválidas -> 400"
expect_jq '.errors.cords and .errors.type' "errores de cords y type"
req POST /benches "${AUTH[@]}" "${JSON[@]}" -d '{"cords":"42.8805,-8.5460","type":"Smoke"}'
expect_code 400 "banco sin foto -> 400"
req POST /photos "${AUTH[@]}" "${JSON[@]}" -d "{\"data\":\"data:image/png;base64,$PNG_1X1\"}"
expect_code 201 "subida de la foto del banco"
BENCH_PHOTO_ID="$(jq -r '.photoID' "$TMP/body")"
req POST /benches "${AUTH[@]}" "${JSON[@]}" -d "{\"cords\":\"42.8805,-8.5460\",\"type\":\"Smoke\",\"photo\":{\"photoID\":$BENCH_PHOTO_ID}}"
expect_code 201 "alta de banco"
expect_jq ".owner == \"$USER_ID\"" "el banco queda a nombre de quien lo crea"
BENCH_ID="$(jq -r '.benchID' "$TMP/body")"
req PATCH "/benches/$BENCH_ID" "${OTHER[@]}" "${PATCH[@]}" -d '[{"op":"replace","path":"/type","value":"Ajeno"}]'
expect_code 403 "otro usuario no puede editarlo"
req GET "/benches/$BENCH_ID"
expect_jq "._links.self.href != null and ._links.reviews.href != null and ._links.owner.href != null" "el banco lleva sus enlaces HAL"
BENCH_ETAG="$(header ETag)"
[[ -n "$(header Deprecation)" && -n "$(header Sunset)" ]] && ok "la versión 1.0 avisa de que está obsoleta" || fail "faltan Deprecation/Sunset en la 1.0"
req GET "/benches/$BENCH_ID" -H "If-None-Match: $BENCH_ETAG"
expect_code 304 "If-None-Match con el ETag actual -> 304"
req GET "/benches/$BENCH_ID" -H 'API-Version: 2.0'
expect_jq '.location.latitude != null and .cords == null' "la versión 2.0 devuelve location numérica"
req PATCH "/benches/$BENCH_ID" "${AUTH[@]}" "${PATCH[@]}" -H "If-Match: $BENCH_ETAG" -d '[{"op":"replace","path":"/type","value":"Madeira"}]'
expect_code 200 "el propietario lo edita (If-Match con el ETag actual)"
req PATCH "/benches/$BENCH_ID" "${AUTH[@]}" "${PATCH[@]}" -H "If-Match: $BENCH_ETAG" -d '[{"op":"replace","path":"/type","value":"Perdido"}]'
expect_code 412 "If-Match con un ETag antiguo -> 412"
req PATCH "/benches/$BENCH_ID" "${AUTH[@]}" "${PATCH[@]}" -d '[{"op":"replace","path":"/likes","value":999}]'
expect_code 422 "una ruta de solo lectura no se puede parchear"
req PUT "/benches/$BENCH_ID/favorite" "${AUTH[@]}"
expect_code 204 "marcar favorito (PUT idempotente)"
req GET /benches/999999 "${AUTH[@]}"
expect_code 404 "banco inexistente -> 404"

echo "Likes"
req PUT "/benches/$BENCH_ID/like" "${OTHER[@]}"
req PUT "/benches/$BENCH_ID/like" "${OTHER[@]}"
expect_jq '.likes == 1' "like idempotente"
req DELETE "/benches/$BENCH_ID/like" "${OTHER[@]}"
expect_code 200 "quitar like"
expect_jq '.likes == 0' "contador de likes actualizado"

echo "Valoraciones"
req POST /valoraciones "${AUTH[@]}" "${JSON[@]}" -d '{"mark":5}'
expect_code 400 "valoración sin banco -> 400"
req POST /valoraciones "${AUTH[@]}" "${JSON[@]}" -d '{"benchOfReview":{"benchID":999999},"mark":5}'
expect_code 404 "valoración de un banco inexistente -> 404"
req POST /valoraciones "${AUTH[@]}" "${JSON[@]}" -d "{\"benchOfReview\":{\"benchID\":$BENCH_ID},\"mark\":8,\"note\":\"Smoke\"}"
expect_code 201 "alta de valoración"
REVIEW_ID="$(jq -r '.reviewId' "$TMP/body")"
req POST /valoraciones "${AUTH[@]}" "${JSON[@]}" -d "{\"benchOfReview\":{\"benchID\":$BENCH_ID},\"mark\":3}"
expect_code 409 "segunda valoración del mismo banco -> 409"
[[ "$(header Location)" == *"/valoraciones/$REVIEW_ID" ]] && ok "Location apunta a la valoración existente" || fail "409 sin Location"
req DELETE "/valoraciones/$REVIEW_ID" "${OTHER[@]}"
expect_code 403 "otro usuario no puede borrarla"
req DELETE "/valoraciones/$REVIEW_ID" "${AUTH[@]}"
expect_code 204 "el autor la borra"

echo "Fotos"
req POST /photos "${AUTH[@]}" "${JSON[@]}" -d "{\"data\":\"$(printf '<html></html>' | base64)\"}"
expect_code 422 "una foto que no es JPEG/PNG -> 422"
req POST /photos "${AUTH[@]}" "${JSON[@]}" -d "{\"data\":\"data:image/png;base64,$PNG_1X1\"}"
expect_code 201 "subida de PNG"
expect_jq '.resolution == "1x1"' "resolución calculada en el servidor"
PHOTO_ID="$(jq -r '.photoID' "$TMP/body")"
req GET "/photos/$PHOTO_ID/image"
expect_code 200 "la imagen es pública"
req DELETE "/photos/$PHOTO_ID"
expect_code 401 "borrarla sin token -> 401"
req DELETE "/photos/$PHOTO_ID" "${OTHER[@]}"
expect_code 403 "otro usuario no puede borrarla"
req DELETE "/photos/$PHOTO_ID" "${AUTH[@]}"
expect_code 204 "quien la subió la borra"

echo "Limpieza"
req DELETE "/benches/$BENCH_ID" "${OTHER[@]}"
expect_code 403 "otro usuario no puede borrar el banco"
req DELETE "/benches/$BENCH_ID" "${AUTH[@]}"
expect_code 204 "el propietario borra el banco"
req DELETE "/photos/$BENCH_PHOTO_ID" "${AUTH[@]}"
expect_code 204 "el propietario borra la foto del banco"

echo "Sesión"
req POST /auth/refresh -H "Cookie: $COOKIE"
expect_code 204 "refresh solo con la cookie"
[[ "$(header Authorization)" == Bearer* ]] && ok "JWT nuevo tras el refresh" || fail "el refresh no devolvió JWT"
NEW_COOKIE="$(refresh_cookie)"
req POST /auth/refresh -H "Cookie: $COOKIE"
expect_code 401 "el refresh token anterior ya no vale (rotación)"
req POST /auth/logout -H "Cookie: $NEW_COOKIE" -H 'Authorization: Bearer token.caducado'
expect_code 204 "logout con el JWT caducado"
grep -qi '^set-cookie: RefreshToken=;.*Max-Age=0' "$TMP/headers" && ok "logout borra la cookie" || fail "logout no borra la cookie"
req POST /auth/refresh -H "Cookie: $NEW_COOKIE"
expect_code 401 "tras el logout el refresh falla"
req DELETE "/users/$USER_ID" "${AUTH[@]}"
expect_code 204 "borrado del usuario de prueba"

echo
echo "Resultado: $PASSED correctas, $FAILED fallidas"
[[ "$FAILED" -eq 0 ]]
