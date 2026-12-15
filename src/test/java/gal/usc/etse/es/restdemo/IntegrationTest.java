package gal.usc.etse.es.restdemo;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base de los tests de integración: aplicación completa (seguridad, MVC y JPA) sobre un
 * PostgreSQL efímero con los datos de ejemplo de {@code src/main/resources/sql}. Las
 * subclases que no cambian propiedades comparten contexto y base de datos, así que crean sus
 * propios usuarios con {@link #newUser()} para no depender del orden de ejecución.
 *
 * <p>Los tests hacen muchas peticiones seguidas desde 127.0.0.1, por eso se suben los
 * límites globales y se desactivan los de cada endpoint; {@code RateLimitIntegrationTest}
 * los vuelve a bajar con {@code @TestPropertySource}.
 */
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false",
        "benchmarks.rate-limit.capacity=1000000",
        "benchmarks.rate-limit.quota=1000000",
        "benchmarks.rate-limit.endpoints.enabled=false"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {
    protected static final String JSON_PATCH = "application/json-patch+json";
    protected static final String PNG_1X1 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYGAAAAAEAAH2FzhVAAAAAElFTkSuQmCC";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JsonMapper mapper;

    // Espía para contar los intentos de autenticación en los tests de reintentos.
    @MockitoSpyBean
    protected AuthenticationManager authenticationManager;

    /** Inicia sesión y devuelve la cabecera {@code Authorization} ({@code "Bearer ..."}). */
    protected String login(String user, String password) throws Exception {
        return loginResult(user, password).getResponse().getHeader(HttpHeaders.AUTHORIZATION);
    }

    protected MvcResult loginResult(String user, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"" + user + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isNoContent())
                .andReturn();
    }

    /** Registra un usuario con identificador único (contraseña {@code Contrasinal1}) y devuelve su userID. */
    protected String newUser() throws Exception {
        String id = "test." + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"" + id + "\",\"password\":\"Contrasinal1\"}"))
                .andExpect(status().isCreated());
        return id;
    }

    protected JsonNode json(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    /** Sube una imagen PNG de 1x1 y devuelve su photoID. */
    protected long uploadPhoto(String token) throws Exception {
        return json(mvc.perform(post("/photos").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"data\":\"" + PNG_1X1 + "\"}"))
                .andExpect(status().isCreated())
                .andReturn()).get("photoID").asLong();
    }
}
