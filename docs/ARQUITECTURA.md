# Arquitectura de BenchMarks

BenchMarks es una API para descubrir, valorar y guardar bancos públicos, con un cliente web propio.
Es un monolito modular en Spring Boot: una sola aplicación y una sola base de datos, organizada en capas y
con varios adaptadores de entrada sobre los mismos servicios de dominio. Este documento explica cómo está
montada y dónde se aplica cada tema de la asignatura. El uso de la API está en el [README](../README.md).

## Vista general

```mermaid
flowchart LR
    subgraph Clientes
        web[Cliente web<br/>static/index.html, *.js]
        http[Clientes HTTP<br/>curl, Swagger, Scalar]
        agent[Agentes de IA<br/>MCP Inspector, Claude]
    end

    subgraph BenchMarks [Aplicación Spring Boot]
        direction TB
        sec[RequestSizeLimitFilter → SecurityFilterChain<br/>JWTFilter · RateLimitingFilter · @PreAuthorize]
        rest[REST<br/>controller/*]
        sse[SSE<br/>EventStreamController]
        mcp[MCP<br/>mcp/BenchMcpAdapter]
        svc[Servicios de dominio<br/>service/* · shade/*]
        ev[Eventos de dominio<br/>event/*]
        repo[Repositorios JPA<br/>repository/*]
        cache[(Caffeine<br/>benchDetails · benchCatalog · weather)]
    end

    db[(PostgreSQL)]
    meteo[Open-Meteo]
    oauth[Google OAuth / OIDC]
    maps[Google Maps o Leaflet + OSM]

    web & http --> sec --> rest --> svc
    web --> sec --> sse
    agent --> sec --> mcp --> svc
    svc --> repo --> db
    svc <--> cache
    svc -- publishEvent --> ev
    ev -- AFTER_COMMIT --> sse
    ev -- "@Async" --> repo
    svc -- "@Retryable · @ConcurrencyLimit · circuit breaker" --> meteo
    sec <-.-> oauth
    web -.-> maps
```

### Capas

| Capa | Paquete | Responsabilidad |
|---|---|---|
| Adaptadores de entrada | `controller`, `controller/hal`, `mcp`, `converter` | Traducen HTTP (REST y SSE) o MCP a llamadas de servicio y montan las representaciones HAL, GeoJSON o KML. No contienen reglas de negocio. |
| Seguridad y límites | `configuration/SecurityConfiguration`, `filter`, `interceptor`, `security` | Autentican el JWT, dan permisos de lectura al visitante anónimo, aplican permisos `recurso:acción`, limitan peticiones y tamaño. |
| Servicios | `service`, `shade` | Reglas de negocio, transacciones, cachés, publicación de eventos. |
| Eventos | `event` | Reacciones desacopladas: recálculo de medias, stream en directo, tarea nocturna. |
| Persistencia | `repository`, `model/entity` | JPA, consultas dinámicas (Specifications, Query by Example), agregados. |
| Contrato | `model/dto` | Representaciones que viajan por la red; nunca se exponen entidades. |

Todos los adaptadores llaman a los mismos servicios. Por eso una valoración creada por un agente por MCP
cumple las mismas reglas que una creada por REST: validación, una valoración por usuario y banco, y
autorización con el usuario del JWT.

## Temas de la asignatura en el código

| Tema | Dónde | Qué se hace |
|---|---|---|
| Diseño REST (T3) | `controller/*` | Recursos en plural, subrecursos (`/benches/{id}/like`, `/bench-lists/{id}/members/{userId}`), verbos con su semántica (PUT idempotente, PATCH parcial), 201 + `Location`, 204, 304, 401/403, 404, 406, 409, 412, 413, 422, 429 y 503. |
| Hipermedia (HATEOAS) | `controller/hal/*` | Respuestas HAL (`_links`, `_embedded`, `page`) con Spring HATEOAS; la paginación se navega con `first`/`prev`/`next`/`last` y el cursor con `next`. |
| JPA (p02) | `model/entity/*`, `repository/*` | Relaciones LAZY, `@EntityGraph` contra N+1, carga por lotes, y los bytes de las fotos en una entidad aparte (`PhotoImage`, misma tabla) para no cargarlos en los listados. |
| Consultas dinámicas (p03) | `repository/BenchSpecifications`, `ValoracionService.getValoraciones` | Filtros combinables con Specifications (texto, tipo, cercanía, «me gusta») y Query by Example. |
| Paginación (p04) | `BenchController`, `controller/SortParameters`, `BenchCursorPage` | Paginación por páginas y por cursor, con orden estable y lista blanca de campos ordenables (`400` con cualquier otro). |
| PATCH (p06) | `gal.usc.etse.es.utils.patch`, servicios | JSON Patch (RFC 6902) con lista de rutas modificables por recurso (`422` fuera de ella) y validación del resultado. |
| Validación (p07) | `model/dto/*`, `ValidationMessages.properties` | Bean Validation con grupos; mensajes en gallego. |
| Errores (p08) | `controller/ErrorController` | Problem Details (RFC 9457) en todas las respuestas de error, también las de seguridad y rate limiting. |
| Códigos y cabeceras (p09) | controladores, `controller/ETags`, `ErrorController` | `ETag` con `If-None-Match` (304) e `If-Match` (412, concurrencia optimista en `PATCH`/`DELETE`), `Cache-Control`, `Vary`, `Retry-After`, `WWW-Authenticate`, negociación de contenido (HAL/JSON, GeoJSON/KML, 406). |
| Jackson (p10) | `model/dto/User`, `Valoracion.Author` | Vistas y DTO reducidos: la contraseña nunca sale y la fecha de nacimiento solo la ven su dueño y los ADMIN. |
| Asíncrono y programado (p11) | `event/RatingUpdater`, `event/LiveEventBroadcaster`, `application.properties` | `@Async` con pool propio, `@Scheduled(cron)` nocturno, reconciliación al arrancar y latido SSE. |
| Versionado (p12) | `configuration/APIConfiguration`, `BenchController`, `BenchV2` | Versionado nativo de Spring Framework 7 por cabecera `API-Version`, `?version=` o `Accept: ...;v=`. `GET /benches/{id}` tiene la `1.0` (`cords` como texto) y la `2.0` (`location` numérica); la `1.0` responde con `Deprecation`, `Sunset` y `Link rel="sunset"`. |
| Cachés (p13) | `configuration/CacheConfiguration`, `BenchService`, `shade/WeatherService` | Caffeine con TTL por caché (`benchDetails`, `benchCatalog`, `weather`) e invalidación tras el commit. |
| Transacciones (p14) | servicios, `RatingUpdater` | `readOnly` a nivel de clase, escrituras explícitas, bloqueo de fila al comprobar `If-Match`, `REQUIRES_NEW` en el recálculo asíncrono. |
| Eventos (p15) | `event/*` | Eventos de dominio en pasado, `@TransactionalEventListener(AFTER_COMMIT)`: si hay rollback no se emite nada. |
| OpenAPI (p16) | `configuration/OASConfiguration`, anotaciones | Contrato en `/docs/oas`, interfaz en `/docs/swagger` y `/docs/scalar`; cada operación documenta sus códigos reales y su seguridad (pública, JWT opcional, JWT o cookie de refresh). |
| Autenticación y autorización (p17) | `AuthenticationService`, `filter/JWTFilter`, `SecurityConfiguration`, `security/AccessControl`, `sql/auth.sql` | JWT de 15 min firmado con Ed25519 + refresh token rotatorio en cookie `HttpOnly` (hash en BD), permisos `recurso:acción` por rol con jerarquía, y usuario anónimo con permisos de solo lectura para navegar sin cuenta. |
| OAuth / OIDC (p18) | `configuration/GoogleLoginConfiguration`, `AuthenticationController` | Inicio de sesión con Google (OIDC) vinculado a una cuenta local; después la API emite su propio JWT. |
| MCP y SSE (p19) | `mcp/BenchMcpAdapter`, `controller/EventStreamController` | Dos capas de acceso además de REST: MCP para agentes de IA y SSE para el tiempo real. No se usa gRPC. |
| Resiliencia (p20) | `shade/*`, `AuthenticationService.login` | `@Retryable` con backoff y jitter solo para errores transitorios, `@ConcurrencyLimit(REJECT)` → 503, circuit breaker y respuesta degradada. |
| Rate limiting (p21) | `filter/RateLimitingFilter`, `interceptor/RateLimitingInterceptor`, `service/RateLimitingService` | Token bucket (Bucket4j) por usuario o IP, cuota diaria, límites por endpoint con `@RateLimited`. |

## Flujos principales

### Valorar un banco

1. `POST /valoraciones` pasa por el `JWTFilter` (usuario), el `RateLimitingFilter` (cubo del usuario) y
   `@PreAuthorize("hasAuthority('reviews:create')")`.
2. `ValoracionService.addValoracion` comprueba que no exista ya una valoración de ese usuario para ese
   banco (`409` con `Location` de la existente), guarda y publica `ReviewCreatedEvent`.
3. Tras el commit, `RatingUpdater` (asíncrono, transacción nueva) recalcula `averageMark` y `reviewCount`
   con una consulta de agregado, invalida las cachés y publica `BenchRatingUpdatedEvent`.
4. `LiveEventBroadcaster` envía `valoracion-creada` y `media-actualizada` a los clientes conectados a
   `GET /events`. El cliente web actualiza la nota sin recargar.

Si la transacción falla, el evento se descarta: ni se recalcula nada ni se emite nada.

### Navegar sin cuenta

Una petición sin `Authorization` llega a los controladores con un usuario anónimo que solo tiene permisos de
lectura (`SecurityConfiguration.ANONYMOUS_AUTHORITIES`), así que los mismos `@PreAuthorize("hasAuthority('x:read')")`
valen para visitantes y usuarios. Las rutas que dependen de la cuenta activa (`/benches/liked`, `/bench-lists/mine`…)
exigen JWT, y los servicios reciben un usuario `null` que no es propietario ni colaborador de nada. Si llega un JWT
caducado o falso, la API responde `401` en lugar de tratar la petición como anónima, para que el cliente lo renueve.

### Editar sin pisar cambios ajenos

`GET /benches/{id}` devuelve un `ETag` (MD5 de la representación). El cliente lo envía en `If-Match` al hacer
`PATCH` o `DELETE`; el servicio bloquea la fila, compara el `ETag` actual dentro de la transacción y, si no coincide,
responde `412` sin modificar nada. Con `If-None-Match`, el mismo `ETag` permite responder `304` a una lectura repetida.

### Predicción de sombra

`GET /benches/{id}/shade` combina la posición del sol, calculada localmente (algoritmo de la NOAA), con la
nubosidad prevista de Open-Meteo. La llamada externa tiene timeout, reintentos solo ante errores
transitorios, límite de concurrencia y un circuit breaker. Si el servicio no responde, la respuesta se
degrada a `source=ASTRONOMICAL` en lugar de fallar.

### Listas compartidas y mapas

Una lista tiene un propietario y colaboradores (`/bench-lists/{id}/members/{userId}`). Los colaboradores
añaden y quitan bancos; solo el propietario cambia el nombre, la visibilidad o los miembros.
`GET /bench-lists/{id}/map` devuelve la lista como GeoJSON o como KML según la cabecera `Accept`. El KML se
importa directamente en Google My Maps.

## Cliente web

El cliente es una aplicación de una sola página servida por la propia aplicación desde `src/main/resources/static`,
sin frameworks ni paso de compilación de JavaScript. `index.html` contiene todas las vistas, que se muestran según la
ruta `#/…`, y carga como scripts clásicos estos módulos, que comparten funciones globales:

| Módulo | Responsabilidad |
|---|---|
| `core.js` | Base común que usan los demás: sesión y JWT, `apiFetch()`/`api()` con renovación del token y un reintento tras `401`, lectura de colecciones HAL, fotos protegidas, mensajes, diálogos, avisos para entrar cuando no hay sesión y utilidades compartidas (validación de imágenes, geolocalización, buscadores). |
| `auth.js` | Acceso, registro, inicio de sesión con Google y estado de la sesión en la cabecera. |
| `catalog.js` | Catálogo: búsqueda, filtros, orden, galería o mapa, «me gusta» y favoritos. |
| `bench-detail.js` | Ficha de un banco: foto, mapa, enlaces a Google Maps, valoraciones y sombra por horas. |
| `new-bench.js` | Alta de un banco: punto en el mapa, tipo y foto (`POST /photos` y después `POST /benches`). |
| `bench-lists.js` | Listas propias, compartidas, guardadas y públicas; colaboradores, mapa y exportación KML. |
| `user-profiles.js` | Perfil propio, perfiles públicos y búsqueda de personas. |
| `live-events.js` | Suscripción a `GET /events` con `fetch()` (porque `EventSource` no envía `Authorization`), intérprete SSE y reconexión con espera exponencial. |
| `maps.js` | Mapas sin frameworks: Google Maps JavaScript API si `GET /client-config` da una clave y, si no o si falla, Leaflet con OpenStreetMap. También el selector de punto del alta. |
| `app.js` | Rutas, tema claro u oscuro y arranque. |

Los estilos son Tailwind CSS compilado en local (`tailwind.css`) más `site.css` con los componentes propios. El
cliente usa solo la API pública documentada: cualquier otro cliente HTTP puede hacer lo mismo.

## Decisiones

- **Monolito modular, no microservicios.** El profesor pidió una API tradicional. Los adaptadores y los
  eventos están separados para que extraer un servicio (por ejemplo, el de sombra o el de estadísticas)
  no obligue a tocar el dominio.
- **Estadísticas desnormalizadas con consistencia eventual.** La media se guarda en el banco para ordenar y
  filtrar sin agregados en cada listado. Se recalcula a partir de las valoraciones, así que es idempotente,
  y una tarea nocturna corrige cualquier desajuste.
- **Imágenes en PostgreSQL.** Simplifica el despliegue de la práctica. La entidad `PhotoImage` separa los
  bytes para que los listados no los carguen.
- **Cachés locales (Caffeine).** Basta con una instancia. Con varias, el siguiente paso sería Redis.
- **JWT propio en lugar de servidor de recursos OAuth.** Google se usa para identificar al usuario y
  después la API emite su propio token, con los permisos de BenchMarks.
