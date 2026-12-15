package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.RequestBuilder;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba que un visitante sin cuenta puede recorrer el catálogo pero no actuar:
 * <ul>
 *   <li>Los {@code GET} públicos funcionan sin token (el usuario anónimo tiene los permisos {@code x:read}).</li>
 *   <li>Las escrituras y las lecturas que dependen de la cuenta responden 401 con ProblemDetail.</li>
 *   <li>Nunca se exponen datos privados (fecha de nacimiento) ni listas privadas.</li>
 *   <li>Un JWT no válido en una ruta pública sigue dando 401, para que el cliente lo renueve.</li>
 * </ul>
 */
class AnonymousAccessIntegrationTest extends IntegrationTest {
    private String ownerId;
    private String owner;
    private long benchId;
    private long photoId;
    private long reviewId;
    private long publicList;
    private long privateList;

    @BeforeEach
    void setUp() throws Exception {
        ownerId = newUser();
        owner = login(ownerId, "Contrasinal1");
        photoId = uploadPhoto(owner);
        benchId = json(mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cords\":\"42.88,-8.54\",\"type\":\"Anónimo\",\"photo\":{\"photoID\":%d}}".formatted(photoId)))
                .andExpect(status().isCreated()).andReturn()).get("benchID").asLong();
        reviewId = json(mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"benchOfReview\":{\"benchID\":%d},\"mark\":8}".formatted(benchId)))
                .andExpect(status().isCreated()).andReturn()).get("reviewId").asLong();
        publicList = list(true);
        privateList = list(false);
        mvc.perform(patch("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/birthday\",\"value\":\"1990-05-01\"}]"))
                .andExpect(status().isOk());
    }

    private long list(boolean isPublic) throws Exception {
        return json(mvc.perform(post("/bench-lists").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Lista %s\",\"publicList\":%s,\"benchId\":%d}".formatted(isPublic ? "aberta" : "pechada", isPublic, benchId)))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    @Test
    void unVisitanteSenContaPodeConsultarOCatalogo() throws Exception {
        String[] publicReads = {
                "/benches", "/benches?type=Anónimo&sort=-likes", "/benches/cursor?limit=5", "/benches/" + benchId,
                "/valoraciones", "/valoraciones?benchId=" + benchId, "/valoraciones/" + reviewId,
                "/photos/" + photoId, "/photos/" + photoId + "/image",
                "/bench-lists/public", "/bench-lists/page?scope=public", "/bench-lists/" + publicList,
                "/bench-lists/" + publicList + "/map", "/bench-lists/" + publicList + "/members",
                "/users/" + ownerId, "/users/" + ownerId + "/profile", "/users/" + ownerId + "/summary",
                "/users/" + ownerId + "/reviews"
        };
        for (String path : publicReads) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
        // Sin foto de perfil: 404 (el recurso es público, simplemente no existe), no 401.
        mvc.perform(get("/users/{id}/avatar", ownerId)).andExpect(status().isNotFound());
    }

    @Test
    void unVisitanteNonVeDatosPrivadosNinListasPrivadas() throws Exception {
        mvc.perform(get("/users/{id}", ownerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userID").value(ownerId))
                .andExpect(jsonPath("$.birthday").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(get("/users/{id}", ownerId).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$.birthday").value("1990-05-01"));

        // Una lista privada ajena es 404 también para un visitante (detalle, mapa y colaboradores).
        mvc.perform(get("/bench-lists/{id}", privateList)).andExpect(status().isNotFound());
        mvc.perform(get("/bench-lists/{id}/map", privateList)).andExpect(status().isNotFound());
        mvc.perform(get("/bench-lists/{id}/members", privateList)).andExpect(status().isNotFound());
        // El perfil solo muestra las listas públicas a quien no es el propietario.
        mvc.perform(get("/users/{id}/profile", ownerId))
                .andExpect(jsonPath("$.lists.length()").value(1))
                .andExpect(jsonPath("$.lists[0].id").value(publicList));
        mvc.perform(get("/bench-lists/page").param("scope", "public").param("q", "Lista aberta").param("size", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.lists[?(@.list.id == " + privateList + ")]").isEmpty())
                .andExpect(jsonPath("$._embedded.lists[0].saved").value(false))
                .andExpect(jsonPath("$._embedded.lists[0].role").doesNotExist());
    }

    @Test
    void unVisitanteNonPodeActuarNinVerDatosDaConta() throws Exception {
        String bench = "/benches/" + benchId;
        String photo = "{\"data\":\"" + PNG_1X1 + "\"}";
        var denied = new RequestBuilder[]{
                post("/benches").contentType(MediaType.APPLICATION_JSON).content("{\"cords\":\"42,-8\",\"type\":\"X\"}"),
                patch(bench).contentType(JSON_PATCH).content("[]"),
                delete(bench),
                put(bench + "/like"), delete(bench + "/like"),
                put(bench + "/favorite"), delete(bench + "/favorite"),
                get("/benches/liked"), get("/benches/favorites"), get("/benches").param("liked", "true"),
                post("/valoraciones").contentType(MediaType.APPLICATION_JSON).content("{\"benchOfReview\":{\"benchID\":1},\"mark\":5}"),
                patch("/valoraciones/" + reviewId).contentType(JSON_PATCH).content("[]"),
                delete("/valoraciones/" + reviewId),
                get("/photos"), post("/photos").contentType(MediaType.APPLICATION_JSON).content(photo), delete("/photos/" + photoId),
                get("/bench-lists/mine"), get("/bench-lists/saved"), get("/bench-lists/shared"),
                get("/bench-lists/page").param("scope", "mine"),
                post("/bench-lists").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"),
                put("/bench-lists/" + publicList + "/saved"), delete("/bench-lists/" + publicList),
                get("/users"), get("/users/search"), delete("/users/" + ownerId),
                get("/events").accept(MediaType.TEXT_EVENT_STREAM),
        };
        for (var request : denied) {
            mvc.perform(request)
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value("/error/unauthorized"));
        }
        // Ninguna de las peticiones rechazadas ha cambiado nada.
        mvc.perform(get(bench)).andExpect(status().isOk()).andExpect(jsonPath("$.likes").value(0));
    }

    @Test
    void unTokenNonValidoNunhaRutaPublicaResponde401() throws Exception {
        mvc.perform(get("/benches/{id}", benchId).header(HttpHeaders.AUTHORIZATION, "Bearer non.e.valido"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail", containsString("caducou")));
        mvc.perform(get("/valoraciones").header(HttpHeaders.AUTHORIZATION, "Bearer non.e.valido"))
                .andExpect(status().isUnauthorized());
    }
}
