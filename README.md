# BenchMarks

API REST para valorar bancos públicos: bancos, valoraciones, fotos y usuarios, con autenticación JWT.

## Requisitos

- **JDK 17 o superior** para lanzar Gradle. El proyecto compila con Java 25; si no lo tienes, Gradle lo descarga solo.
- **Docker** (Docker Desktop abierto). Postgres y Redis se levantan automáticamente desde `compose.yaml`.
- Puertos libres: `18080` (API), `15432` (Postgres) y `6379` (Redis).

## Ejecutar

```bash
./gradlew bootRun        # en Windows: gradlew.bat bootRun
```

Al arrancar se levantan los contenedores. Los datos de prueba de `src/main/resources/sql` se cargan una vez por base de datos.

Con la base de desarrollo inicializada, ejecuta `bash scripts/seed-bench-photos.sh` para añadir 160 bancos de ejemplo con fotos JPEG guardadas en PostgreSQL. El script reutiliza 16 imágenes del catálogo en diez zonas de Galicia con coordenadas de demostración. Ejecutarlo de nuevo no crea duplicados.

La interfaz sirve sus estilos en local. Si cambias clases de Tailwind en el HTML o JavaScript, regenera la hoja con `npx tailwindcss@3.4.17 --content './src/main/resources/static/**/*.{html,js}' --output src/main/resources/static/tailwind.css`.

## Usar la API

- Base: `http://localhost:18080`
- Documentación: `http://localhost:18080/docs/swagger` (o `/docs/scalar`)
- Usuarios de prueba: `user` / `1234` (rol USER) y `admin` / `1234` (rol ADMIN)
- Perfiles con reseñas, favoritos y listas: `alba.souto`, `xoel.varela`, `iria.pazos` y otros 13 usuarios. Todos usan la contraseña `1234`.

`POST /auth/login` con `{"userID": "user", "password": "1234"}` (también vale `username`) devuelve el token
en la cabecera `Authorization`; envíalo como `Authorization: Bearer <token>` en el resto de peticiones.
El JWT dura 15 minutos. El login deja además un refresh token (7 días) en una cookie `HttpOnly` limitada a `/auth`:
`POST /auth/refresh` sin cuerpo ni JWT devuelve un JWT nuevo en `Authorization` y rota la cookie, y
`POST /auth/logout` invalida la sesión y borra la cookie (funciona aunque el JWT haya caducado).

Para registrarse (`POST /auth/register`) el usuario debe tener de 3 a 30 letras, números, `.`, `_` o `-`, y la
contraseña al menos 8 caracteres con una mayúscula y un número.

### Iniciar sesión con Google

1. En Google Cloud, configura la pantalla de consentimiento y crea un cliente OAuth de tipo **Aplicación web**. Si la aplicación está en modo de prueba, añade las cuentas que usarás para probarla.
2. Autoriza `http://localhost:18080/login/oauth2/code/google` como URI de redirección. Para producción, registra `https://TU_DOMINIO/login/oauth2/code/google` con el dominio real. La URL debe coincidir con la que usa el navegador.
3. En local, ejecuta el script desde la raíz del proyecto. Introduce el ID y el secreto de cliente cuando los pida. El secreto se lee sin mostrarlo y las credenciales se pasan a Gradle mediante variables de entorno.

```bash
bash scripts/boot-with-google.sh
```

En producción, configura `BENCHMARKS_GOOGLE_ENABLED=true`, `GOOGLE_CLIENT_ID` y `GOOGLE_CLIENT_SECRET` en el entorno del servicio antes de arrancar el JAR.

Al activar la opción, aparece **Continuar con Google** en el acceso. El primer acceso pide un nombre de usuario de BenchMarks. Si ya tienes una cuenta local, entra en ella y usa **Vincular Google** en el perfil para conservar tus listas y valoraciones.

Spring Security verifica la respuesta de Google y guarda temporalmente la identidad verificada durante la vuelta al navegador. PostgreSQL vincula el identificador estable de Google (`sub`) con el usuario de BenchMarks. `POST /auth/google/complete` devuelve el JWT propio y la cookie de renovación habitual. `POST /auth/google/link` requiere el JWT de la cuenta local. Conserva el secreto en el entorno de ejecución.

| Recurso | Rutas |
|---|---|
| Autenticación | `/auth/login`, `/auth/register`, `/auth/refresh`, `/auth/logout` |
| Bancos | `/benches`, `/benches/cursor`, `/benches/{id}`, `PUT`/`DELETE /benches/{id}/like`, `/benches/{id}/favorite` |
| Listas | `/bench-lists`, `/bench-lists/{id}`, `/bench-lists/mine`, `/bench-lists/saved`, `/bench-lists/public` |
| Valoraciones | `/valoraciones`, `/valoraciones/{id}` |
| Fotos | `/photos`, `/photos/{id}`, `/photos/{id}/image` (pública) |
| Usuarios | `/users`, `/users/{id}`, `/users/search`, `/users/{id}/profile`, `/users/{id}/avatar` |

Las modificaciones parciales (`PATCH`) usan JSON Patch (`Content-Type: application/json-patch+json`).
En `src/test/queries.http` hay una petición de ejemplo por endpoint.

### Permisos

- Sin JWT válido (falta, caducó o no es válido) la API responde `401` con `WWW-Authenticate: Bearer`.
  Con JWT pero sin permiso para la operación, `403`.
- Cada banco tiene un propietario (`owner`, quien lo dio de alta). Solo él o un ADMIN pueden editarlo o borrarlo.
- Las valoraciones las editan o borran su autor o un ADMIN; las fotos, quien las subió o un ADMIN.
- `POST /photos` recibe la imagen en Base64 (`data`). Solo admite JPEG o PNG reales, de hasta 2 MB y 4096 × 4096 píxeles.
  Una foto que todavía usa un banco o una valoración no se puede borrar (`409`).

### Errores

Todos los errores siguen el formato Problem Details (RFC 9457), con `Content-Type: application/problem+json`:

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

`detail` es un mensaje corto en gallego para mostrar en la interfaz y `errors` (solo en validaciones) indica el
mensaje de cada campo. Las respuestas nunca incluyen trazas ni datos internos: los errores inesperados devuelven un
`500` genérico y la traza solo queda en el log.

### Paginación por cursor de bancos

`GET /benches/cursor?limit=20` devuelve los primeros bancos por `benchID` ascendente en `data`.
Si quedan resultados, usa el `nextCursor` de la respuesta en la siguiente petición, por ejemplo
`GET /benches/cursor?limit=20&cursor=42`. Al llegar al final, `nextCursor` vale `null`.
El límite admite de 1 a 100 bancos y su valor por defecto es 20.

### Cachés del catálogo

BenchMarks usa Caffeine en memoria por instancia para los DTO de bancos. Cada detalle se guarda hasta 2 minutos, con un máximo de 1.000 entradas. Las tres primeras páginas sin filtros de `GET /benches` se guardan hasta 30 segundos, con un máximo de 64 entradas. La clave de cada página incluye su número, tamaño y ordenación.

Las escrituras invalidan las entradas afectadas tras confirmar la transacción. Los cambios de banco o de «me gusta» invalidan el detalle y el listado correspondiente. Los cambios de metadatos de fotos y el borrado de cuentas pueden afectar a varios bancos. Las altas y bajas de valoraciones invalidan el listado, ya que pueden alterar el orden `sort=-reviews`.

`GET /benches/{id}` devuelve `ETag` y `Cache-Control: no-cache, private`. Con un JWT válido, el cliente puede enviar `If-None-Match` con el `ETag` anterior y recibir `304 Not Modified` sin cuerpo si el detalle sigue igual. PostgreSQL conserva los datos y Redis sigue gestionando los usos de autenticación existentes.

### Listas de bancos

Cada perfil de ejemplo empieza con una lista pública y una privada. Los perfiles también tienen listas públicas de otras cuentas guardadas.

- `GET /bench-lists/page?scope=public&sort=recent&q=vistas` busca por nombre dentro de las listas visibles y devuelve una página de resultados.
- `POST /bench-lists` crea una lista con `{"name":"Bancos con vistas","publicList":true}`. Incluye `benchId` para crearla con un banco.
- `PUT /bench-lists/{id}/benches/{benchId}` añade un banco a una lista propia. `DELETE` en la misma ruta lo quita.
- `PUT /bench-lists/{id}/saved` guarda una referencia a la lista pública de otro usuario. `DELETE` en la misma ruta quita la referencia.
- `PATCH /bench-lists/{id}` permite al propietario editar el nombre y la visibilidad con `Content-Type: application/json-patch+json`. Por ejemplo, `[{"op":"replace","path":"/publicList","value":false}]` la hace privada y elimina las referencias guardadas por otros usuarios.
- `DELETE /bench-lists/{id}` elimina una lista propia.

### Usuarios y «me gusta»

- `PUT /benches/{id}/like` registra un voto por cuenta y `DELETE /benches/{id}/like` lo retira. Las dos son idempotentes y devuelven el banco con el contador `likes` actualizado. `POST` sigue funcionando como alias de `PUT`. `GET /benches/liked` devuelve los IDs votados por la cuenta activa.
- `GET /users/search?q=nome&page=0&size=12` busca por usuario, alcume, nombre o apellidos.
- `GET /users/{id}/profile` muestra la ficha, las valoraciones, las listas visibles y los bancos que le gustan a esa cuenta. Las listas privadas solo se incluyen en el perfil propio.
- `GET /users/{id}/reviews?page=0` devuelve cinco valoraciones por página, empezando por las más recientes. La ficha admite `includeReviews=false` para cargar las valoraciones con esa ruta aparte.
- `PUT /users/{id}` permite editar la descripción. Para subir la foto, usa `PUT /users/{id}/avatar` con un campo multipart `photo` (JPG o PNG, hasta 2 MB y 2048 × 2048). `DELETE /users/{id}/avatar` retira la foto.

## Pruebas

```bash
./gradlew test                 # tests unitarios y de integración (necesitan Docker: usan Testcontainers)
scripts/smoke-test.sh          # comprueba los flujos principales contra una app en marcha (bash, curl y jq)
```

`scripts/smoke-test.sh` usa `http://localhost:18080` por defecto; se puede cambiar con `BASE_URL=https://... scripts/smoke-test.sh`.
Con `scripts/smoke-test.sh --jar` genera el jar con `bootJar`, lo arranca en el puerto 18081 (o `PORT`) y lo prueba, lo que
comprueba también que el jar ejecutable arranca (necesita PostgreSQL y Redis en marcha: `docker compose up -d`).
Termina con código distinto de 0 si falla alguna comprobación.

## Producción

1. Genera el jar ejecutable: `./gradlew bootJar` (queda en `build/libs/rest-demo-0.0.1-SNAPSHOT.jar`).
2. Prepara un PostgreSQL y un Redis externos. El esquema se crea y actualiza solo al arrancar (`spring.jpa.generate-ddl`).
3. Genera un almacén de claves propio para firmar los JWT (no uses el `keys.p12` de desarrollo), por ejemplo:
   `keytool -genkeypair -alias jwt -keyalg Ed25519 -storetype PKCS12 -keystore /etc/benchmarks/keys.p12 -validity 3650 -dname "CN=BenchMarks"`
4. Arranca con Java 25 y las variables de entorno:

```bash
export SPRING_PROFILES_ACTIVE=prod
export DB_URL=jdbc:postgresql://db.example.org:5432/benchmarks
export DB_USERNAME=benchmarks
export DB_PASSWORD='...'
export REDIS_HOST=redis.example.org
export REDIS_PORT=6379
export SPRING_DATA_REDIS_PASSWORD='...'   # si Redis tiene contraseña
export KEYSTORE_LOCATION=file:/etc/benchmarks/keys.p12
export KEYSTORE_PASSWORD='...'
export JWT_KEY_ALIAS=jwt
export JWT_KEY_PASSWORD='...'
export SERVER_PORT=18080                  # opcional
java -jar build/libs/rest-demo-0.0.1-SNAPSHOT.jar
```

| Variable | Valor por defecto (solo desarrollo) |
|---|---|
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | `jdbc:postgresql://localhost:15432/benchMarks` / `admin` / `admin` |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` |
| `KEYSTORE_LOCATION` | `classpath:keys.p12` |
| `KEYSTORE_PASSWORD` / `JWT_KEY_ALIAS` / `JWT_KEY_PASSWORD` | `123456789` / `jwt` / `123456789` |

Notas:

- El perfil `prod` solo carga roles y permisos (`auth.sql`): no crea los usuarios de prueba (contraseña `1234`) ni los datos
  de ejemplo. Para dar el rol de administrador a una cuenta registrada:
  `INSERT INTO user_roles(user_id, role) VALUES ('<usuario>', 'ADMIN');`. Sin el perfil `prod` se cargan los datos de demostración.
- Publica la app detrás de un proxy inverso con HTTPS: la cookie de refresh es `Secure` y el perfil `prod` confía en las
  cabeceras `X-Forwarded-*` del proxy.
- `GET /actuator/health` es público y sirve como comprobación de vida.
- El tamaño máximo de una petición es 4 MB (`benchmarks.max-request-size`); las respuestas de texto van comprimidas.
