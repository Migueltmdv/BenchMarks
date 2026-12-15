package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba los errores de cliente (400 por validación, JSON o parámetros; 404 y 415):
 * siempre se devuelven como {@code application/problem+json}, con mensajes legibles y sin trazas.
 */
class ErrorHandlingIntegrationTest extends IntegrationTest {
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        token = login("user", "1234");
    }

    @Test
    void valoracionSenBancoResponde400ConErroDeCampo() throws Exception {
        mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mark\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.benchOfReview").value("Indica o banco que valoras"))
                .andExpect(jsonPath("$.trace").doesNotExist());

        mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"benchOfReview\":{},\"mark\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['benchOfReview.benchID']").exists());
    }

    @Test
    void valoracionDunBancoInexistenteResponde404() throws Exception {
        mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"benchOfReview\":{\"benchID\":999999},\"mark\":5}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("O banco 999999 non existe"))
                .andExpect(jsonPath("$.instance").value("/valoraciones"));
    }

    @Test
    void notaForaDeRangoOuDecimalResponde400() throws Exception {
        mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"benchOfReview\":{\"benchID\":1},\"mark\":11}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.mark").value("A nota debe estar entre 0 e 10"));
        mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"benchOfReview\":{\"benchID\":1},\"mark\":7.5}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void patchQueDeixaANotaInvalidaResponde400() throws Exception {
        var created = mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"benchOfReview\":{\"benchID\":2},\"mark\":6}"))
                .andExpect(status().isCreated()).andReturn();
        long id = json(created).get("reviewId").asLong();

        mvc.perform(patch("/valoraciones/" + id).header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(JSON_PATCH).content("[{\"op\":\"replace\",\"path\":\"/mark\",\"value\":99}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.mark").exists());
        // Reemplazar un comentario que estaba a null también funciona.
        mvc.perform(patch("/valoraciones/" + id).header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(JSON_PATCH).content("[{\"op\":\"replace\",\"path\":\"/note\",\"value\":\"Ben\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note").value("Ben"));
    }

    @Test
    void bancoConCoordenadasInvalidasResponde400() throws Exception {
        mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cords\":\"200, abc\",\"type\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.cords").exists())
                .andExpect(jsonPath("$.errors.type").exists());
    }

    @Test
    void altaDunBancoSenFotoResponde400ConErroDeCampo() throws Exception {
        for (String photo : new String[]{"", ",\"photo\":null"}) {
            mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"cords\":\"42.88,-8.54\",\"type\":\"Pedra\"" + photo + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.photo").value("Engade unha foto para dar de alta o banco"));
        }
        for (String photo : new String[]{",\"photo\":{}", ",\"photo\":{\"photoID\":null}"}) {
            mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"cords\":\"42.88,-8.54\",\"type\":\"Pedra\"" + photo + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors['photo.photoID']").exists());
        }
    }

    @Test
    void jsonMalFormadoOrdenacionInexistenteEParametrosNonValidosDan400() throws Exception {
        mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cords\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("O corpo da petición falta ou non é JSON válido"));
        mvc.perform(get("/benches?sort=noexiste").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("noexiste")));
        mvc.perform(get("/benches?size=0").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.size").exists());
        mvc.perform(get("/benches?page=abc").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void recursosInexistentesDan404() throws Exception {
        mvc.perform(get("/benches/999999").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("O banco 999999 non existe"));
        mvc.perform(get("/valoraciones/999999").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound());
        mvc.perform(get("/photos/999999").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound());
        mvc.perform(get("/users/ninguen").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound());
    }

    @Test
    void tipoDeContidoNonSoportadoDa415() throws Exception {
        mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.detail").value("Tipo de contido non soportado"));
    }
}
