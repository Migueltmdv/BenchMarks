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

La interfaz sirve sus estilos en local. Si cambias clases de Tailwind en el HTML o JavaScript, regenera la hoja con `npx tailwindcss@3.4.17 --content './src/main/resources/static/**/*.{html,js}' --output src/main/resources/static/tailwind.css`.

## Usar la API

- Base: `http://localhost:18080`
- Documentación: `http://localhost:18080/docs/swagger` (o `/docs/scalar`)
- Usuarios de prueba: `user` / `1234` (rol USER) y `admin` / `1234` (rol ADMIN)
- Perfiles con reseñas, favoritos y listas: `alba.souto`, `xoel.varela`, `iria.pazos` y otros 13 usuarios. Todos usan la contraseña `1234`.

`POST /auth/login` con `{"username": "user", "password": "1234"}` devuelve el token en la cabecera
`Authorization`; envíalo como `Authorization: Bearer <token>` en el resto de peticiones.

| Recurso | Rutas |
|---|---|
| Autenticación | `/auth/login`, `/auth/register`, `/auth/refresh`, `/auth/logout` |
| Bancos | `/benches`, `/benches/cursor`, `/benches/{id}`, `POST /benches/{id}/like` |
| Listas | `/bench-lists`, `/bench-lists/{id}`, `/bench-lists/mine`, `/bench-lists/saved`, `/bench-lists/public` |
| Valoraciones | `/valoraciones`, `/valoraciones/{id}` |
| Fotos | `/photos`, `/photos/{id}` |
| Usuarios | `/users`, `/users/{id}`, `/users/search`, `/users/{id}/profile`, `/users/{id}/avatar` |

Las modificaciones parciales (`PATCH`) usan JSON Patch (`Content-Type: application/json-patch+json`).

### Paginación por cursor de bancos

`GET /benches/cursor?limit=20` devuelve los primeros bancos por `benchID` ascendente en `data`.
Si quedan resultados, usa el `nextCursor` de la respuesta en la siguiente petición, por ejemplo
`GET /benches/cursor?limit=20&cursor=42`. Al llegar al final, `nextCursor` vale `null`.
El límite admite de 1 a 100 bancos y su valor por defecto es 20.

### Listas de bancos

Cada perfil de ejemplo empieza con una lista pública y una privada. Los perfiles también tienen listas públicas de otras cuentas guardadas.

- `POST /bench-lists` crea una lista con `{"name":"Bancos con vistas","publicList":true}`. Incluye `benchId` para crearla con un banco.
- `PUT /bench-lists/{id}/benches/{benchId}` añade un banco a una lista propia. `DELETE` en la misma ruta lo quita.
- `PUT /bench-lists/{id}/saved` guarda una referencia a la lista pública de otro usuario. `DELETE` en la misma ruta quita la referencia.
- `PATCH /bench-lists/{id}` permite al propietario editar el nombre y la visibilidad con `Content-Type: application/json-patch+json`. Por ejemplo, `[{"op":"replace","path":"/publicList","value":false}]` la hace privada y elimina las referencias guardadas por otros usuarios.
- `DELETE /bench-lists/{id}` elimina una lista propia.

### Usuarios y «me gusta»

- `POST /benches/{id}/like` registra un voto por cuenta. Repetir la petición devuelve el banco sin sumar otro voto. `GET /benches/liked` devuelve los IDs votados por la cuenta activa.
- `GET /users/search?q=nome&page=0&size=12` busca por usuario, alcume, nombre o apellidos.
- `GET /users/{id}/profile` muestra la ficha, las valoraciones, las listas visibles y los bancos que le gustan a esa cuenta. Las listas privadas solo se incluyen en el perfil propio.
- `PUT /users/{id}` permite editar la descripción. Para subir la foto, usa `PUT /users/{id}/avatar` con un campo multipart `photo` (JPG o PNG, hasta 2 MB y 2048 × 2048). `DELETE /users/{id}/avatar` retira la foto.
