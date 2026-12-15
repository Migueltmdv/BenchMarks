package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba el límite de peticiones y la cuota: cabeceras informativas, 429 con
 * {@code Retry-After} y ProblemDetail, un cubo por usuario y el límite propio de
 * {@code POST /auth/register}.
 *
 * <p>Baja los límites con {@code @TestPropertySource} (lo que crea un contexto aparte) y cada
 * test usa IPs y usuarios nuevos para no compartir cubos con los demás.
 */
@TestPropertySource(properties = {
        "benchmarks.rate-limit.capacity=25",
        "benchmarks.rate-limit.quota=1000",
        "benchmarks.rate-limit.endpoints.enabled=true"
})
class RateLimitIntegrationTest extends IntegrationTest {
    private static final int CAPACITY = 25;
    private static final int REGISTER_CAPACITY = 20;
    private static final AtomicInteger IPS = new AtomicInteger();

    private static String newIp() {
        return "10.77.0." + IPS.incrementAndGet();
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private String registerFrom(String ip) throws Exception {
        String id = "rl." + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/auth/register").with(from(ip)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"" + id + "\",\"password\":\"Contrasinal1\"}"))
                .andExpect(status().isCreated())
                // El límite propio del endpoint sustituye al global en las cabeceras.
                .andExpect(header().string("X-Rate-Limit-Limit", String.valueOf(REGISTER_CAPACITY)));
        return id;
    }

    private String loginFrom(String ip, String user) throws Exception {
        return mvc.perform(post("/auth/login").with(from(ip)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"" + user + "\",\"password\":\"Contrasinal1\"}"))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getHeader(HttpHeaders.AUTHORIZATION);
    }

    private String newSession(String ip) throws Exception {
        return loginFrom(ip, registerFrom(ip));
    }

    @Test
    void asRespostasLevanAsCabeceirasDoLímiteEDaCota() throws Exception {
        String ip = newIp();
        String bearer = newSession(ip);

        mvc.perform(get("/benches?size=1").with(from(ip)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Rate-Limit-Limit", String.valueOf(CAPACITY)))
                .andExpect(header().string("X-Rate-Limit-Remaining", String.valueOf(CAPACITY - 1)))
                .andExpect(header().string("X-RateLimit-Limit", String.valueOf(CAPACITY)))
                .andExpect(header().string("X-RateLimit-Remaining", String.valueOf(CAPACITY - 1)))
                .andExpect(header().exists("X-RateLimit-Reset"))
                .andExpect(header().string("X-Quota-Limit", "1000"))
                .andExpect(header().string("X-Quota-Remaining", "999"));

        // Sin token en una ruta protegida: 401, pero cuenta (por IP) porque el límite va antes de la autorización.
        mvc.perform(get("/benches/liked").with(from(ip)))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("X-Rate-Limit-Remaining"));
    }

    @Test
    void aoSuperarOLímiteResponde429ConRetryAfterEProblemDetail() throws Exception {
        String ip = newIp();
        String bearer = newSession(ip);

        for (int i = 0; i < CAPACITY; i++) {
            mvc.perform(get("/benches?size=1").with(from(ip)).header(HttpHeaders.AUTHORIZATION, bearer))
                    .andExpect(status().isOk());
        }

        MvcResult rejected = mvc.perform(get("/benches?size=1").with(from(ip)).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.type").value("/error/too-many-requests"))
                .andExpect(jsonPath("$.detail").value(startsWith("Demasiadas peticións. Agarda ")))
                .andExpect(jsonPath("$.instance").value("/benches"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(header().string("X-Rate-Limit-Remaining", "0"))
                .andReturn();
        assertThat(rejected.getResponse().getHeaders(HttpHeaders.RETRY_AFTER)).hasSize(1);
        assertThat(rejected.getResponse().getHeaders("X-Rate-Limit-Limit")).hasSize(1);
        long retryAfter = Long.parseLong(rejected.getResponse().getHeader(HttpHeaders.RETRY_AFTER));
        // 25 por minuto con recarga gradual: una petición nueva cada 2,4 s.
        assertThat(retryAfter).isBetween(1L, 3L);

        // También cuando el cliente pide una imagen, como hace la SPA con /photos/{id}/image.
        mvc.perform(get("/photos/1/image").with(from(ip)).header(HttpHeaders.AUTHORIZATION, bearer)
                        .accept(MediaType.IMAGE_PNG))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void dousUsuariosDesdeAMesmaIpNonCompartenCubo() throws Exception {
        String ip = newIp();
        String ana = newSession(ip);
        String bruno = newSession(ip);

        for (int i = 0; i < CAPACITY; i++) {
            mvc.perform(get("/benches?size=1").with(from(ip)).header(HttpHeaders.AUTHORIZATION, ana))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/benches?size=1").with(from(ip)).header(HttpHeaders.AUTHORIZATION, ana))
                .andExpect(status().isTooManyRequests());

        mvc.perform(get("/benches?size=1").with(from(ip)).header(HttpHeaders.AUTHORIZATION, bruno))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Rate-Limit-Remaining", String.valueOf(CAPACITY - 1)));
    }

    @Test
    void oRexistroTenUnLímitePropioPorCliente() throws Exception {
        String ip = newIp();
        // El interceptor cuenta antes de validar el cuerpo: los registros no válidos también gastan intentos.
        for (int i = 0; i < REGISTER_CAPACITY; i++) {
            mvc.perform(post("/auth/register").with(from(ip)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest());
        }

        MvcResult rejected = mvc.perform(post("/auth/register").with(from(ip)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("/error/too-many-requests"))
                .andExpect(jsonPath("$.detail").value(startsWith("Demasiadas peticións a este recurso")))
                .andExpect(header().string("X-Rate-Limit-Limit", String.valueOf(REGISTER_CAPACITY)))
                .andExpect(header().string("X-Rate-Limit-Remaining", "0"))
                .andReturn();
        // 20 por hora: un intento nuevo cada 3 minutos.
        assertThat(Long.parseLong(rejected.getResponse().getHeader(HttpHeaders.RETRY_AFTER))).isBetween(170L, 180L);

        // Otra IP tiene su propio cubo.
        registerFrom(newIp());
    }

    @Test
    void osEstáticosOHealthEADocumentaciónNonContan() throws Exception {
        mvc.perform(get("/actuator/health").with(from(newIp())))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-Rate-Limit-Limit"));
        mvc.perform(get("/index.html").with(from(newIp())))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-Rate-Limit-Limit"));
        // La documentación tampoco cuenta, y describe el 429 con Retry-After.
        mvc.perform(get("/docs/oas").with(from(newIp())))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-Rate-Limit-Limit"))
                .andExpect(jsonPath("$.paths['/auth/register'].post.responses['429'].headers['Retry-After']").exists());
    }
}
