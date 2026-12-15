package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.Locale;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprueba la búsqueda por nombre de listas visibles (se filtra antes de paginar) y la
 * paginación de las valoraciones del perfil de usuario.
 */
class CatalogSearchIntegrationTest extends IntegrationTest {
    @Test
    void searchesVisibleListsByNameBeforePagination() throws Exception {
        String owner = newUser();
        String bearer = login(owner, "Contrasinal1");
        String baseName = "Ribeira " + owner;
        createList(bearer, baseName + " aberta", true);
        createList(bearer, baseName + " privada", false);

        mvc.perform(get("/bench-lists/page").param("q", "  " + baseName.toUpperCase(Locale.ROOT) + "  ")
                        .param("size", "1").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$._embedded.lists[0].list.name").value(baseName + " aberta"));
        mvc.perform(get("/bench-lists/page").param("q", baseName).param("scope", "mine")
                        .param("size", "1").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$._embedded.lists[0].list.name").value(baseName + " privada"));
    }

    @Test
    void loadsFiveProfileReviewsAndReturnsTheRestOnTheNextPage() throws Exception {
        String userId = newUser();
        String bearer = login(userId, "Contrasinal1");
        for (int review = 1; review <= 7; review++) {
            mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, bearer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"benchOfReview":{"benchID":%d},"mark":%d,"date":"2025-01-01"}
                                    """.formatted(review, review)))
                    .andExpect(status().isCreated());
        }

        mvc.perform(get("/users/{id}/reviews", userId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(7))
                .andExpect(jsonPath("$._embedded.reviews[*].mark", contains(7, 6, 5, 4, 3)));
        mvc.perform(get("/users/{id}/reviews", userId).param("page", "1").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.reviews[*].mark", contains(2, 1)));
        mvc.perform(get("/users/{id}/profile", userId).param("includeReviews", "false").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviews").isEmpty());
        mvc.perform(get("/users/{id}/profile", userId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviews.length()").value(7));
    }

    private void createList(String bearer, String name, boolean isPublic) throws Exception {
        mvc.perform(post("/bench-lists").header(HttpHeaders.AUTHORIZATION, bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"publicList\":" + isPublic + "}"))
                .andExpect(status().isCreated());
    }
}
