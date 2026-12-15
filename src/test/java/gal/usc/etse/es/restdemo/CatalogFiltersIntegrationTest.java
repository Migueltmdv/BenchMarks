package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprueba la ordenación del catálogo (solo por campos permitidos) y que los filtros de bancos
 * y valoraciones se combinan entre sí.
 *
 * <p>Cada test etiqueta sus bancos con un tipo aleatorio para filtrar solo los suyos, ya que la
 * base de datos se comparte con los datos de ejemplo y con el resto de clases.
 */
class CatalogFiltersIntegrationTest extends IntegrationTest {
    private String owner;
    private String tag;

    @BeforeEach
    void setUp() throws Exception {
        owner = login(newUser(), "Contrasinal1");
        tag = "t" + UUID.randomUUID().toString().substring(0, 8);
    }

    private long bench(String type, String cords, long photoId) throws Exception {
        return json(mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cords\":\"%s\",\"type\":\"%s\",\"photo\":{\"photoID\":%d}}".formatted(cords, type, photoId)))
                .andExpect(status().isCreated())
                .andReturn()).get("benchID").asLong();
    }

    private void review(String token, long benchId, int mark) throws Exception {
        mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"benchOfReview\":{\"benchID\":%d},\"mark\":%d}".formatted(benchId, mark)))
                .andExpect(status().isCreated());
    }

    @Test
    void ordenarPorUnCampoNonPermitidoDa400() throws Exception {
        mvc.perform(get("/benches").param("sort", "owner.password").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/error/bad-request"))
                .andExpect(jsonPath("$.detail", containsString("owner.password")))
                .andExpect(jsonPath("$.errors.sort").exists());
        mvc.perform(get("/benches").param("sort", "-photo.uploader").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/users").param("sort", "password").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/valoraciones").param("sort", "reviewer.password").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/users").param("sort", "-userID").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk());
    }

    @Test
    void cadaCampoDeOrdenacionDoCatalogoFunciona() throws Exception {
        long photo = uploadPhoto(owner);
        long b1 = bench(tag + "a", "10.3,10", photo);
        long b2 = bench(tag + "b", "10.1,10", photo);
        long b3 = bench(tag + "c", "10.2,10", photo);
        String u1 = login(newUser(), "Contrasinal1");
        String u2 = login(newUser(), "Contrasinal1");
        // Likes: b2 = 2, b3 = 1, b1 = 0.
        for (String token : new String[]{u1, u2}) {
            mvc.perform(put("/benches/{id}/like", b2).header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk());
        }
        mvc.perform(put("/benches/{id}/like", b3).header(HttpHeaders.AUTHORIZATION, u1)).andExpect(status().isOk());
        // Valoraciones: b3 = 2, b1 = 1, b2 = 0.
        review(u1, b3, 5);
        review(u2, b3, 6);
        review(u1, b1, 7);

        String[][] cases = {
                {"benchID", "1,2,3"}, {"-benchID", "3,2,1"},
                {"type", "1,2,3"}, {"-type", "3,2,1"},
                {"cords", "2,3,1"},
                {"-likes,-benchID", "2,3,1"}, {"likes", "1,3,2"},
                {"-createdAt,-benchID", "3,2,1"}, {"createdAt", "1,2,3"},
                {"-reviews,-benchID", "3,1,2"}, {"reviews", "2,1,3"},
        };
        long[] ids = {0, b1, b2, b3};
        for (String[] c : cases) {
            String[] order = c[1].split(",");
            Long[] expected = {ids[Integer.parseInt(order[0])], ids[Integer.parseInt(order[1])], ids[Integer.parseInt(order[2])]};
            mvc.perform(get("/benches").param("type", tag).param("sort", c[0]).header(HttpHeaders.AUTHORIZATION, owner))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$._embedded.benches[*].benchID", contains(expected[0].intValue(), expected[1].intValue(), expected[2].intValue())));
        }
        // Sin sort el orden es estable por benchID.
        mvc.perform(get("/benches").param("type", tag).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$._embedded.benches[*].benchID", contains((int) b1, (int) b2, (int) b3)))
                .andExpect(jsonPath("$._embedded.benches[0].createdAt").isString());
    }

    @Test
    void osFiltrosDoCatalogoCombinanse() throws Exception {
        long photo = uploadPhoto(owner);
        long granitoPreto = bench("Granito " + tag, "10.0,10.0", photo);
        long granitoLonxe = bench("Granito " + tag, "50.0,50.0", photo);
        long madeiraPreto = bench("Madeira " + tag, "10.0,10.0", photo);

        // type y q juntos: q no debe anular el filtro por tipo.
        mvc.perform(get("/benches").param("type", "granito " + tag).param("q", "10.0,10")
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$._embedded.benches[0].benchID").value(granitoPreto));
        // q solo busca en el tipo o en las coordenadas.
        mvc.perform(get("/benches").param("q", tag).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$.page.totalElements").value(3));
        // A 5 km de (10, 10) solo están los dos bancos de allí.
        mvc.perform(get("/benches").param("q", tag).param("near", "10.01,10.01").param("radius", "5")
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$._embedded.benches[*].benchID", contains((int) granitoPreto, (int) madeiraPreto)));
        mvc.perform(get("/benches").param("type", "granito " + tag).param("near", "50,50")
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$._embedded.benches[*].benchID", contains((int) granitoLonxe)));
        mvc.perform(get("/benches").param("near", "999,0").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.near").exists());
        mvc.perform(get("/benches").param("near", "10,10").param("radius", "0").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.radius").exists());
    }

    @Test
    void likedTrueFiltraNoServidorEPaxinaBen() throws Exception {
        long photo = uploadPhoto(owner);
        long b1 = bench(tag, "11,11", photo);
        bench(tag, "11,12", photo);
        long b3 = bench(tag, "11,13", photo);
        String fan = login(newUser(), "Contrasinal1");
        mvc.perform(put("/benches/{id}/like", b1).header(HttpHeaders.AUTHORIZATION, fan)).andExpect(status().isOk());
        mvc.perform(put("/benches/{id}/like", b3).header(HttpHeaders.AUTHORIZATION, fan)).andExpect(status().isOk());

        mvc.perform(get("/benches").param("liked", "true").param("size", "1").header(HttpHeaders.AUTHORIZATION, fan))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$._embedded.benches[*].benchID", contains((int) b1)));
        mvc.perform(get("/benches").param("liked", "true").param("size", "1").param("page", "1")
                        .header(HttpHeaders.AUTHORIZATION, fan))
                .andExpect(jsonPath("$._embedded.benches[*].benchID", contains((int) b3)));
        // Se combina con q y sort.
        mvc.perform(get("/benches").param("liked", "true").param("q", "11,13").param("sort", "-benchID")
                        .header(HttpHeaders.AUTHORIZATION, fan))
                .andExpect(jsonPath("$._embedded.benches[*].benchID", contains((int) b3)));
        // El propietario no ha dado like a ninguno.
        mvc.perform(get("/benches").param("liked", "true").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void osFiltrosDasValoracionsCombinanse() throws Exception {
        long photo = uploadPhoto(owner);
        long b1 = bench(tag, "12,12", photo);
        long b2 = bench(tag, "12,13", photo);
        String authorId = newUser();
        String author = login(authorId, "Contrasinal1");
        String otherId = newUser();
        String other = login(otherId, "Contrasinal1");
        review(author, b1, 4);
        review(author, b2, 5);
        review(other, b2, 6);

        mvc.perform(get("/valoraciones").param("benchId", String.valueOf(b2)).param("userId", authorId)
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$._embedded.reviews[0].mark").value(5))
                .andExpect(jsonPath("$._embedded.reviews[0].reviewer.userID").value(authorId));
        mvc.perform(get("/valoraciones").param("benchId", String.valueOf(b2)).param("sort", "mark")
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$._embedded.reviews[*].mark", contains(5, 6)));
        mvc.perform(get("/valoraciones").param("userId", authorId).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$.page.totalElements").value(2));
    }
}
