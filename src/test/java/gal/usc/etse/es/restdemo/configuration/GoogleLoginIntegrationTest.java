package gal.usc.etse.es.restdemo.configuration;

import gal.usc.etse.es.restdemo.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba el inicio de sesión con Google (OIDC): registro, acceso posterior y vinculación
 * con una cuenta local, exigiendo siempre la sesión del navegador que completó la verificación.
 *
 * <p>No se habla con Google: {@code verifiedBrowser} deja en la sesión el mismo estado que
 * guarda la aplicación tras un login de Google correcto (por eso el test vive en este
 * paquete: {@code rememberVerifiedLogin} no es público). Las credenciales son ficticias y
 * solo sirven para activar la configuración de OAuth2.
 */
@TestPropertySource(properties = {
        "benchmarks.google.enabled=true", "GOOGLE_CLIENT_ID=test-client", "GOOGLE_CLIENT_SECRET=test-secret"
})
class GoogleLoginIntegrationTest extends IntegrationTest {
    @Test
    void startsOidcAndRequiresTheVerifiedBrowserSession() throws Exception {
        mvc.perform(get("/oauth2/authorization/google"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string(HttpHeaders.LOCATION, startsWith("https://accounts.google.com/")));

        GoogleBrowser browser = verifiedBrowser("signup-" + UUID.randomUUID());
        mvc.perform(post("/auth/google/complete").contentType(MediaType.APPLICATION_JSON)
                        .content(browser.payload("novo.usuario")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/auth/google/complete").session(browser.session()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowToken\":\"invalid\",\"userID\":\"novo.usuario\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/benches/favorites").session(browser.session()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registersThenSignsInWithGoogleWithoutRecreatingTheAccount() throws Exception {
        String subject = "signup-" + UUID.randomUUID();
        GoogleBrowser first = verifiedBrowser(subject);
        mvc.perform(post("/auth/google/complete").session(first.session()).contentType(MediaType.APPLICATION_JSON)
                        .content(first.payload("user")))
                .andExpect(status().isConflict());

        String userId = "google." + UUID.randomUUID().toString().substring(0, 8);
        var signedIn = mvc.perform(post("/auth/google/complete").session(first.session()).contentType(MediaType.APPLICATION_JSON)
                        .content(first.payload(userId)))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.AUTHORIZATION, startsWith("Bearer ")))
                .andExpect(cookie().httpOnly("RefreshToken", true))
                .andReturn();
        mvc.perform(get("/users/" + userId).header(HttpHeaders.AUTHORIZATION,
                        signedIn.getResponse().getHeader(HttpHeaders.AUTHORIZATION)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.userID").value(userId));
        mvc.perform(post("/auth/google/complete").session(first.session()).contentType(MediaType.APPLICATION_JSON)
                        .content(first.payload(null)))
                .andExpect(status().isForbidden());

        GoogleBrowser returning = verifiedBrowser(subject);
        mvc.perform(get("/auth/google/status").session(returning.session()))
                .andExpect(jsonPath("$.registered").value(true));
        mvc.perform(post("/auth/google/complete").session(returning.session()).contentType(MediaType.APPLICATION_JSON)
                        .content(returning.payload(null)))
                .andExpect(status().isNoContent());
    }

    @Test
    void linkingRequiresAValidLocalSessionAndRejectsAnIdentityAlreadyLinkedElsewhere() throws Exception {
        String userId = newUser();
        String bearer = login(userId, "Contrasinal1");
        String subject = "link-" + UUID.randomUUID();
        GoogleBrowser browser = verifiedBrowser(subject);
        mvc.perform(post("/auth/google/link").session(browser.session()).contentType(MediaType.APPLICATION_JSON)
                        .content(browser.payload(userId)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/google/link").session(browser.session()).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content(browser.payload("user")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/auth/google/link").session(browser.session()).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content(browser.payload(userId)))
                .andExpect(status().isNoContent());

        GoogleBrowser other = verifiedBrowser(subject);
        mvc.perform(post("/auth/google/link").session(other.session()).header(HttpHeaders.AUTHORIZATION, login("user", "1234"))
                        .contentType(MediaType.APPLICATION_JSON).content(other.payload("user")))
                .andExpect(status().isConflict());
    }

    private GoogleBrowser verifiedBrowser(String subject) {
        var request = new MockHttpServletRequest();
        GoogleLoginConfiguration.rememberVerifiedLogin(request, subject);
        var pending = GoogleLoginConfiguration.pending(request).orElseThrow();
        return new GoogleBrowser((MockHttpSession) request.getSession(false), pending.flowToken());
    }

    private record GoogleBrowser(MockHttpSession session, String token) {
        String payload(String userId) {
            return "{\"flowToken\":\"" + token + "\"" + (userId == null ? "" : ",\"userID\":\"" + userId + "\"") + "}";
        }
    }
}
