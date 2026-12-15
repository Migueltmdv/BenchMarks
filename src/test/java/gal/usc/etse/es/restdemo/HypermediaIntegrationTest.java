package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.hateoas.MediaTypes;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba las respuestas HAL: {@code _embedded} con nombres de relación significativos,
 * metadatos de paginación en {@code page}, enlaces de navegación solo cuando aplican y enlaces
 * a las relaciones de cada recurso. Los clientes que piden {@code application/json} reciben el
 * mismo HAL en lugar de un 406.
 */
class HypermediaIntegrationTest extends IntegrationTest {
    private String ownerId;
    private String owner;
    private long benchId;
    private long photoId;
    private long reviewId;
    private long listId;

    @BeforeEach
    void setUp() throws Exception {
        ownerId = newUser();
        owner = login(ownerId, "Contrasinal1");
        photoId = uploadPhoto(owner);
        benchId = json(mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cords\":\"42.88,-8.54\",\"type\":\"Hipermedia\",\"photo\":{\"photoID\":%d}}".formatted(photoId)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/benches/")))
                .andReturn()).get("benchID").asLong();
        reviewId = json(mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"benchOfReview\":{\"benchID\":%d},\"mark\":9,\"photo\":{\"photoID\":%d}}".formatted(benchId, photoId)))
                .andExpect(status().isCreated()).andReturn()).get("reviewId").asLong();
        listId = json(mvc.perform(post("/bench-lists").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Lista HAL\",\"publicList\":true,\"benchId\":%d}".formatted(benchId)))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    @Test
    void oBancoEnlazaAsSúasRelacións() throws Exception {
        mvc.perform(get("/benches/{id}", benchId).accept(MediaTypes.HAL_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaTypes.HAL_JSON))
                .andExpect(jsonPath("$.benchID").value(benchId))
                .andExpect(jsonPath("$._links.self.href", endsWith("/benches/" + benchId)))
                .andExpect(jsonPath("$._links.collection.href", endsWith("/benches")))
                .andExpect(jsonPath("$._links.reviews.href", endsWith("/valoraciones?benchId=" + benchId)))
                .andExpect(jsonPath("$._links.shade.href", containsString("/benches/" + benchId + "/shade")))
                .andExpect(jsonPath("$._links.like.href", endsWith("/benches/" + benchId + "/like")))
                .andExpect(jsonPath("$._links.favorite.href", endsWith("/benches/" + benchId + "/favorite")))
                .andExpect(jsonPath("$._links.photo.href", endsWith("/photos/" + photoId)))
                .andExpect(jsonPath("$._links.image.href", endsWith("/photos/" + photoId + "/image")))
                .andExpect(jsonPath("$._links.owner.href", endsWith("/users/" + ownerId)));

        // El enlace reviews lleva realmente a las valoraciones del banco.
        mvc.perform(get("/valoraciones").param("benchId", String.valueOf(benchId)))
                .andExpect(jsonPath("$._embedded.reviews[0].reviewId").value(reviewId));
    }

    @Test
    void application_jsonSegueFuncionandoCoMesmoHal() throws Exception {
        mvc.perform(get("/benches/{id}", benchId).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$._links.self.href").exists());
        mvc.perform(get("/benches").param("size", "1").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.benches.length()").value(1));
        mvc.perform(get("/benches").accept(MediaType.TEXT_PLAIN)).andExpect(status().isNotAcceptable());
    }

    @Test
    void asPaxinasLevanEnlacesDeNavegaciónSoCandoAplican() throws Exception {
        mvc.perform(get("/benches?size=2&sort=-benchID"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.benches.length()").value(2))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.size").value(2))
                .andExpect(jsonPath("$.page.totalElements").exists())
                .andExpect(jsonPath("$._links.self.href", endsWith("/benches?size=2&sort=-benchID")))
                .andExpect(jsonPath("$._links.first.href", containsString("page=0")))
                .andExpect(jsonPath("$._links.next.href", containsString("page=1")))
                .andExpect(jsonPath("$._links.next.href", containsString("sort=-benchID")))
                .andExpect(jsonPath("$._links.last.href").exists())
                .andExpect(jsonPath("$._links.prev").doesNotExist());

        mvc.perform(get("/benches?size=2&page=1"))
                .andExpect(jsonPath("$._links.prev.href", containsString("page=0")));

        // Con una sola página no hay first/prev/next/last, y una colección vacía sigue teniendo _embedded.reviews = [].
        mvc.perform(get("/valoraciones").param("benchId", "999999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.reviews.length()").value(0))
                .andExpect(jsonPath("$.page.totalElements").value(0))
                .andExpect(jsonPath("$._links.self").exists())
                .andExpect(jsonPath("$._links.next").doesNotExist())
                .andExpect(jsonPath("$._links.first").doesNotExist());
    }

    @Test
    void oCursorEnlazaOSeguinteBloque() throws Exception {
        String next = json(mvc.perform(get("/benches/cursor?limit=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.benches.length()").value(2))
                .andExpect(jsonPath("$._links.next.href", containsString("cursor=")))
                .andReturn()).at("/_links/next/href").asString();
        mvc.perform(get(next.replace("http://localhost", "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.benches[0].benchID").exists());
        // El último bloque no tiene next.
        mvc.perform(get("/benches/cursor").param("cursor", String.valueOf(benchId)).param("limit", "100"))
                .andExpect(jsonPath("$._links.next").doesNotExist());
    }

    @Test
    void valoraciónsFotosUsuariosEListasTeñenOsSeusEnlaces() throws Exception {
        mvc.perform(get("/valoraciones/{id}", reviewId))
                .andExpect(jsonPath("$._links.self.href", endsWith("/valoraciones/" + reviewId)))
                .andExpect(jsonPath("$._links.bench.href", endsWith("/benches/" + benchId)))
                .andExpect(jsonPath("$._links.author.href", endsWith("/users/" + ownerId)))
                .andExpect(jsonPath("$._links.image.href", endsWith("/photos/" + photoId + "/image")));

        mvc.perform(get("/photos/{id}", photoId))
                .andExpect(jsonPath("$._links.self.href", endsWith("/photos/" + photoId)))
                .andExpect(jsonPath("$._links.image.href", endsWith("/photos/" + photoId + "/image")));
        mvc.perform(get("/photos").param("size", "1").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$._embedded.photos.length()").value(1));

        mvc.perform(get("/users/{id}", ownerId))
                .andExpect(jsonPath("$._links.self.href", endsWith("/users/" + ownerId)))
                .andExpect(jsonPath("$._links.profile.href", endsWith("/users/" + ownerId + "/profile")))
                .andExpect(jsonPath("$._links.reviews.href", endsWith("/valoraciones?userId=" + ownerId)));
        mvc.perform(get("/users").param("size", "1").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$._embedded.users.length()").value(1));
        mvc.perform(get("/users/{id}/reviews", ownerId))
                .andExpect(jsonPath("$._embedded.reviews[0].mark").value(9))
                .andExpect(jsonPath("$._embedded.reviews[0]._links.bench.href", endsWith("/benches/" + benchId)));

        mvc.perform(get("/bench-lists/{id}", listId))
                .andExpect(jsonPath("$.name").value("Lista HAL"))
                .andExpect(jsonPath("$._links.self.href", endsWith("/bench-lists/" + listId)))
                .andExpect(jsonPath("$._links.map.href", endsWith("/bench-lists/" + listId + "/map")))
                .andExpect(jsonPath("$._links.members.href", endsWith("/bench-lists/" + listId + "/members")))
                .andExpect(jsonPath("$._links.owner.href", endsWith("/users/" + ownerId)));
        mvc.perform(get("/bench-lists/page").param("scope", "mine").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$._embedded.lists[0].list.id").value(listId))
                .andExpect(jsonPath("$._embedded.lists[0].role").value("OWNER"))
                .andExpect(jsonPath("$._embedded.lists[0]._links.map.href", endsWith("/bench-lists/" + listId + "/map")));
    }
}
