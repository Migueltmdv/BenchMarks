package gal.usc.etse.es.restdemo;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba la autenticación y la gestión de credenciales: 401 frente a 403, renovación del
 * JWT solo con la cookie de refresh (rotación, caducidad y uso concurrente), logout, cambio de
 * contraseña, validación del registro y que el listado de usuarios no expone datos privados.
 */
class AuthenticationIntegrationTest extends IntegrationTest {
    private static final String REFRESH_COOKIE = "RefreshToken";

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void oListadoDeUsuariosManténAVersiónPaxinada() throws Exception {
        String bearer = login("user", "1234");
        mvc.perform(get("/users?size=2&sort=userID").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(2))
                .andExpect(jsonPath("$._embedded.users.length()").value(2));
        mvc.perform(get("/users?size=2&sort=userID").header(HttpHeaders.AUTHORIZATION, bearer)
                        .header("API-Version", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.users.length()").value(2));
        mvc.perform(get("/users").header(HttpHeaders.AUTHORIZATION, bearer).header("API-Version", "0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void oListadoDeUsuariosNonExpónADataDeNacemento() throws Exception {
        String bearer = login("user", "1234");
        mvc.perform(get("/users?size=1&sort=userID").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._embedded.users[0].userID").exists())
                .andExpect(jsonPath("$._embedded.users[0].birthday").doesNotExist());
    }

    @Test
    void cambiarOContrasinalEsixeOActualEInvalidaOsRefreshTokens() throws Exception {
        String user = newUser();
        MvcResult session = loginResult(user, "Contrasinal1");
        String bearer = session.getResponse().getHeader(HttpHeaders.AUTHORIZATION);
        Cookie refresh = session.getResponse().getCookie(REFRESH_COOKIE);

        // Sin la contraseña actual, o con una incorrecta, responde 400.
        mvc.perform(put("/users/" + user).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"NovoContrasinal1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("O contrasinal actual non é correcto"));
        mvc.perform(put("/users/" + user).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"incorrecto\",\"password\":\"NovoContrasinal1\"}"))
                .andExpect(status().isBadRequest());

        // Con la contraseña actual correcta se cambia y se invalida el refresh token anterior.
        mvc.perform(put("/users/" + user).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Contrasinal1\",\"password\":\"NovoContrasinal1\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/auth/refresh").cookie(refresh)).andExpect(status().isUnauthorized());

        // La contraseña antigua ya no vale y la nueva sí.
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"" + user + "\",\"password\":\"Contrasinal1\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"" + user + "\",\"password\":\"NovoContrasinal1\"}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void sinTokenResponde401ConWwwAuthenticateYProblemDetail() throws Exception {
        // El catálogo es público, pero los favoritos de la cuenta activa necesitan sesión.
        mvc.perform(get("/benches/favorites"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").exists())
                .andExpect(jsonPath("$.type").value("/error/unauthorized"))
                .andExpect(jsonPath("$.instance").value("/benches/favorites"))
                .andExpect(jsonPath("$.detail").value("Precisas iniciar sesión"));
    }

    @Test
    void tokenInvalidoResponde401() throws Exception {
        mvc.perform(get("/benches").header(HttpHeaders.AUTHORIZATION, "Bearer non.e.valido"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.detail", containsString("caducou")));
    }

    @Test
    void conTokenPeroSinPermisoResponde403() throws Exception {
        String token = login("user", "1234");
        mvc.perform(get("/benches").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk());
        mvc.perform(put("/users/admin")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void credenciaisIncorrectasDan401ENonSeReintentan() throws Exception {
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"user\",\"password\":\"mala\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Usuario ou contrasinal incorrectos"));
        verify(authenticationManager, times(1)).authenticate(any());
    }

    @Test
    void refreshSoConACookieDevolveUnJwtNovoERotaOToken() throws Exception {
        Cookie first = loginResult("alba.souto", "1234").getResponse().getCookie(REFRESH_COOKIE);
        assertThat(first).isNotNull();
        assertThat(first.isHttpOnly()).isTrue();
        assertThat(first.getPath()).isEqualTo("/auth");

        // Basta con la cookie: el JWT enviado puede estar caducado y no se tiene en cuenta.
        MvcResult refreshed = mvc.perform(post("/auth/refresh").cookie(first)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token.caducado.xxx"))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.AUTHORIZATION, startsWith("Bearer ")))
                .andReturn();
        Cookie second = refreshed.getResponse().getCookie(REFRESH_COOKIE);
        assertThat(second).isNotNull();
        assertThat(second.getValue()).isNotEqualTo(first.getValue());

        // El JWT nuevo sirve y el refresh token anterior ya no.
        mvc.perform(get("/benches").header(HttpHeaders.AUTHORIZATION, refreshed.getResponse().getHeader(HttpHeaders.AUTHORIZATION)))
                .andExpect(status().isOk());
        mvc.perform(post("/auth/refresh").cookie(first)).andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/refresh").cookie(second)).andExpect(status().isNoContent());
    }

    @Test
    void refreshSenCookieOuConCookieInvalidaResponde401() throws Exception {
        mvc.perform(post("/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.status").value(401));
        mvc.perform(post("/auth/refresh").cookie(new Cookie(REFRESH_COOKIE, "inventado")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void oRefreshTokenGárdaseComoHashEDeixaDeValerCandoCaduca() throws Exception {
        String user = newUser();
        Cookie token = loginResult(user, "Contrasinal1").getResponse().getCookie(REFRESH_COOKIE);
        assertThat(token).isNotNull();
        String stored = jdbc.queryForObject("select token_hash from refresh_tokens where user_id = ?", String.class, user);
        assertThat(stored).matches("[0-9a-f]{64}").isNotEqualTo(token.getValue());

        assertThat(jdbc.update("update refresh_tokens set expires_at = now() - interval '1 second' where user_id = ?", user))
                .isEqualTo(1);
        mvc.perform(post("/auth/refresh").cookie(token)).andExpect(status().isUnauthorized());
    }

    @Test
    void sóUnhaPeticiónPodeRenovarOMesmoToken() throws Exception {
        String user = newUser();
        Cookie token = loginResult(user, "Contrasinal1").getResponse().getCookie(REFRESH_COOKIE);
        assertThat(token).isNotNull();

        var start = new CountDownLatch(1);
        Callable<Integer> refresh = () -> {
            start.await();
            return mvc.perform(post("/auth/refresh").cookie(new Cookie(REFRESH_COOKIE, token.getValue())))
                    .andReturn().getResponse().getStatus();
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(refresh);
            var second = executor.submit(refresh);
            start.countDown();
            assertThat(new int[]{first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(204, 401);
        }
    }

    @Test
    void logoutBorraACookieEInvalidaASesionAinndaQueOJwtCaducase() throws Exception {
        String user = newUser();
        Cookie cookie = loginResult(user, "Contrasinal1").getResponse().getCookie(REFRESH_COOKIE);

        MvcResult logout = mvc.perform(post("/auth/logout").cookie(cookie)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer token.caducado.xxx"))
                .andExpect(status().isNoContent())
                .andReturn();
        Cookie cleared = logout.getResponse().getCookie(REFRESH_COOKIE);
        assertThat(cleared).isNotNull();
        assertThat(cleared.getMaxAge()).isZero();
        assertThat(cleared.getPath()).isEqualTo("/auth");

        mvc.perform(post("/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void rexistroSenDatosOuConContrasinalDebilResponde400ConErros() throws Exception {
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/error/validation"))
                .andExpect(jsonPath("$.errors.userID").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(jsonPath("$.trace").doesNotExist());

        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"con espazos\",\"password\":\"sinmaiuscula1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.userID").exists())
                .andExpect(jsonPath("$.errors.password", containsString("maiúscula")));

        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"curto.pw\",\"password\":\"Ab1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password", containsString("8")));
    }

    @Test
    void rexistroCorrectoNonDevolveOHashEDuplicadoDa409SenDatosInternos() throws Exception {
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"nova.conta\",\"name\":\"Nova\",\"password\":\"Contrasinal1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userID").value("nova.conta"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.roles").doesNotExist());

        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userID\":\"nova.conta\",\"password\":\"Contrasinal1\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("O usuario nova.conta xa existe"))
                .andExpect(jsonPath("$.detail", not(containsString("entity"))));
    }
}
