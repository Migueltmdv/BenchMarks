package gal.usc.etse.es.restdemo;

import gal.usc.etse.es.restdemo.event.LiveEventBroadcaster;
import gal.usc.etse.es.restdemo.event.RatingUpdater;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.Valoracion;
import gal.usc.etse.es.restdemo.repository.BenchRatingRepository;
import gal.usc.etse.es.restdemo.service.ValoracionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprueba los eventos de dominio: el recálculo asíncrono de la media ({@code @Async} con
 * {@code AFTER_COMMIT}), la reconciliación programada de estadísticas, que una transacción
 * deshecha no emite nada y el stream SSE de {@code GET /events}.
 *
 * <p>Como los listeners corren en otro hilo tras el commit, las comprobaciones esperan con
 * sondeo ({@link #await}) en lugar de leer el resultado justo después de la petición.
 */
class EventsIntegrationTest extends IntegrationTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    @Autowired
    private LiveEventBroadcaster broadcaster;
    @Autowired
    private RatingUpdater ratingUpdater;
    @Autowired
    private BenchRatingRepository ratings;
    @Autowired
    private ValoracionService valoraciones;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void closeStreams() {
        broadcaster.completeAll();
    }

    @Test
    void crearEditarEBorrarValoracionsRecalculaAMediaDeFormaAsincrona() throws Exception {
        String author = login(newUser(), "Contrasinal1");
        String other = login(newUser(), "Contrasinal1");
        long benchId = createBench(author);

        // Esta lectura deja el banco en la caché benchDetails, así que lo que sigue comprueba
        // también que el recálculo la invalida.
        mvc.perform(get("/benches/{id}", benchId).header(HttpHeaders.AUTHORIZATION, author))
                .andExpect(jsonPath("$.reviewCount").value(0))
                .andExpect(jsonPath("$.averageMark").doesNotExist());

        long first = createReview(author, benchId, 8);
        awaitStats(author, benchId, 1, 8.0);

        long second = createReview(other, benchId, 5);
        awaitStats(author, benchId, 2, 6.5);

        mvc.perform(patch("/valoraciones/{id}", first).header(HttpHeaders.AUTHORIZATION, author)
                        .contentType(JSON_PATCH).content("[{\"op\":\"replace\",\"path\":\"/mark\",\"value\":2}]"))
                .andExpect(status().isOk());
        awaitStats(author, benchId, 2, 3.5);

        mvc.perform(delete("/valoraciones/{id}", second).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isNoContent());
        awaitStats(author, benchId, 1, 2.0);

        // El catálogo (caché benchCatalog) también se invalida tras el recálculo.
        mvc.perform(get("/benches").param("sort", "-benchID").param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, author))
                .andExpect(jsonPath("$._embedded.benches[0].benchID").value(benchId))
                .andExpect(jsonPath("$._embedded.benches[0].reviewCount").value(1))
                .andExpect(jsonPath("$._embedded.benches[0].averageMark").value(2.0));
    }

    @Test
    void aReconciliacionCorrixeAsEstatisticasEEIdempotente() throws Exception {
        // Al arrancar ya se reconciliaron los datos de ejemplo: el banco 3 tiene valoraciones.
        await(() -> statsMismatches() == 0);
        assertTrue(jdbc.queryForObject("SELECT review_count FROM benches WHERE bench_id = 3", Integer.class) > 0);

        // Simula un evento perdido dejando estadísticas incorrectas en la BD.
        jdbc.update("UPDATE benches SET average_mark = 0.5, review_count = 99 WHERE bench_id IN (1, 2)");
        assertEquals(2, statsMismatches());

        ratingUpdater.reconcileAllRatings();
        assertEquals(0, statsMismatches());
        // Es idempotente: una segunda pasada no cambia ninguna fila.
        assertEquals(0, ratings.refreshAllRatings());
    }

    @Test
    void oStreamSseRecibeOsEventosConfirmadosPeroNonOsDesfeitos() throws Exception {
        String bearer = login(newUser(), "Contrasinal1");
        MvcResult stream = mvc.perform(get("/events").header(HttpHeaders.AUTHORIZATION, bearer)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andReturn();
        await(() -> body(stream).contains("event:conectado"));

        long benchId = createBench(bearer);
        await(() -> frames(stream, "banco-creado", benchId).size() == 1);

        // Esta operación publica ReviewCreatedEvent dentro de la transacción, pero acaba en
        // rollback, así que los listeners AFTER_COMMIT no llegan a ejecutarse.
        String reviewer = "user";
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            try {
                valoraciones.addValoracion(review(benchId, 3), reviewer);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            tx.setRollbackOnly();
        });

        // Una operación confirmada sobre el mismo banco sí llega al stream.
        createReview(bearer, benchId, 9);
        await(() -> frames(stream, "media-actualizada", benchId).size() == 1);

        List<String> created = frames(stream, "valoracion-creada", benchId);
        assertEquals(1, created.size(), "Só se emite a valoración confirmada");
        assertTrue(created.getFirst().contains("\"mark\":9"));
        assertFalse(body(stream).contains("\"mark\":3"), "A valoración desfeita non se emite");
        String rating = frames(stream, "media-actualizada", benchId).getFirst();
        assertTrue(rating.contains("\"averageMark\":9.0") && rating.contains("\"reviewCount\":1"), rating);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM valoraciones WHERE bench_id = ?", Integer.class, benchId));

        mvc.perform(put("/benches/{id}/like", benchId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
        await(() -> frames(stream, "like", benchId).size() == 1);
        String like = frames(stream, "like", benchId).getFirst();
        assertTrue(like.contains("\"likes\":1") && like.contains("\"liked\":true"), like);

        // Los comentarios de las valoraciones nunca viajan por el stream.
        assertFalse(body(stream).contains("privado"));

        // Al cerrar el stream, el despacho ASYNC pasa por la cadena de seguridad sin 401 ni 403.
        broadcaster.completeAll();
        mvc.perform(asyncDispatch(stream)).andExpect(status().isOk());
        assertEquals(0, broadcaster.subscriberCount());
    }

    @Test
    void oStreamSseEsixeAutenticacion() throws Exception {
        mvc.perform(get("/events").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/events").accept(MediaType.TEXT_EVENT_STREAM).header(HttpHeaders.AUTHORIZATION, "Bearer non-valido"))
                .andExpect(status().isUnauthorized());
    }

    private long createBench(String bearer) throws Exception {
        long photoId = uploadPhoto(bearer);
        return json(mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"Eventos","cords":"42.88,-8.54","photo":{"photoID":%d}}
                                """.formatted(photoId)))
                .andExpect(status().isCreated())
                .andReturn()).get("benchID").asLong();
    }

    private long createReview(String bearer, long benchId, int mark) throws Exception {
        return json(mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"benchOfReview\":{\"benchID\":%d},\"mark\":%d,\"note\":\"privado\"}".formatted(benchId, mark)))
                .andExpect(status().isCreated())
                .andReturn()).get("reviewId").asLong();
    }

    private static Valoracion review(long benchId, int mark) {
        Bench bench = Bench.reference(benchId);
        return new Valoracion(null, null, bench, null, null, mark, "desfeita");
    }

    private void awaitStats(String bearer, long benchId, int count, double average) throws Exception {
        await(() -> {
            JsonNode bench = json(mvc.perform(get("/benches/{id}", benchId).header(HttpHeaders.AUTHORIZATION, bearer))
                    .andExpect(status().isOk()).andReturn());
            return bench.get("reviewCount").asInt() == count
                    && !bench.get("averageMark").isNull()
                    && bench.get("averageMark").asDouble() == average;
        });
    }

    private int statsMismatches() {
        Integer mismatches = jdbc.queryForObject("""
                SELECT COUNT(*) FROM benches b
                WHERE b.review_count <> (SELECT COUNT(*) FROM valoraciones v WHERE v.bench_id = b.bench_id)
                   OR b.average_mark IS DISTINCT FROM
                      (SELECT CAST(ROUND(AVG(v.mark), 2) AS double precision) FROM valoraciones v WHERE v.bench_id = b.bench_id)
                """, Integer.class);
        return mismatches == null ? -1 : mismatches;
    }

    private static String body(MvcResult stream) throws Exception {
        return stream.getResponse().getContentAsString();
    }

    /** Tramas SSE de un tipo ({@code event:<nombre>}) cuyo JSON se refiere al banco indicado. */
    private static List<String> frames(MvcResult stream, String name, long benchId) throws Exception {
        return Arrays.stream(body(stream).split("\n\n"))
                .filter(frame -> frame.lines().anyMatch(line -> line.equals("event:" + name)))
                .filter(frame -> frame.matches("(?s).*\"benchID\":" + benchId + "[,}].*"))
                .toList();
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) return;
            Thread.sleep(50);
        }
        fail("A condición non se cumpriu en " + TIMEOUT.toSeconds() + " s");
    }
}
