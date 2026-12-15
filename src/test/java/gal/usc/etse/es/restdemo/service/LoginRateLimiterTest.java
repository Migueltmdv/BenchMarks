package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.exception.TooManyLoginAttemptsException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Comprueba el bloqueo de inicio de sesión por fallos repetidos, tanto por usuario como por IP.
 * Se instancia directamente con umbrales bajos para no depender de la configuración.
 */
class LoginRateLimiterTest {
    @Test
    void bloqueaTrasSuperarOsFallosDoUsuario() {
        var limiter = new LoginRateLimiter(2, 10, Duration.ofMinutes(5), Duration.ofMinutes(15));

        limiter.onFailure("1.2.3.4", "user");
        limiter.checkAllowed("1.2.3.4", "user");
        limiter.onFailure("1.2.3.4", "user");

        assertThatThrownBy(() -> limiter.checkAllowed("1.2.3.4", "user"))
                .isInstanceOf(TooManyLoginAttemptsException.class)
                .satisfies(error -> assertThat(((TooManyLoginAttemptsException) error).getRetryAfterSeconds()).isPositive());
    }

    @Test
    void unLoginCorrectoLimpaOsFallosDoUsuario() {
        var limiter = new LoginRateLimiter(2, 10, Duration.ofMinutes(5), Duration.ofMinutes(15));

        limiter.onFailure("1.2.3.4", "user");
        limiter.onSuccess("user");
        limiter.onFailure("1.2.3.4", "user");

        limiter.checkAllowed("1.2.3.4", "user");
    }

    @Test
    void bloqueaPorIpAunqueCambieDeUsuario() {
        var limiter = new LoginRateLimiter(5, 2, Duration.ofMinutes(5), Duration.ofMinutes(15));

        limiter.onFailure("1.2.3.4", "a");
        limiter.onFailure("1.2.3.4", "b");

        assertThatThrownBy(() -> limiter.checkAllowed("1.2.3.4", "c"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }
}
