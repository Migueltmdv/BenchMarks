package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba las peticiones condicionales (RFC 9110, sección 13):
 * <ul>
 *   <li>{@code GET} con {@code If-None-Match} y el ETag actual devuelve 304 sin cuerpo.</li>
 *   <li>{@code PATCH}/{@code DELETE} con {@code If-Match} hacen control de concurrencia
 *       optimista: si el recurso cambió desde que el cliente lo leyó, 412 con ProblemDetail y
 *       el ETag actual, sin modificar nada. Sin {@code If-Match} la operación se aplica.</li>
 * </ul>
 */
class ConditionalRequestsIntegrationTest extends IntegrationTest {
    private String owner;
    private long benchId;
    private long reviewId;

    @BeforeEach
    void setUp() throws Exception {
        owner = login(newUser(), "Contrasinal1");
        long photoId = uploadPhoto(owner);
        benchId = bench(photoId);
        // La valoración va en otro banco: su media se recalcula de forma asíncrona y cambiaría el ETag del banco probado.
        long reviewedBench = bench(photoId);
        reviewId = json(mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"benchOfReview\":{\"benchID\":%d},\"mark\":6}".formatted(reviewedBench)))
                .andExpect(status().isCreated()).andReturn()).get("reviewId").asLong();
    }

    private long bench(long photoId) throws Exception {
        return json(mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cords\":\"42.88,-8.54\",\"type\":\"Condicional\",\"photo\":{\"photoID\":%d}}".formatted(photoId)))
                .andExpect(status().isCreated()).andReturn()).get("benchID").asLong();
    }

    private String etag(String path) throws Exception {
        String etag = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertNotNull(etag);
        return etag;
    }

    @Test
    void getConIfNoneMatchResponde304SenCorpo() throws Exception {
        for (String path : new String[]{"/benches/" + benchId, "/valoraciones/" + reviewId, "/users/admin"}) {
            String etag = etag(path);
            mvc.perform(get(path).header(HttpHeaders.IF_NONE_MATCH, etag))
                    .andExpect(status().isNotModified())
                    .andExpect(header().string(HttpHeaders.ETAG, etag))
                    .andExpect(content().string(""));
            mvc.perform(get(path).header(HttpHeaders.IF_NONE_MATCH, "\"outro\""))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void patchDunBancoConIfMatchCaducadoResponde412ESenCambios() throws Exception {
        String path = "/benches/" + benchId;
        String original = etag(path);

        // Otro cliente modifica el banco: el ETag que tenía el primero queda obsoleto.
        String updated = mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .header(HttpHeaders.IF_MATCH, original)
                        .content("[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"Primeiro\"}]"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, not(original)))
                .andExpect(jsonPath("$.type").value("Primeiro"))
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        // El ETag que devuelve el PATCH coincide con el de un GET posterior.
        mvc.perform(get(path)).andExpect(header().string(HttpHeaders.ETAG, updated));

        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .header(HttpHeaders.IF_MATCH, original)
                        .content("[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"Perdido\"}]"))
                .andExpect(status().isPreconditionFailed())
                .andExpect(header().string(HttpHeaders.ETAG, updated))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(412))
                .andExpect(jsonPath("$.type").value("/error/precondition-failed"));
        mvc.perform(get(path)).andExpect(jsonPath("$.type").value("Primeiro"));

        // Un ETag débil nunca vale para If-Match (comparación fuerte); "*" vale para cualquier estado.
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .header(HttpHeaders.IF_MATCH, "W/" + updated)
                        .content("[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"Debil\"}]"))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .header(HttpHeaders.IF_MATCH, "*")
                        .content("[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"Calquera\"}]"))
                .andExpect(status().isOk());

        // Sin If-Match también se aplica: es opcional para no complicar a los clientes.
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"SenIfMatch\"}]"))
                .andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG));
    }

    @Test
    void oEtagDaVersion2TamenValeParaIfMatch() throws Exception {
        String path = "/benches/" + benchId;
        String v2 = mvc.perform(get(path).header("API-Version", "2.0")).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .header(HttpHeaders.IF_MATCH, v2)
                        .content("[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"DesdeV2\"}]"))
                .andExpect(status().isOk());
    }

    @Test
    void deleteDunBancoConIfMatchCaducadoResponde412() throws Exception {
        String path = "/benches/" + benchId;
        mvc.perform(delete(path).header(HttpHeaders.AUTHORIZATION, owner).header(HttpHeaders.IF_MATCH, "\"vello\""))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(get(path)).andExpect(status().isOk());
        mvc.perform(delete(path).header(HttpHeaders.AUTHORIZATION, owner).header(HttpHeaders.IF_MATCH, etag(path)))
                .andExpect(status().isNoContent());
        mvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @Test
    void patchDunhaValoracionConIfMatchCaducadoResponde412() throws Exception {
        String path = "/valoraciones/" + reviewId;
        String original = etag(path);
        // Se cambia el comentario y no la nota: la nota recalcula de forma asíncrona la media del banco, que
        // también forma parte de la representación (benchOfReview) y cambiaría el ETag durante el test.
        String updated = mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .header(HttpHeaders.IF_MATCH, original)
                        .content("[{\"op\":\"replace\",\"path\":\"/note\",\"value\":\"Primeira edición\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note").value("Primeira edición"))
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .header(HttpHeaders.IF_MATCH, original)
                        .content("[{\"op\":\"replace\",\"path\":\"/note\",\"value\":\"Edición perdida\"}]"))
                .andExpect(status().isPreconditionFailed())
                .andExpect(header().string(HttpHeaders.ETAG, updated))
                .andExpect(jsonPath("$.status").value(412));
        mvc.perform(get(path)).andExpect(jsonPath("$.note").value("Primeira edición"));
    }
}
