package gal.usc.etse.es.restdemo;

import gal.usc.etse.es.restdemo.model.dto.BenchFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.SimpleKey;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static gal.usc.etse.es.restdemo.configuration.CacheConfiguration.BENCH_CATALOG;
import static gal.usc.etse.es.restdemo.configuration.CacheConfiguration.BENCH_DETAILS;
import static java.util.Objects.requireNonNull;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprueba la caché HTTP y la caché interna del catálogo de bancos: el detalle se revalida
 * con {@code ETag} y las escrituras (like, borrado) invalidan las entradas de las cachés
 * {@code BENCH_DETAILS} y {@code BENCH_CATALOG}. Además de las respuestas, se consulta el
 * {@link CacheManager} para comprobar que las entradas se eliminan de verdad.
 */
class BenchCacheIntegrationTest extends IntegrationTest {
    @Autowired
    private CacheManager caches;

    @Test
    void revalidatesBenchDetailAndInvalidatesCatalogAfterWrites() throws Exception {
        String bearer = login(newUser(), "Contrasinal1");
        long photoId = uploadPhoto(bearer);
        long id = json(mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"Wooden","cords":"42.88,-8.54","photo":{"photoID":%d}}
                                """.formatted(photoId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.photo.photoID").value(photoId))
                .andReturn()).get("benchID").asLong();

        String etag = mvc.perform(get("/benches/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                .andExpect(jsonPath("$.likes").value(0))
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertNotNull(etag);

        mvc.perform(get("/benches/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotModified())
                .andExpect(content().string(""));
        // El detalle es público: un visitante sin sesión también revalida con el mismo ETag.
        mvc.perform(get("/benches/{id}", id).header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotModified());

        mvc.perform(get("/benches").param("sort", "-benchID").param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.benches[0].benchID").value(id))
                .andExpect(jsonPath("$._embedded.benches[0].likes").value(0));

        var details = requireNonNull(caches.getCache(BENCH_DETAILS));
        var catalog = requireNonNull(caches.getCache(BENCH_CATALOG));
        var pageKey = new SimpleKey(new BenchFilter(null, null, null, 1, null), PageRequest.of(0, 1, Sort.by(Sort.Order.desc("benchID"))));
        assertNotNull(details.get(id));
        assertNotNull(catalog.get(pageKey));

        mvc.perform(put("/benches/{id}/like", id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
        assertNull(details.get(id));
        assertNull(catalog.get(pageKey));

        mvc.perform(get("/benches/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer)
                        .header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, not(etag)))
                .andExpect(jsonPath("$.likes").value(1));
        mvc.perform(get("/benches").param("sort", "-benchID").param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.benches[0].benchID").value(id))
                .andExpect(jsonPath("$._embedded.benches[0].likes").value(1));

        mvc.perform(delete("/benches/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNoContent());
        mvc.perform(get("/benches/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound());
    }
}
