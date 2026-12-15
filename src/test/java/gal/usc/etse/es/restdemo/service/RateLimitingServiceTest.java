package gal.usc.etse.es.restdemo.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Comprueba los cubos de Bucket4j del limitador de peticiones: ráfaga, cuota diaria,
 * aislamiento entre clientes, límites por endpoint, cabeceras y clave de cada cliente.
 */
class RateLimitingServiceTest {

    private static RateLimitingService service(long capacity, long quota) {
        return new RateLimitingService(true, capacity, Duration.ofMinutes(1), quota, Duration.ofDays(1), true);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void consumeAtaACapacidadeERexeitaARáfaga() {
        RateLimitingService service = service(3, 100);

        for (long expected = 2; expected >= 0; expected--) {
            RateLimitingService.Result result = service.consume("ip:10.0.0.1");
            assertThat(result.consumed()).isTrue();
            assertThat(result.limit()).isEqualTo(3);
            assertThat(result.remaining()).isEqualTo(expected);
            assertThat(result.retryAfterSeconds()).isZero();
            assertThat(result.quota()).isNotNull();
        }

        RateLimitingService.Result rejected = service.consume("ip:10.0.0.1");
        assertThat(rejected.consumed()).isFalse();
        assertThat(rejected.quotaExceeded()).isFalse();
        assertThat(rejected.remaining()).isZero();
        // 3 tokens por minuto con recarga gradual: uno cada 20 s.
        assertThat(rejected.retryAfterSeconds()).isBetween(1L, 20L);
        assertThat(rejected.resetSeconds()).isBetween(1L, 60L);
        assertThat(rejected.quota().remaining()).isEqualTo(97);
    }

    @Test
    void aCotaEsgotadaRexeitaAíndaQueQuedeRáfaga() {
        RateLimitingService service = service(10, 2);

        assertThat(service.consume("user:ana").consumed()).isTrue();
        RateLimitingService.Result last = service.consume("user:ana");
        assertThat(last.consumed()).isTrue();
        assertThat(last.quota().remaining()).isZero();
        assertThat(last.remaining()).isZero();

        RateLimitingService.Result rejected = service.consume("user:ana");
        assertThat(rejected.consumed()).isFalse();
        assertThat(rejected.quotaExceeded()).isTrue();
        // La cuota diaria se recarga de golpe al acabar el día.
        assertThat(rejected.retryAfterSeconds()).isGreaterThan(Duration.ofHours(23).toSeconds());
    }

    @Test
    void cadaClienteTenOSeuCubo() {
        RateLimitingService service = service(1, 100);

        assertThat(service.consume("user:ana").consumed()).isTrue();
        assertThat(service.consume("user:ana").consumed()).isFalse();
        assertThat(service.consume("user:bruno").consumed()).isTrue();
        assertThat(service.consume("ip:10.0.0.1").consumed()).isTrue();
    }

    @Test
    void oLímiteDeEndpointÉIndependenteDoGlobal() {
        RateLimitingService service = service(100, 1000);

        assertThat(service.consume("ip:10.0.0.1|register", 2, Duration.ofHours(1)).consumed()).isTrue();
        RateLimitingService.Result second = service.consume("ip:10.0.0.1|register", 2, Duration.ofHours(1));
        assertThat(second.consumed()).isTrue();
        assertThat(second.limit()).isEqualTo(2);
        assertThat(second.quota()).isNull();

        RateLimitingService.Result rejected = service.consume("ip:10.0.0.1|register", 2, Duration.ofHours(1));
        assertThat(rejected.consumed()).isFalse();
        // 2 por hora: un token cada 30 minutos.
        assertThat(rejected.retryAfterSeconds()).isBetween(Duration.ofMinutes(29).toSeconds(), Duration.ofMinutes(30).toSeconds());
        // El cubo global del mismo cliente no se ha tocado.
        assertThat(service.consume("ip:10.0.0.1").remaining()).isEqualTo(99);
    }

    @Test
    void escribeAsCabeceiras() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service(5, 100).consume("ip:10.0.0.1").applyTo(response);

        assertThat(response.getHeader("X-Rate-Limit-Limit")).isEqualTo("5");
        assertThat(response.getHeader("X-Rate-Limit-Remaining")).isEqualTo("4");
        assertThat(response.getHeader("X-RateLimit-Limit")).isEqualTo("5");
        assertThat(response.getHeader("X-RateLimit-Remaining")).isEqualTo("4");
        assertThat(response.getHeader("X-RateLimit-Reset")).isEqualTo("12");
        assertThat(response.getHeader("X-Quota-Limit")).isEqualTo("100");
        assertThat(response.getHeader("X-Quota-Remaining")).isEqualTo("99");
    }

    @Test
    void aClaveÉOUsuarioDoJwtOuAIp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.1.2.3");
        assertThat(RateLimitingService.clientKey(request)).isEqualTo("ip:10.1.2.3");

        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertThat(RateLimitingService.clientKey(request)).isEqualTo("ip:10.1.2.3");

        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("ana", null, List.of()));
        assertThat(RateLimitingService.clientKey(request)).isEqualTo("user:ana");
    }

    @Test
    void rexeitaLímitesNonPositivos() {
        assertThatThrownBy(() -> service(0, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitingService(true, 1, Duration.ZERO, 1, Duration.ofDays(1), true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
