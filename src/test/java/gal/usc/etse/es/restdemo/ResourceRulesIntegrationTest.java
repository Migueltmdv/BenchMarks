package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba las reglas transversales de los recursos: privacidad de los datos de usuario,
 * semántica HTTP (PUT que reemplaza y es idempotente, PATCH parcial, 409 con {@code Location}),
 * JSON Patch sobre rutas de solo lectura y autorización por permisos ({@code hasAuthority}).
 */
class ResourceRulesIntegrationTest extends IntegrationTest {
    @Autowired
    JdbcTemplate jdbc;

    private String ownerId;
    private String owner;
    private String other;
    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        ownerId = newUser();
        owner = login(ownerId, "Contrasinal1");
        other = login(newUser(), "Contrasinal1");
        admin = login("admin", "1234");
    }

    private long bench(String token, long photoId) throws Exception {
        return json(mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cords\":\"42.1,-8.1\",\"type\":\"Pedra\",\"photo\":{\"photoID\":%d}}".formatted(photoId)))
                .andExpect(status().isCreated()).andReturn()).get("benchID").asLong();
    }

    private long review(String token, long benchId, String extra) throws Exception {
        return json(mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"benchOfReview\":{\"benchID\":%d},\"mark\":7%s}".formatted(benchId, extra)))
                .andExpect(status().isCreated()).andReturn()).get("reviewId").asLong();
    }

    private void patchExpect(String path, String token, String body, int status) throws Exception {
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, token).contentType(JSON_PATCH).content(body))
                .andExpect(status().is(status));
    }

    @Test
    void aDataDeNacementoSoAVenOPropioUsuarioEOsAdmin() throws Exception {
        patchExpect("/users/" + ownerId, owner, "[{\"op\":\"replace\",\"path\":\"/birthday\",\"value\":\"1990-05-01\"}]", 200);

        mvc.perform(get("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$.birthday").value("1990-05-01"));
        mvc.perform(get("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.birthday").value("1990-05-01"));
        mvc.perform(get("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userID").value(ownerId))
                .andExpect(jsonPath("$.birthday").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist());

        // Las valoraciones solo incluyen un resumen público del autor.
        long id = review(owner, bench(owner, uploadPhoto(owner)), "");
        mvc.perform(get("/valoraciones/" + id).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(jsonPath("$.reviewer.userID").value(ownerId))
                .andExpect(jsonPath("$.reviewer.birthday").doesNotExist())
                .andExpect(jsonPath("$.reviewer.roles").doesNotExist())
                .andExpect(jsonPath("$.reviewer.password").doesNotExist());
    }

    @Test
    void putSubstitueARepresentacionEPatchSoCambiaOQueSePide() throws Exception {
        mvc.perform(put("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ana\",\"nickname\":\"ani\",\"birthday\":\"1991-01-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("ani"));
        // PUT reemplaza la representación completa: lo que no se envía queda vacío.
        mvc.perform(put("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ana\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Ana"))
                .andExpect(jsonPath("$.nickname").value(nullValue()))
                .andExpect(jsonPath("$.birthday").doesNotExist());
        mvc.perform(put("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"outro\",\"name\":\"Ana\"}"))
                .andExpect(status().isBadRequest());

        // PATCH solo cambia lo pedido; remove borra el campo.
        patchExpect("/users/" + ownerId, owner, "[{\"op\":\"replace\",\"path\":\"/location\",\"value\":\"Lugo\"}]", 200);
        mvc.perform(patch("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"remove\",\"path\":\"/name\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(nullValue()))
                .andExpect(jsonPath("$.location").value("Lugo"));
        // El userID no se puede cambiar.
        mvc.perform(patch("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/userID\",\"value\":\"outro\"}]"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("/error/patch-failed"));
        // La longitud de la descripción es una restricción de validación: da 400 con errors, no 422.
        mvc.perform(patch("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/description\",\"value\":\"" + "x".repeat(501) + "\"}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.description").exists());
    }

    @Test
    void patchDeRutasDeSoLecturaDa422() throws Exception {
        long photo = uploadPhoto(owner);
        long benchId = bench(owner, photo);
        for (String path : new String[]{"/benchID", "/likes", "/owner", "/createdAt", "/photo/resolution", "/photo/size", "/noexiste"}) {
            mvc.perform(patch("/benches/" + benchId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                            .content("[{\"op\":\"replace\",\"path\":\"" + path + "\",\"value\":1}]"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.type").value("/error/patch-failed"));
        }
        // move borra el origen, así que tampoco se permite desde una ruta de solo lectura.
        patchExpect("/benches/" + benchId, owner, "[{\"op\":\"move\",\"from\":\"/owner\",\"path\":\"/type\"}]", 422);
        // test solo lee, así que puede consultar cualquier ruta.
        patchExpect("/benches/" + benchId, owner,
                "[{\"op\":\"test\",\"path\":\"/likes\",\"value\":0},{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"Ferro\"}]", 200);
        // La foto sigue siendo obligatoria.
        mvc.perform(patch("/benches/" + benchId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"remove\",\"path\":\"/photo\"}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.photo").exists());

        long reviewId = review(owner, benchId, "");
        for (String path : new String[]{"/date", "/reviewer", "/reviewId", "/benchOfReview/benchID", "/photo/resolution"}) {
            patchExpect("/valoraciones/" + reviewId, owner, "[{\"op\":\"replace\",\"path\":\"" + path + "\",\"value\":1}]", 422);
        }

        long listId = json(mvc.perform(post("/bench-lists").header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Lista\"}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
        patchExpect("/bench-lists/" + listId, owner, "[{\"op\":\"replace\",\"path\":\"/id\",\"value\":1}]", 422);
        mvc.perform(patch("/bench-lists/" + listId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/name\",\"value\":\" \"}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").value("Indica un nome para a lista"));
        mvc.perform(patch("/bench-lists/" + listId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/name\",\"value\":\"Nova\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Nova"));
    }

    @Test
    void removeBorraOsCamposOpcionaisDaValoracionEAdataPoñaOServidor() throws Exception {
        long photo = uploadPhoto(owner);
        long benchId = bench(owner, photo);
        long reviewId = review(owner, benchId, ",\"note\":\"Ben\",\"photo\":{\"photoID\":" + photo + "},\"date\":\"2001-01-01\"");
        mvc.perform(get("/valoraciones/" + reviewId).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$.date").value(LocalDate.now().toString()))
                .andExpect(jsonPath("$.photo.photoID").value(photo));

        mvc.perform(patch("/valoraciones/" + reviewId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"remove\",\"path\":\"/note\"},{\"op\":\"remove\",\"path\":\"/photo\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note").value(nullValue()))
                .andExpect(jsonPath("$.photo").value(nullValue()));
        mvc.perform(get("/valoraciones/" + reviewId).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$.note").value(nullValue()))
                .andExpect(jsonPath("$.photo").value(nullValue()));
        // Quitar la foto de la valoración no la borra: sigue disponible en /photos.
        mvc.perform(get("/photos/" + photo).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isOk());
    }

    @Test
    void favoritoConPutIdempotenteResponde204() throws Exception {
        long benchId = bench(owner, uploadPhoto(owner));
        for (int i = 0; i < 2; i++) {
            mvc.perform(put("/benches/{id}/favorite", benchId).header(HttpHeaders.AUTHORIZATION, other))
                    .andExpect(status().isNoContent())
                    .andExpect(content().string(""));
        }
        mvc.perform(get("/benches/favorites").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(jsonPath("$[*].benchID", hasItem((int) benchId)));
        mvc.perform(post("/benches/{id}/favorite", benchId).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/benches/{id}/favorite", benchId).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isNoContent());
        mvc.perform(get("/benches/favorites").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(jsonPath("$[*].benchID", not(hasItem((int) benchId))));
        mvc.perform(put("/benches/999999/favorite").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isNotFound());
    }

    @Test
    void segundaValoracionDoMesmoBancoDa409ConLocation() throws Exception {
        long benchId = bench(owner, uploadPhoto(owner));
        long first = review(other, benchId, "");
        mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, other).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"benchOfReview\":{\"benchID\":%d},\"mark\":2}".formatted(benchId)))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.LOCATION, endsWith("/valoraciones/" + first)))
                .andExpect(jsonPath("$.type").value("/error/duplicated-review"));
        // Otro usuario sí puede valorarlo.
        review(owner, benchId, "");
    }

    @Test
    void osEndpointsEsixenOPermisoEAdminHerdaOsDeUser() throws Exception {
        // Un rol sin permisos está autenticado pero no accede a nada: 403, no 401.
        String guestId = newUser();
        jdbc.update("insert into roles(rolename) values ('GUEST') on conflict do nothing");
        jdbc.update("delete from user_roles where user_id = ?", guestId);
        jdbc.update("insert into user_roles(user_id, role) values (?, 'GUEST')", guestId);
        String guest = login(guestId, "Contrasinal1");
        mvc.perform(get("/benches").header(HttpHeaders.AUTHORIZATION, guest))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mvc.perform(get("/valoraciones").header(HttpHeaders.AUTHORIZATION, guest)).andExpect(status().isForbidden());
        mvc.perform(get("/bench-lists/mine").header(HttpHeaders.AUTHORIZATION, guest)).andExpect(status().isForbidden());
        mvc.perform(get("/photos/1/image").header(HttpHeaders.AUTHORIZATION, guest)).andExpect(status().isForbidden());

        // ADMIN solo tiene el rol ADMIN, pero hereda los permisos de USER (listas, likes).
        mvc.perform(get("/bench-lists/mine").header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk());
        long benchId = bench(owner, uploadPhoto(owner));
        mvc.perform(put("/benches/{id}/like", benchId).header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk());

        // Con benches:update y reviews:delete, ADMIN actúa sobre recursos ajenos; un USER no.
        patchExpect("/benches/" + benchId, other, "[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"X\"}]", 403);
        patchExpect("/benches/" + benchId, admin, "[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"X\"}]", 200);
        long reviewId = review(owner, benchId, "");
        mvc.perform(delete("/valoraciones/" + reviewId).header(HttpHeaders.AUTHORIZATION, other)).andExpect(status().isForbidden());
        mvc.perform(delete("/valoraciones/" + reviewId).header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isNoContent());
        // Un recurso inexistente responde 404 (no 403) también a quien no es ADMIN.
        patchExpect("/benches/999999", other, "[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"X\"}]", 404);
    }
}
