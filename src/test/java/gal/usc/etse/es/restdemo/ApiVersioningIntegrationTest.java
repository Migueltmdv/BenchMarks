package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.RequestBuilder;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba el versionado nativo de Spring Framework 7 en {@code GET /benches/{id}}:
 * <ul>
 *   <li>1.0 (por defecto): coordenadas como texto en {@code cords}; está obsoleta y devuelve
 *       {@code Deprecation} (RFC 9745), {@code Sunset} (RFC 8594) y {@code Link rel="sunset"}.</li>
 *   <li>2.0: {@code location} con latitud y longitud numéricas, sin cabeceras de obsolescencia.</li>
 * </ul>
 * La versión se puede indicar por cabecera, por query o por parámetro del media type.
 */
class ApiVersioningIntegrationTest extends IntegrationTest {
    @Test
    void aVersion1EAPorDefectoEEstaObsoleta() throws Exception {
        for (var request : new RequestBuilder[]{
                get("/benches/1"), get("/benches/1").header("API-Version", "1.0"), get("/benches/1?version=1")}) {
            mvc.perform(request)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.cords").isString())
                    .andExpect(jsonPath("$.location").doesNotExist())
                    .andExpect(header().string("Deprecation", "@1797292800"))
                    .andExpect(header().string("Sunset", "Wed, 30 Jun 2027 23:59:59 GMT"))
                    .andExpect(header().string(HttpHeaders.LINK, containsString("rel=\"sunset\"")));
        }
    }

    @Test
    void aVersion2DevolveCoordenadasNumericas() throws Exception {
        for (var request : new RequestBuilder[]{
                get("/benches/1").header("API-Version", "2.0"),
                get("/benches/1?version=2.0"),
                get("/benches/1").accept(MediaType.parseMediaType("application/json;v=2.0"))}) {
            mvc.perform(request)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.benchID").value(1))
                    .andExpect(jsonPath("$.cords").doesNotExist())
                    .andExpect(jsonPath("$.location.latitude").isNumber())
                    .andExpect(jsonPath("$.location.longitude").isNumber())
                    .andExpect(jsonPath("$._links.self.href").exists())
                    .andExpect(header().exists(HttpHeaders.ETAG))
                    .andExpect(header().doesNotExist("Deprecation"))
                    .andExpect(header().doesNotExist("Sunset"));
        }
    }

    @Test
    void soEseEndpointEstaObsoletoEUnhaVersionDescoñecidaE400() throws Exception {
        // El resto de la API sigue en 1.0 sin avisos de obsolescencia.
        mvc.perform(get("/benches").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Deprecation"));
        mvc.perform(get("/valoraciones").param("size", "1").header("API-Version", "2.0"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Deprecation"));
        mvc.perform(get("/benches/1").header("API-Version", "3.0"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail", containsString("versión")));
    }
}
