package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprueba que el contrato OpenAPI ({@code /docs/oas}) se genera y describe la API real:
 * cada operación tiene resumen, descripción y sus códigos de respuesta (los errores como
 * {@code application/problem+json}), los parámetros están descritos y los endpoints
 * públicos no piden token ni anuncian 401/403.
 */
class OpenApiIntegrationTest extends IntegrationTest {
    private JsonNode spec() throws Exception {
        return json(mvc.perform(get("/docs/oas")).andExpect(status().isOk()).andReturn());
    }

    @Test
    void oContratoTenOsMetadatosEOsEsquemasDeSeguridade() throws Exception {
        JsonNode spec = spec();
        assertThat(spec.at("/info/title").asString()).isEqualTo("BenchMarks API");
        assertThat(spec.at("/info/license/name").asString()).isEqualTo("Apache 2.0");
        assertThat(spec.at("/components/securitySchemes/jwt/scheme").asString()).isEqualTo("bearer");
        assertThat(spec.at("/components/securitySchemes/refresh/in").asString()).isEqualTo("cookie");
        assertThat(spec.at("/components/securitySchemes/refresh/name").asString()).isEqualTo("RefreshToken");
        assertThat(spec.at("/paths/~1auth~1refresh/post/security/0/refresh").isArray()).isTrue();
    }

    @Test
    void asOperacionsDocumentanOsCodigosReais() throws Exception {
        JsonNode paths = spec().get("paths");
        Map<String, List<String>> expected = Map.of(
                "/benches|post", List.of("201", "400", "401", "403", "404", "415", "429"),
                "/benches/{id}|get", List.of("200", "304", "400", "404", "406", "429"),
                "/benches/{id}|patch", List.of("200", "400", "401", "403", "404", "412", "415", "422", "429"),
                "/benches/{id}|delete", List.of("204", "401", "403", "404", "412", "429"),
                "/valoraciones|post", List.of("201", "409"),
                "/valoraciones/{id}|patch", List.of("412", "422"),
                "/bench-lists/{id}/map|get", List.of("200", "404", "406"),
                "/benches/{id}/shade|get", List.of("200", "400", "404", "503"));
        expected.forEach((key, codes) -> {
            String[] parts = key.split("\\|");
            JsonNode responses = paths.get(parts[0]).get(parts[1]).get("responses");
            assertThat(responses.propertyNames()).as(key).containsAll(codes);
        });
        assertThat(paths.at("/~1benches/post/responses/201/headers/Location").isMissingNode()).isFalse();
        assertThat(paths.at("/~1benches~1{id}/patch/responses/412/content/application~1problem+json").isMissingNode()).isFalse();
        assertThat(paths.at("/~1benches~1{id}/get/responses/200/headers/ETag").isMissingNode()).isFalse();
        assertThat(paths.at("/~1auth~1register/post/responses/429/headers/Retry-After").isMissingNode()).isFalse();
    }

    @Test
    void cadaOperacionTenResumoDescricionEParametrosDocumentados() throws Exception {
        JsonNode paths = spec().get("paths");
        List<String> problems = new ArrayList<>();
        for (String path : paths.propertyNames()) {
            for (String method : paths.get(path).propertyNames()) {
                JsonNode operation = paths.get(path).get(method);
                String id = method.toUpperCase() + " " + path;
                if (operation.path("summary").asString("").isBlank()) problems.add(id + ": sen summary");
                if (operation.path("description").asString("").isBlank()) problems.add(id + ": sen description");
                for (JsonNode parameter : operation.path("parameters")) {
                    if (parameter.path("description").asString("").isBlank()) {
                        problems.add(id + ": parámetro " + parameter.get("name").asString() + " sen descrición");
                    }
                }
                for (String code : operation.get("responses").propertyNames()) {
                    if (code.startsWith("4") || code.startsWith("5")) {
                        if (operation.at("/responses/" + code + "/content/application~1problem+json").isMissingNode()) {
                            problems.add(id + ": " + code + " sen application/problem+json");
                        }
                    }
                }
            }
        }
        assertThat(problems).isEmpty();
    }

    @Test
    void osEndpointsPublicosNonPidenTokenNinAnuncian401() throws Exception {
        JsonNode paths = spec().get("paths");
        for (String[] op : new String[][]{{"/benches/{id}", "get"}, {"/benches/cursor", "get"}, {"/valoraciones", "get"},
                {"/valoraciones/{id}", "get"}, {"/photos/{id}", "get"}, {"/photos/{id}/image", "get"},
                {"/bench-lists/public", "get"}, {"/users/{id}/profile", "get"}, {"/auth/register", "post"}}) {
            JsonNode operation = paths.get(op[0]).get(op[1]);
            assertThat(operation.get("security").isEmpty()).as(op[0]).isTrue();
            assertThat(operation.get("responses").has("401")).as(op[0]).isFalse();
            assertThat(operation.get("responses").has("403")).as(op[0]).isFalse();
        }
        // Seguridad opcional: sin token o con JWT (por ejemplo, para liked=true).
        JsonNode list = paths.at("/~1benches/get/security");
        assertThat(list.size()).isEqualTo(2);
        assertThat(list.get(0).isEmpty()).isTrue();
        assertThat(list.get(1).has("jwt")).isTrue();
        // Las operaciones protegidas heredan el requisito global de JWT.
        assertThat(spec().at("/security/0/jwt").isArray()).isTrue();
        assertThat(paths.at("/~1benches/post/security").isMissingNode()).isTrue();
    }
}
