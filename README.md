# BenchMarks

BenchMarks es una aplicación para descubrir, valorar y guardar bancos públicos. Está formada por una API REST
(bancos, valoraciones, fotos, usuarios y listas compartidas) y un cliente web propio que la consume.

El proyecto se ha hecho para la asignatura *Enxeñaría de Servizos* (USC) y sirve para mostrar en una aplicación
real los temas del curso: diseño REST, JPA y consultas dinámicas, paginación, JSON Patch, validación, Problem Details,
hipermedia (HAL), peticiones condicionales, versionado, cachés, transacciones y eventos, tareas asíncronas,
OpenAPI, JWT con permisos por rol, inicio de sesión con Google, SSE, MCP para agentes de IA, resiliencia y rate
limiting. [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md) explica cómo está montada la aplicación y en qué parte del
código se aplica cada tema.

**Tecnologías:** Java 25, Spring Boot 4.1.3 (Spring Framework 7), Spring Security, Spring Data JPA, Spring HATEOAS,
Spring AI 2.0.3 (servidor MCP), springdoc-openapi 3.1.1, Bucket4j 8.23.0, Caffeine y PostgreSQL. El cliente web usa
JavaScript sin frameworks, Tailwind CSS compilado en local y Leaflet o Google Maps para los mapas.

## Puesta en marcha

### Requisitos

- **JDK 17 o superior** para lanzar Gradle. El proyecto compila con Java 25; si no está instalado, Gradle lo descarga.
- **Docker** en marcha. PostgreSQL se levanta automáticamente desde `compose.yaml`.
- Puertos libres: `18080` (aplicación) y `15432` (PostgreSQL).

### Ejecutar

```bash
./gradlew bootRun        # en Windows: gradlew.bat bootRun
```

Al arrancar se levanta el contenedor de PostgreSQL y se cargan una sola vez los datos de ejemplo de
`src/main/resources/sql`. Después:

- Cliente web: <http://localhost:18080>
- Documentación de la API: <http://localhost:18080/docs/swagger> o <http://localhost:18080/docs/scalar>
  (contrato OpenAPI en `/docs/oas`).

Usuarios de prueba, todos con la contraseña `1234`:

- `user` (rol USER) y `admin` (rol ADMIN).
- 16 perfiles con valoraciones, favoritos y listas, como `alba.souto`, `xoel.varela` o `iria.pazos`.

Con la aplicación inicializada, ejecuta `bash scripts/seed-bench-photos.sh` para completar el catálogo local a
200 bancos con una foto distinta por banco. El script también actualiza las cargas anteriores con fotos repetidas y
añade 16 perfiles de prueba (por ejemplo, `uxia.casal`), 15 valoraciones y dos listas por perfil. Volver a ejecutarlo
no duplica los datos. Las fotos y las coordenadas son ilustrativas. La página de [créditos de las fotos](src/main/resources/static/bench-photo-credits.html)
recoge la autoría, la licencia y el enlace a cada imagen original.

### Opcional: Google Maps

Sin configuración, los mapas usan Leaflet con teselas de OpenStreetMap. Para usar Google Maps, define
`GOOGLE_MAPS_API_KEY` con una clave de navegador de Maps JavaScript API antes de arrancar:

```bash
GOOGLE_MAPS_API_KEY=... ./gradlew bootRun
```

La clave llega al navegador por `GET /client-config` (`{"googleMapsApiKey": "..."}`, `null` si no hay). Las claves de
navegador de Maps son públicas por diseño, así que en Google Cloud hay que restringirla por HTTP referrer (el dominio
de la aplicación) y limitarla a Maps JavaScript API.

### Opcional: iniciar sesión con Google

1. En Google Cloud, configura la pantalla de consentimiento y crea un cliente OAuth de tipo **Aplicación web**. Si la
   aplicación está en modo de prueba, añade las cuentas que usarás.
2. Autoriza `http://localhost:18080/login/oauth2/code/google` como URI de redirección (en producción,
   `https://TU_DOMINIO/login/oauth2/code/google`). Debe coincidir con la URL que usa el navegador.
3. Arranca con `bash scripts/boot-with-google.sh`. El script pide el ID y el secreto de cliente (el secreto sin
   mostrarlo) y se los pasa a Gradle como variables de entorno.

En producción, define `BENCHMARKS_GOOGLE_ENABLED=true`, `GOOGLE_CLIENT_ID` y `GOOGLE_CLIENT_SECRET` en el entorno del
servicio.

### Estilos del cliente

La interfaz sirve sus estilos y fuentes en local. Si cambias clases de Tailwind en el HTML o el JavaScript, regenera
la hoja:

```bash
npx tailwindcss@3.4.17 --config tailwind.config.js --content './src/main/resources/static/**/*.{html,js}' --output src/main/resources/static/tailwind.css
```

## Funcionalidades

### Cliente web

Una aplicación de una sola página en `src/main/resources/static` (HTML, CSS y módulos JavaScript sin frameworks, con
rutas `#/…`). Los textos de la interfaz están en gallego. Tiene tema claro y oscuro.

- **Catálogo** (`#/`): búsqueda, filtro por tipo, orden, «Preto de min» (geolocalización del navegador) y «Só os que
  me gustan». Los bancos se ven como galería o en un mapa. Desde cada tarjeta se da «me gusta», se marca como
  favorito o se añade a una lista.
- **Ficha de un banco** (`#/banco/{id}`): foto, nota media, mapa de situación, enlaces **Abrir en Google Maps** y
  **Como chegar**, valoraciones (crear, editar y borrar la propia) y el panel «Sombra» con la predicción por horas.
- **Nuevo banco** (`#/novo-banco`): se marca el punto en un mapa (clic o arrastrando el marcador), se elige el tipo
  y se sube una foto. Primero sube la foto (`POST /photos`) y después crea el banco con su `photoID`.
- **Listas** (`#/listas`): propias, compartidas, guardadas y públicas. Cada lista se puede ver en un mapa y exportar
  a KML para Google My Maps. La propietaria añade y quita colaboradores; un colaborador puede salir de la lista.
- **Favoritos, personas y perfil**: buscador de perfiles públicos, edición del perfil propio, foto de perfil y
  vinculación con Google.
- **Navegación sin cuenta**: el catálogo, las fichas, las listas públicas y los perfiles se ven sin iniciar sesión.
  Las acciones que necesitan cuenta muestran un aviso para entrar o registrarse y, después, vuelven a la misma
  página.
- **Actividad en directo**: con sesión iniciada, la web se suscribe a `GET /events` (SSE) y muestra las nuevas
  valoraciones, los «me gusta» y los bancos nuevos, y actualiza las notas sin recargar.
- **Mapas**: con `GOOGLE_MAPS_API_KEY` se usa Google Maps JavaScript API; sin clave, o si Google rechaza la clave,
  Leaflet 1.9.4 desde unpkg (con Subresource Integrity) y teselas de OpenStreetMap.
- **Sesión**: el JWT se renueva automáticamente con `POST /auth/refresh` cuando caduca y la petición se repite una
  vez.

La aplicación no envía `Content-Security-Policy`. Si se añade una, debe permitir `https://unpkg.com` y
`https://maps.googleapis.com` en `script-src`, `https://unpkg.com` en `style-src`, y
`https://tile.openstreetmap.org`, `https://*.googleapis.com` y `https://*.gstatic.com` en `img-src`.

### API

- Recursos REST con HAL, paginación (por páginas y por cursor), filtros combinables y ordenación con lista blanca.
- `PATCH` con JSON Patch, `ETag` con `If-None-Match` (304) e `If-Match` (412).
- Dos versiones de `GET /benches/{id}` con avisos de obsolescencia.
- JWT de 15 minutos con refresh token rotatorio, permisos `recurso:acción` por rol y acceso de solo lectura sin cuenta.
- Predicción de sombra por horas con un servicio externo protegido con reintentos, límite de concurrencia y
  circuit breaker.
- Listas compartidas con colaboradores y exportación a GeoJSON o KML.
- Eventos de dominio, recálculo asíncrono de medias, tarea programada nocturna y stream SSE.
- Servidor MCP para agentes de IA y rate limiting con cuota diaria.

## Usar la API

Base: `http://localhost:18080`. En `/docs/swagger` cada operación describe en gallego sus parámetros (con ejemplo) y
sus códigos de respuesta. Las operaciones públicas no declaran seguridad, las que aceptan JWT opcional lo indican
con `security: [{}, {jwt: []}]` y `POST /auth/refresh` usa el esquema `refresh` (cookie `RefreshToken`).
`src/test/queries.http` tiene peticiones de ejemplo listas para lanzar.

### Autenticación

`POST /auth/login` con `{"userID": "user", "password": "1234"}` (también vale `username`) responde `204` con el JWT
en la cabecera `Authorization`. Se envía como `Authorization: Bearer <token>` en el resto de peticiones:

```bash
TOKEN=$(curl -si -X POST http://localhost:18080/auth/login -H 'Content-Type: application/json' \
  -d '{"userID":"user","password":"1234"}' | grep -i '^authorization:' | cut -d' ' -f3 | tr -d '\r')
```

- El JWT dura 15 minutos y se firma con una clave Ed25519 del almacén `keys.p12`.
- El login deja además un refresh token (7 días) en la cookie `RefreshToken` (`HttpOnly`, `SameSite=Strict`,
  `Path=/auth`). En la base de datos solo se guarda su hash. `POST /auth/refresh`, sin cuerpo ni JWT, devuelve un JWT
  nuevo y rota la cookie.
- `POST /auth/logout` invalida la sesión y borra la cookie; funciona aunque el JWT haya caducado.
- `POST /auth/register` crea una cuenta: el usuario debe tener de 3 a 30 letras, números, `.`, `_` o `-`, y la
  contraseña al menos 8 caracteres con una mayúscula y un número.
- Tras varios intentos fallidos de login, el usuario o la IP quedan bloqueados temporalmente
  (`auth.login.rate-limit.*`).

**Google.** Con el inicio de sesión con Google activo, la web muestra **Continuar con Google**. Spring Security
verifica la respuesta de Google y guarda temporalmente la identidad verificada. `GET /auth/google/status` indica si
el acceso con Google está activo y si hay una identidad pendiente; `POST /auth/google/complete` crea la cuenta (el primer acceso pide un nombre de usuario)
o entra en la ya vinculada, y devuelve el JWT y la cookie de renovación habituales. `POST /auth/google/link`, con el
JWT de una cuenta local, vincula Google a esa cuenta (botón **Vincular Google** del perfil). La base de datos guarda
el identificador estable de Google (`sub`) junto al usuario de BenchMarks.

### Recursos

| Recurso | Rutas |
|---|---|
| Autenticación | `POST /auth/login`, `/auth/register`, `/auth/refresh`, `/auth/logout`; `GET /auth/google/status`, `POST /auth/google/complete`, `/auth/google/link` |
| Bancos | `GET`/`POST /benches`, `GET /benches/cursor`, `GET`/`PATCH`/`DELETE /benches/{id}`, `GET /benches/{id}/shade`, `PUT`/`DELETE /benches/{id}/like`, `PUT`/`DELETE /benches/{id}/favorite`, `GET /benches/liked`, `GET /benches/favorites` |
| Valoraciones | `GET`/`POST /valoraciones`, `GET`/`PATCH`/`DELETE /valoraciones/{id}` |
| Fotos | `GET`/`POST /photos`, `GET`/`DELETE /photos/{id}`, `GET /photos/{id}/image` |
| Usuarios | `GET /users`, `GET`/`PUT`/`PATCH`/`DELETE /users/{id}`, `GET /users/search`, `GET /users/{id}/profile`, `/users/{id}/summary`, `/users/{id}/reviews`, `GET`/`PUT`/`DELETE /users/{id}/avatar` |
| Listas | `GET /bench-lists/mine`, `/shared`, `/saved`, `/public`, `/page`; `POST /bench-lists`; `GET`/`PATCH`/`DELETE /bench-lists/{id}`; `PUT`/`DELETE /bench-lists/{id}/benches/{benchId}`; `PUT`/`DELETE /bench-lists/{id}/saved`; `GET /bench-lists/{id}/members`, `PUT`/`DELETE /bench-lists/{id}/members/{userId}`; `GET /bench-lists/{id}/map` |
| Tiempo real | `GET /events` (SSE) |
| Agentes de IA | `POST /mcp` (MCP) |
| Cliente web | `GET /client-config` |
| Salud | `GET /actuator/health` |

### Acceso sin cuenta

Las peticiones sin `Authorization` reciben un usuario anónimo con los permisos de lectura `benches:read`,
`reviews:read`, `photos:read`, `lists:read` y `users:read` (`SecurityConfiguration.ANONYMOUS_AUTHORITIES`), así que
los mismos `@PreAuthorize` sirven con y sin cuenta. Lo que depende de la cuenta activa o modifica datos pide JWT:

| Sin JWT: `200` | Sin JWT: `401` |
|---|---|
| `GET /benches` (salvo `liked=true`), `/benches/cursor`, `/benches/{id}`, `/benches/{id}/shade` | Cualquier `POST`, `PUT`, `PATCH` o `DELETE` (salvo los de `/auth`) |
| `GET /valoraciones`, `/valoraciones/{id}` | `GET /benches/liked`, `/benches/favorites`, `/benches?liked=true` |
| `GET /photos/{id}`, `/photos/{id}/image` | `GET /photos` |
| `GET /bench-lists/public`, `/bench-lists/page?scope=public`, `/bench-lists/{id}`, `/bench-lists/{id}/map`, `/bench-lists/{id}/members` (una lista privada da `404`) | `GET /bench-lists/mine`, `/saved`, `/shared`, `/bench-lists/page?scope=mine` |
| `GET /users/{id}` (sin `birthday`), `/users/{id}/profile` (solo listas públicas), `/summary`, `/reviews`, `/avatar` | `GET /users`, `/users/search` |
| `/auth/login`, `/auth/register`, `/auth/refresh`, `/client-config`, `/docs/**`, estáticos | `GET /events` y `/mcp` |

Un JWT caducado o falso responde `401` también en las rutas públicas: así el cliente sabe que debe renovarlo en lugar
de seguir como anónimo sin darse cuenta. Los servicios aceptan un usuario `null`: el visitante no es propietario ni
colaborador de nada, no ve listas privadas ni fechas de nacimiento, y las entradas de listas no llevan `role`.

### Permisos

- Sin JWT en una ruta que lo necesita, o con un JWT no válido, la API responde `401` con `WWW-Authenticate: Bearer`.
  Con JWT pero sin permiso, `403`. Las dos respuestas llevan un ProblemDetail.
- Cada endpoint exige un permiso `recurso:acción` con `@PreAuthorize`. Los permisos están en
  `src/main/resources/sql/auth.sql` (tablas `permissions` y `role_permissions`) y la jerarquía de roles hace que
  `ADMIN` herede todo lo de `USER`:
  - `USER`: `benches:read`/`create`, `reviews:read`/`create`, `photos:read`/`create`, `users:read`,
    `lists:read`/`create`/`update`/`delete`/`save`, `favorites:read`/`create`/`delete`, `likes:read`/`create`/`delete`.
  - `ADMIN`: además, `benches:update`/`delete`, `reviews:update`/`delete`, `photos:delete` y
    `users:create`/`update`/`delete`, que dan acceso a los recursos de cualquiera.
- Sin esos permisos, cada uno modifica solo lo suyo: el banco quien lo dio de alta (`owner`), la valoración su autor,
  la foto quien la subió y la cuenta el propio usuario
  (p. ej. `hasAuthority('benches:update') or @access.ownsBench(#id, authentication.name)`).
- En las listas manda la propiedad, no el rol: ver [Listas de bancos](#listas-de-bancos).
- La fecha de nacimiento solo la ven el propio usuario y los ADMIN. Las valoraciones muestran un resumen público del
  autor.

### Hipermedia (HAL)

Las respuestas de los recursos siguen HAL (`application/hal+json`, Spring HATEOAS). El mismo documento se sirve con
`Accept: application/json`. Cada recurso lleva sus enlaces en `_links`; los listados meten los elementos en
`_embedded.<relación>` y la paginación en `page`:

```json
{
  "_embedded": { "benches": [ { "benchID": 3, "type": "Madeira", "_links": { "self": { "href": "http://localhost:18080/benches/3" } } } ] },
  "_links": {
    "self":  { "href": "http://localhost:18080/benches?size=20" },
    "first": { "href": "http://localhost:18080/benches?size=20&page=0" },
    "next":  { "href": "http://localhost:18080/benches?size=20&page=1" },
    "last":  { "href": "http://localhost:18080/benches?size=20&page=4" }
  },
  "page": { "size": 20, "totalElements": 92, "totalPages": 5, "number": 0 }
}
```

- `self` es la petición actual, con sus filtros. `first` y `last` solo aparecen si hay más de una página, `prev` no
  aparece en la primera y `next` no aparece en la última. Una página vacía responde `_embedded.<relación>: []`.
- Relaciones de las colecciones: `benches` (`GET /benches`, `/benches/cursor`), `reviews` (`GET /valoraciones`,
  `/users/{id}/reviews`), `photos` (`GET /photos`), `users` (`GET /users`, `/users/search`) y `lists`
  (`GET /bench-lists/page`; cada entrada lleva `list`, `saved` y `role`).
- Enlaces de cada recurso:

  | Recurso | Enlaces |
  |---|---|
  | Banco | `self`, `collection`, `reviews` (`/valoraciones?benchId=`), `shade` (plantilla `{?date,from,to}`), `like`, `favorite`, `photo` e `image` (si tiene foto), `owner` |
  | Valoración | `self`, `collection`, `bench`, `author`, `image` (si tiene foto) |
  | Foto | `self`, `collection`, `image`, `uploader` |
  | Usuario | `self`, `collection`, `profile`, `reviews` (`/valoraciones?userId=`), `avatar` (en los resúmenes con foto) |
  | Lista | `self`, `collection`, `map`, `members`, `owner` |

- Los `POST` que crean un recurso responden `201` con `Location` y el recurso con sus enlaces.
- Son JSON plano (sin `_links`) las respuestas que no representan un recurso con identidad propia:
  `/benches/favorites`, `/benches/liked`, `/bench-lists/mine|saved|shared|public`, `/bench-lists/{id}/members`,
  `/bench-lists/{id}/map` (GeoJSON o KML), `/users/{id}/profile`, `/users/{id}/summary` y la sombra.

### Listados: filtros, ordenación y paginación

- Los listados paginados (`page`, `size`) tienen un orden estable: por defecto por identificador, y el identificador
  se añade siempre como desempate.
- `sort=campo` ordena ascendente y `sort=-campo` descendente; se pueden encadenar (`sort=-likes,-benchID`). Solo se
  admiten los campos de cada listado; cualquier otro (p. ej. `sort=owner.password`) responde `400`:
  - `GET /benches`: `benchID`, `type`, `cords`, `likes`, `createdAt`, `reviews` (número de valoraciones) y
    `averageMark`.
  - `GET /valoraciones`: `reviewId`, `date`, `mark`.
  - `GET /users`: `userID`, `name`, `lastName`, `nickname`.
- Los filtros de `GET /benches` son opcionales y combinables (Specifications de JPA): `type` (el tipo contiene el
  texto), `q` (texto en el tipo o en las coordenadas), `near=lat,lon` con `radius` en km (por defecto 1, máximo 500) y
  `liked=true` (solo los bancos a los que la cuenta activa dio «me gusta»).
  Ejemplo: `GET /benches?type=madeira&near=42.88,-8.54&radius=2&liked=true&sort=-likes`.
- `GET /valoraciones` admite `benchId` y `userId`, también combinables (Query by Example).
- **Cursor**: `GET /benches/cursor?limit=20` devuelve bancos por `benchID` ascendente. Si quedan más, la respuesta trae
  `_links.next` (p. ej. `/benches/cursor?limit=20&cursor=42`), que el cliente sigue sin construir la URL; al final no
  hay enlace `next`. `limit` va de 1 a 100 (por defecto 20).

### Modificaciones: PUT y PATCH

- `PUT` reemplaza la representación completa: en `PUT /users/{id}`, los campos editables que no se envían (`name`,
  `lastName`, `nickname`, `birthday`, `location`, `description`) quedan vacíos. La contraseña solo cambia si se
  envían `password` y `currentPassword`.
- `PATCH` aplica JSON Patch (`Content-Type: application/json-patch+json`) y solo admite las rutas editables de cada
  recurso. Escribir en una ruta de solo lectura o inexistente responde `422`; `remove` de un campo opcional lo deja
  vacío. `test` puede consultar cualquier ruta.
  - Bancos: `/type`, `/cords`, `/photo` y `/photo/photoID` (la foto sigue siendo obligatoria).
  - Valoraciones: `/mark`, `/note`, `/photo` y `/photo/photoID`. La fecha la pone el servidor.
  - Usuarios: `/name`, `/lastName`, `/nickname`, `/birthday`, `/location`, `/description`, `/password`,
    `/currentPassword`.
  - Listas: `/name` y `/publicList`.
- Las fotos no tienen `PATCH`: su resolución y tamaño se calculan de la imagen. `POST /photos` recibe la imagen en
  Base64 (`data`) y solo admite JPEG o PNG reales (otro formato responde `422`) de hasta 2 MB y 4096 × 4096 píxeles. Las fotos son recursos
  independientes: borrar un banco o una valoración no borra su foto, y una foto que todavía se usa no se puede borrar
  (`409`).
- Cada usuario puede valorar un banco una sola vez: una segunda valoración responde `409` con la cabecera `Location`
  de la existente, para editarla con `PATCH`.

### Peticiones condicionales (ETag, If-None-Match, If-Match)

`GET /benches/{id}`, `/valoraciones/{id}`, `/photos/{id}` y `/users/{id}` devuelven un `ETag` fuerte (hash MD5 de la
representación, `controller/ETags`) y `Cache-Control: no-cache, private`; los que cambian según quién pregunta
añaden `Vary: Authorization`.

- **Validar la caché**: con `If-None-Match` y el `ETag` anterior, la API responde `304 Not Modified` sin cuerpo si el
  recurso no ha cambiado. Funciona también sin cuenta.
- **Concurrencia optimista**: `PATCH /benches/{id}`, `PATCH /valoraciones/{id}` y `DELETE /benches/{id}` aceptan
  `If-Match` con el `ETag` leído. Si el recurso cambió, responden `412 Precondition Failed` con un ProblemDetail
  (`type: /error/precondition-failed`) y el `ETag` actual, sin modificar nada. La comprobación se hace dentro de la
  transacción, con la fila ya bloqueada, así que dos clientes con el mismo `ETag` no pueden pisarse. `If-Match: *`
  vale para cualquier estado y un `ETag` débil (`W/"..."`) nunca coincide.
- `If-Match` es opcional: sin él la operación se aplica. Los `PATCH` devuelven el `ETag` nuevo para encadenar otra
  edición sin volver a leer el recurso. En los bancos vale el `ETag` de cualquiera de las dos versiones.

```http
PATCH /benches/3
If-Match: "9b2c0f1e7a..."
Content-Type: application/json-patch+json

[{"op":"replace","path":"/type","value":"Pedra"}]

HTTP/1.1 412
ETag: "51d8e3a40c..."
Content-Type: application/problem+json

{"type":"/error/precondition-failed","status":412,"detail":"O recurso cambiou desde que o liches. Descarga a versión actual e téntao de novo"}
```

### Versionado

La API usa el versionado nativo de Spring Framework 7 (`APIConfiguration`). La versión se elige con la cabecera
`API-Version`, el parámetro `?version=` o el parámetro del tipo de medio (`Accept: application/json;v=2.0`). Si no se
indica, se usa la `1.0`; una versión que no existe responde `400`.

`GET /benches/{id}` tiene dos versiones:

| Versión | Coordenadas | Estado |
|---|---|---|
| `1.0` (por defecto, declarada como `1.0+`) | `"cords": "42.8782,-8.5448"` (texto) | Obsoleta |
| `2.0` | `"location": {"latitude": 42.8782, "longitude": -8.5448}` (números) | Actual |

La `2.0` es una versión mayor porque el cambio no es compatible: desaparece `cords`. Las respuestas `1.0` de ese
endpoint llevan las cabeceras de obsolescencia (`StandardApiVersionDeprecationHandler`):

```http
Deprecation: @1797292800
Sunset: Wed, 30 Jun 2027 23:59:59 GMT
Link: </docs/swagger#/Bancos/getBench>; rel="sunset"; type="text/html"
```

`Deprecation` (RFC 9745) indica que está obsoleta desde el 15/12/2026, `Sunset` (RFC 8594) la fecha en que se
retirará y `Link` la documentación para migrar. El resto de endpoints solo tienen la `1.0` y no llevan avisos.

### Errores

Todos los errores siguen Problem Details (RFC 9457), con `Content-Type: application/problem+json`, también los de
seguridad y los de rate limiting:

```json
{
  "type": "/error/validation",
  "title": "Bad Request",
  "status": 400,
  "detail": "Os datos enviados non son válidos",
  "instance": "/valoraciones",
  "errors": { "mark": "A nota debe estar entre 0 e 10" }
}
```

`detail` es un mensaje corto en gallego para mostrar en la interfaz y `errors` (solo en validaciones) da el mensaje de
cada campo. Las respuestas nunca incluyen trazas ni datos internos: un error inesperado devuelve un `500` genérico y
la traza queda solo en el log.

### Límites de uso

La API limita las peticiones de cada cliente con el algoritmo *token bucket* (Bucket4j, con los cubos en una caché
Caffeine). El cliente es `user:<sub>` si un JWT válido autentica la petición e `ip:<IP>` en otro caso (en producción,
`server.forward-headers-strategy=native` hace que la IP sea la real detrás del proxy).

- **Límite global** (`RateLimitingFilter`, en la cadena de seguridad justo después del `JWTFilter`): un cubo por
  cliente con dos límites a la vez, 600 peticiones por minuto con recarga gradual (ráfagas) y una cuota de 20.000
  peticiones al día que se recarga de golpe al acabar el periodo. No cuentan los estáticos, `/docs/**`,
  `/actuator/health` ni las suscripciones SSE. Los valores son holgados para que la web, que descarga una imagen por
  banco, no los alcance con un uso normal.
- **Límites por endpoint** (`@RateLimited` + `RateLimitingInterceptor`), además del global:

  | Endpoint | Límite |
  |---|---|
  | `POST /auth/register` | 20 por hora |
  | `POST /auth/login` | 20 por minuto (intentos, acierten o fallen) |
  | `POST /auth/refresh` | 30 por minuto |
  | `POST /photos` | 10 por minuto |

Las respuestas llevan `X-Rate-Limit-Limit`, `X-Rate-Limit-Remaining` y `X-Rate-Limit-Reset` (segundos hasta que el
cubo vuelve a estar lleno), las mismas con el nombre `X-RateLimit-*` y, en el límite global, `X-Quota-Limit` y
`X-Quota-Remaining`. Al agotar los tokens se responde `429 Too Many Requests` con `Retry-After` y un ProblemDetail de
tipo `/error/too-many-requests`, o `/error/quota-exceeded` si lo agotado es la cuota.

Se configuran en `application.properties` (`benchmarks.rate-limit.enabled`, `capacity`, `period`, `quota`,
`quota-period` y `endpoints.enabled`; los periodos son duraciones ISO-8601). Los cubos están en memoria, así que cada
instancia cuenta por separado. Los tests suben los límites globales y desactivan los de endpoint (`IntegrationTest`),
salvo `RateLimitIntegrationTest`, que los baja para comprobar el `429`.

### Cachés

Caffeine, en memoria y por instancia:

| Caché | Contenido | Duración | Entradas |
|---|---|---|---|
| `benchDetails` | Detalle de cada banco | 2 min | 1.000 |
| `benchCatalog` | Las tres primeras páginas de `GET /benches` sin filtros (clave: página, tamaño y orden) | 30 s | 64 |
| `weather` | Nubosidad de Open-Meteo por coordenadas redondeadas a 2 decimales y fecha | 1 h | 500 |

Las escrituras invalidan las entradas afectadas después del commit: los cambios de un banco o de sus «me gusta»
invalidan su detalle y el catálogo, y las altas y bajas de valoraciones invalidan el catálogo porque pueden cambiar
el orden por `reviews` o `averageMark`.

### Bancos: «me gusta», favoritos y sombra

- `PUT /benches/{id}/like` registra un voto por cuenta y `DELETE` en la misma ruta lo retira. Son idempotentes y
  devuelven el banco con `likes` actualizado. `GET /benches/liked` devuelve los IDs votados por la cuenta activa.
- `PUT /benches/{id}/favorite` marca un favorito y `DELETE` lo quita; son idempotentes y responden `204`.
  `GET /benches/favorites` devuelve los favoritos de la cuenta activa.
- Cada banco expone `averageMark` (media con 2 decimales, `null` sin valoraciones) y `reviewCount`, de solo lectura,
  que se recalculan en segundo plano (ver [Eventos y tiempo real](#eventos-y-tiempo-real-sse)).

`GET /benches/{id}/shade?date=2026-12-15&from=8&to=20` indica, para cada hora local del intervalo, si el banco estará a
la sombra y por qué. Todos los parámetros son opcionales: `date` es hoy en `Europe/Madrid` (`benchmarks.timezone`) y
`from`/`to` valen 8 y 20 (0-23, `from <= to`).

```json
{
  "benchID": 3, "date": "2026-12-15", "timezone": "Europe/Madrid",
  "source": "OPEN_METEO", "sourceDetail": "Posición do sol e nubosidade prevista por Open-Meteo",
  "shadedHours": 6, "sunnyHours": 7,
  "hours": [ { "hour": 13, "sunElevation": 23.5, "sunAzimuth": 172.1, "cloudCover": 20, "shaded": false, "reason": "DIRECT_SUN" } ]
}
```

- La posición del sol se calcula en el servidor con el algoritmo de la NOAA (`shade/SolarPosition`, ~0,5°) y la
  nubosidad viene de [Open-Meteo](https://open-meteo.com) (sin clave de API), con timeouts de 3 s.
- `reason`, por orden: `NIGHT` (sol bajo el horizonte), `LOW_SUN` (menos de 10°: lo tapan edificios y árboles),
  `OVERCAST` (75 % de nubes o más) o `DIRECT_SUN`. Solo `DIRECT_SUN` cuenta como hora de sol.

Resiliencia, con las anotaciones de Spring Framework 7:

- `@Retryable` en `OpenMeteoClient` reintenta solo fallos transitorios (red, timeout o 5xx) hasta 2 veces, con espera
  exponencial 200 ms → 400 ms (tope 1 s) y *jitter* de ±50 ms. Un 4xx no se reintenta.
- `@ConcurrencyLimit(policy = REJECT)` admite como mucho 4 llamadas simultáneas a Open-Meteo
  (`benchmarks.weather.max-concurrent`); la siguiente recibe `503 Service Unavailable` con `Retry-After: 2`.
- *Circuit breaker* (`WeatherCircuitBreaker`): tras 3 fallos seguidos deja de llamar a Open-Meteo durante 1 minuto y
  después prueba de nuevo; un éxito lo cierra y un fallo lo vuelve a abrir.
- *Fallback*: si Open-Meteo falla, el circuito está abierto o la fecha queda fuera de su rango (más de 15 días vista o
  más de 92 días atrás), la respuesta se calcula solo con la posición del sol, suponiendo cielo despejado, con
  `source: "ASTRONOMICAL"`. Los fallbacks no se guardan en caché.

La URL del servicio se cambia con `benchmarks.weather.base-url` (o `BENCHMARKS_WEATHER_BASE_URL`); los tests la apuntan
a un servidor HTTP local que imita a Open-Meteo, así que no salen a Internet.

### Listas de bancos

- `GET /bench-lists/page?scope=public&sort=recent&q=vistas` busca por nombre entre las listas visibles y devuelve una
  página (`scope=mine` incluye las propias, las compartidas y las guardadas; `sort=saved` ordena por número de veces
  guardada).
- `POST /bench-lists` crea una lista con `{"name":"Bancos con vistas","publicList":true}`; con `benchId` se crea ya
  con un banco.
- `PUT`/`DELETE /bench-lists/{id}/benches/{benchId}` añade o quita un banco.
- `PUT`/`DELETE /bench-lists/{id}/saved` guarda o deja de guardar la lista pública de otro usuario.
- `PATCH /bench-lists/{id}` cambia el nombre y la visibilidad. Hacerla privada
  (`[{"op":"replace","path":"/publicList","value":false}]`) elimina las referencias guardadas por otros usuarios.
- `DELETE /bench-lists/{id}` elimina la lista con sus colaboraciones.

**Colaboradores.** Una lista tiene una propietaria y puede tener colaboradores, que la ven aunque sea privada y pueden
añadir o quitar bancos. Solo la propietaria cambia el nombre o la visibilidad, borra la lista y gestiona los
colaboradores; si lo intenta un colaborador, `403`. Quien no colabora en una lista privada recibe `404`.

- `GET /bench-lists/{id}/members` devuelve los colaboradores (`[{"userId":"xoel.varela","displayName":"Xoel"}]`),
  con la misma visibilidad que la lista.
- `PUT /bench-lists/{id}/members/{userId}` añade un colaborador: idempotente, `204`; `404` si el usuario no existe y
  `409` si es la propia propietaria.
- `DELETE /bench-lists/{id}/members/{userId}` quita un colaborador. La propietaria puede quitar a cualquiera y un
  colaborador puede quitarse a sí mismo.
- `GET /bench-lists/shared` devuelve las listas en las que colabora la cuenta activa. En `scope=mine`, cada entrada
  lleva `role`: `OWNER`, `COLLABORATOR` o `null` (guardada).

**Mapa.** `GET /bench-lists/{id}/map` devuelve los bancos de la lista como datos geográficos, con la misma
visibilidad que la lista. El formato se elige por negociación de contenido; `?format=kml` o `?format=geojson` tienen
prioridad sobre `Accept` para descargar desde el navegador.

| `Accept` | Respuesta |
|---|---|
| `application/geo+json`, `*/*` o sin cabecera | GeoJSON (RFC 7946): `FeatureCollection` con un `Point` por banco (`[lon, lat]`) y `properties` con `benchID`, `type`, `likes` y `googleMapsUrl`. |
| `application/vnd.google-earth.kml+xml` | KML 2.2 con un `Placemark` por banco, como adjunto `benchmarks-lista-{id}.kml`. Se importa en Google My Maps (Crear mapa → Importar) o en Google Earth. |
| Cualquier otro (p. ej. `text/csv`) | `406 Not Acceptable` con ProblemDetail. |

Los bancos con coordenadas no válidas no aparecen en el mapa.

Datos de ejemplo: cada perfil empieza con una lista pública y una privada y tiene guardadas listas de otras cuentas.
`xoel.varela` e `iria.pazos` colaboran en «Ideas para o domingo» (privada, de `alba.souto`), `breixo.costa` en
«Paradas polos paseos do norte» de `xoel.varela` y `alba.souto` en «Para probar con bo tempo» de `noa.rei`.

### Usuarios

- `GET /users/search?q=texto&page=0&size=12` busca por usuario, alcume, nombre o apellidos.
- `GET /users/{id}/profile` muestra la ficha, las valoraciones, las listas visibles y los bancos que le gustan a esa
  cuenta; las listas privadas solo aparecen en el perfil propio. Con `includeReviews=false` no incluye las
  valoraciones, que se piden aparte con `GET /users/{id}/reviews?page=0` (cinco por página, las más recientes
  primero).
- `PATCH /users/{id}` edita campos sueltos y `PUT /users/{id}` reemplaza todos los datos editables.
- `PUT /users/{id}/avatar` sube la foto de perfil en un campo multipart `photo` (JPEG o PNG, hasta 2 MB y
  2048 × 2048); `DELETE` la retira.

### Eventos y tiempo real (SSE)

Los servicios no llaman directamente a los efectos secundarios: publican **eventos de dominio** (records en pasado del
paquete `event`) y otros componentes reaccionan después del commit (`@TransactionalEventListener(AFTER_COMMIT)`). Si
la transacción hace rollback, no se recalcula ni se emite nada. El flujo completo está en
[docs/ARQUITECTURA.md](docs/ARQUITECTURA.md#valorar-un-banco).

| Evento | Lo publica | Cuándo |
|---|---|---|
| `BenchCreatedEvent` | `BenchService.addBench` | alta de un banco |
| `BenchLikedEvent` / `BenchUnlikedEvent` | `likeBench` / `unlikeBench` | solo si el voto cambia |
| `ReviewCreatedEvent` / `ReviewChangedEvent` / `ReviewDeletedEvent` | `ValoracionService` | alta, edición y borrado de una valoración |
| `BenchRatingUpdatedEvent` | `RatingUpdater` | tras recalcular la media de un banco |

- **Estadísticas con consistencia eventual.** `RatingUpdater` recalcula `averageMark` y `reviewCount` en segundo
  plano (`@Async`, transacción nueva) con un agregado sobre las valoraciones, no sumando o restando: repetir o
  reordenar eventos da el mismo resultado. La respuesta del `POST` no espera al recálculo.
- **Tareas programadas.** `RatingUpdater.reconcileAllRatings` se ejecuta cada día a las 03:00 (`Europe/Madrid`) y al
  arrancar, y corrige las medias desincronizadas por si se perdió algún evento. Otras tareas `@Scheduled`: la
  limpieza horaria de refresh tokens caducados y el latido SSE cada 25 s.
- **Pools de hilos** (`application.properties`): `@Async` usa `spring.task.execution.pool.*` (de 4 a 16 hilos, cola de
  500; al parar espera hasta 10 s a las tareas pendientes) y `@Scheduled` un pool de 3 hilos. Los hilos virtuales están
  desactivados a propósito, porque con ellos Spring Boot ignora estos pools.
- **Stream SSE.** `GET /events` (`text/event-stream`, requiere JWT) envía `conectado`, `banco-creado`,
  `valoracion-creada`, `valoracion-modificada`, `valoracion-borrada`, `like` y `media-actualizada`, con un JSON pequeño
  solo con datos públicos (nunca comentarios). La respuesta no se guarda en búferes (`X-Accel-Buffering: no`) y la
  conexión se cierra a los 30 minutos (`benchmarks.events.timeout`). Como `EventSource` no permite enviar la cabecera
  `Authorization`, la web abre el stream con `fetch()`, lo interpreta a mano y reconecta con espera exponencial
  (1 s → 30 s), renovando el JWT si recibe `401`.

```bash
curl -N -H "Authorization: Bearer $TOKEN" http://localhost:18080/events
# en otra terminal, crea una valoración y verás:
#   event:valoracion-creada   data:{"benchID":3,"reviewId":41,"mark":8,"userID":"user"}
#   event:media-actualizada   data:{"benchID":3,"averageMark":7.33,"reviewCount":3}
```

### Acceso para agentes de IA (MCP)

Además de REST, la aplicación expone un servidor **MCP (Model Context Protocol)** para que agentes de IA (Claude, MCP
Inspector, etc.) usen el servicio. Es otro adaptador de entrada (`mcp/BenchMcpAdapter`) que delega en los mismos
servicios que los controladores REST, hecho con Spring AI MCP Server (`spring-ai-starter-mcp-server-webmvc`) y las
anotaciones `@McpTool`, `@McpResource` y `@McpPrompt`.

- **Endpoint**: `POST http://localhost:18080/mcp`, con transporte HTTP *stateless* (JSON-RPC 2.0 sobre Streamable
  HTTP sin sesión): cada petición es independiente, como en REST. Las peticiones llevan
  `Accept: application/json, text/event-stream`.
- **Seguridad**: `/mcp` pasa por la misma cadena de seguridad que REST y necesita el mismo JWT; sin él responde `401`.
  Las herramientas se ejecutan en el hilo de la petición, así que el usuario del JWT está en el `SecurityContext`:
  el `@PreAuthorize("hasAnyRole('USER','ADMIN')")` del adaptador se aplica igual que en los controladores y
  `valorar_banco` crea la valoración en nombre de ese usuario, nunca de un argumento enviado por el agente.
- **Contrato**: las descripciones (en gallego) forman parte del contrato que lee el modelo. Los parámetros se validan
  de forma estricta (rangos, enteros sin decimales, parámetros desconocidos) y los errores vuelven como resultado
  `isError: true` con una explicación para que el agente se corrija. Solo se devuelven datos públicos.

| Primitiva | Nombre | Qué hace |
|---|---|---|
| Tool (lectura) | `buscar_bancos` | Busca por texto (`texto`) o tipo (`tipo`), paginado (`paxina`, `tamano` 1-20). |
| Tool (lectura) | `detalle_banco` | Ficha de un banco (`bancoId`): datos, propietario, número de valoraciones y las 3 últimas. |
| Tool (lectura) | `valoracions_dun_banco` | Valoraciones de un banco, de las más recientes a las más antiguas, paginadas. |
| Tool (lectura) | `mellores_bancos` | Ranking por `criterio` = `valoracions` o `gustos`, con `tipo` opcional. |
| Tool (escritura) | `valorar_banco` | Crea una valoración (`bancoId`, `nota` entera 0-10, `comentario` opcional). Su descripción obliga al agente a pedir confirmación al usuario. |
| Resource | `bancos://normas-valoracion` | Escala de notas y normas para valorar (Markdown). |
| Prompt | `recomendar_banco` | Flujo guiado para recomendar un banco según `preferencias` (y `tipo` opcional). |

Conectar un cliente (con el `TOKEN` obtenido en [Autenticación](#autenticación); dura 15 minutos):

- **MCP Inspector**: `npx @modelcontextprotocol/inspector`, *Transport Type* = `Streamable HTTP`, URL
  `http://localhost:18080/mcp` y, en *Authentication*, la cabecera `Authorization` con el valor `Bearer <token>`.
- **Claude Code**:
  `claude mcp add --transport http benchmarks http://localhost:18080/mcp --header "Authorization: Bearer $TOKEN"`
- **Claude Desktop** (`claude_desktop_config.json`, a través del puente `mcp-remote`):

```json
{
  "mcpServers": {
    "benchmarks": {
      "command": "npx",
      "args": ["-y", "mcp-remote", "http://localhost:18080/mcp", "--header", "Authorization:${AUTH_HEADER}"],
      "env": { "AUTH_HEADER": "Bearer <token>" }
    }
  }
}
```

- **A mano con curl** (lo mismo que hace un cliente MCP: `initialize` → `tools/list` → `tools/call`):

```bash
curl -s http://localhost:18080/mcp -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"buscar_bancos","arguments":{"texto":"wood","tamano":3}}}'
```

`McpIntegrationTest` prueba el flujo completo, con un cliente JSON-RPC hecho a mano y con el cliente oficial del MCP
Java SDK.

## Pruebas

```bash
./gradlew test                 # tests unitarios y de integración (necesitan Docker: usan Testcontainers)
scripts/smoke-test.sh          # comprueba los flujos principales contra una aplicación en marcha (bash, curl y jq)
```

`scripts/smoke-test.sh` usa `http://localhost:18080` por defecto (`BASE_URL=https://... scripts/smoke-test.sh` para
otra dirección). Con `--jar` genera el jar con `bootJar`, lo arranca en el puerto 18081 (o `PORT`) y lo prueba, lo
que comprueba también que el jar ejecutable arranca (necesita PostgreSQL en marcha: `docker compose up -d`). Termina
con un código distinto de 0 si falla alguna comprobación.

## Producción

1. Genera el jar ejecutable: `./gradlew bootJar` (queda en `build/libs/rest-demo-0.0.1-SNAPSHOT.jar`).
2. Prepara un PostgreSQL. El esquema se crea y actualiza al arrancar (`spring.jpa.generate-ddl`).
3. Genera un almacén de claves propio para firmar los JWT (no uses el `keys.p12` de desarrollo), por ejemplo:
   `keytool -genkeypair -alias jwt -keyalg Ed25519 -storetype PKCS12 -keystore /etc/benchmarks/keys.p12 -validity 3650 -dname "CN=BenchMarks"`
4. Arranca con Java 25 y las variables de entorno:

```bash
export SPRING_PROFILES_ACTIVE=prod
export DB_URL=jdbc:postgresql://db.example.org:5432/benchmarks
export DB_USERNAME=benchmarks
export DB_PASSWORD='...'
export KEYSTORE_LOCATION=file:/etc/benchmarks/keys.p12
export KEYSTORE_PASSWORD='...'
export JWT_KEY_ALIAS=jwt
export JWT_KEY_PASSWORD='...'
export SERVER_PORT=18080                  # opcional
export GOOGLE_MAPS_API_KEY='...'          # opcional (sin ella, Leaflet + OpenStreetMap)
java -jar build/libs/rest-demo-0.0.1-SNAPSHOT.jar
```

| Variable | Valor por defecto (solo desarrollo) |
|---|---|
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | `jdbc:postgresql://localhost:15432/benchMarks` / `admin` / `admin` |
| `KEYSTORE_LOCATION` | `classpath:keys.p12` |
| `KEYSTORE_PASSWORD` / `JWT_KEY_ALIAS` / `JWT_KEY_PASSWORD` | `123456789` / `jwt` / `123456789` |
| `GOOGLE_MAPS_API_KEY` | vacía |
| `BENCHMARKS_GOOGLE_ENABLED` / `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | `false` / — / — |

Notas:

- El perfil `prod` solo carga roles y permisos (`auth.sql`): no crea los usuarios de prueba ni los datos de ejemplo.
  Para dar el rol de administrador a una cuenta registrada:
  `INSERT INTO user_roles(user_id, role) VALUES ('<usuario>', 'ADMIN');`.
- Publica la aplicación detrás de un proxy inverso con HTTPS: en `prod` la cookie de refresh es `Secure` y se
  respetan las cabeceras `X-Forwarded-*` del proxy.
- `GET /actuator/health` es público y sirve como comprobación de vida.
- El tamaño máximo de una petición es 4 MB (`benchmarks.max-request-size`; más grande, `413`) y las respuestas de
  texto van comprimidas con gzip.
