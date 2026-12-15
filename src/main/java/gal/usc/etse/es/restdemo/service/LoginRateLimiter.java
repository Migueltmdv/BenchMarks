package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.exception.TooManyLoginAttemptsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bloqueo temporal tras varios inicios de sesión fallidos, por usuario (contra quien prueba contraseñas de
 * una cuenta) y por IP (contra quien prueba muchas cuentas). Es independiente del rate limiting general.
 * - En memoria: suficiente para una instancia; con varias haría falta un almacén compartido.
 * - Un login correcto limpia los fallos del usuario, pero no los de la IP, para que no baste con tener
 *   una cuenta válida para saltarse el límite por IP.
 */
@Service
public class LoginRateLimiter {
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final int maxFailuresPerUser;
    private final int maxFailuresPerIp;
    private final Duration window;
    private final Duration lockout;
    private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(
            @Value("${auth.login.rate-limit.max-failures-per-user:5}") int maxFailuresPerUser,
            @Value("${auth.login.rate-limit.max-failures-per-ip:20}") int maxFailuresPerIp,
            @Value("${auth.login.rate-limit.window:PT5M}") Duration window,
            @Value("${auth.login.rate-limit.lockout:PT15M}") Duration lockout) {
        this.maxFailuresPerUser = maxFailuresPerUser;
        this.maxFailuresPerIp = maxFailuresPerIp;
        this.window = window;
        this.lockout = lockout;
    }

    public void checkAllowed(String ip, String userId) {
        Instant now = Instant.now();
        check(key("ip", ip), now);
        check(key("user", userId), now);
    }

    public void onFailure(String ip, String userId) {
        Instant now = Instant.now();
        recordFailure(key("ip", ip), maxFailuresPerIp, now);
        recordFailure(key("user", userId), maxFailuresPerUser, now);
        cleanup(now);
    }

    public void onSuccess(String userId) {
        attempts.remove(key("user", userId));
    }

    private void check(String key, Instant now) {
        Attempts state = attempts.get(key);
        if (state == null) return;

        long retryAfter;
        synchronized (state) {
            if (state.lockedUntil != null && now.isBefore(state.lockedUntil)) {
                retryAfter = Math.max(1, Duration.between(now, state.lockedUntil).toSeconds());
            } else if (state.isExpired(now, window)) {
                attempts.remove(key, state);
                return;
            } else {
                return;
            }
        }
        throw new TooManyLoginAttemptsException(retryAfter);
    }

    private void recordFailure(String key, int maxFailures, Instant now) {
        Attempts state = attempts.computeIfAbsent(key, ignored -> new Attempts(now));
        synchronized (state) {
            if (state.lockedUntil != null && now.isBefore(state.lockedUntil)) {
                return;
            }
            if (state.isExpired(now, window)) {
                state.reset(now);
            }
            state.failures++;
            if (state.failures >= maxFailures) {
                state.lockedUntil = now.plus(lockout);
            }
        }
    }

    // Evita que un atacante que cambia de usuario/IP haga crecer el mapa sin límite.
    private void cleanup(Instant now) {
        if (attempts.size() < CLEANUP_THRESHOLD) return;
        attempts.entrySet().removeIf(entry -> {
            Attempts state = entry.getValue();
            synchronized (state) {
                return state.isExpired(now, window);
            }
        });
    }

    private static String key(String type, String value) {
        return type + ':' + (value == null ? "" : value);
    }

    /** Fallos de un usuario o una IP en la ventana actual; se sincroniza sobre la propia instancia. */
    private static final class Attempts {
        private Instant windowStart;
        private Instant lockedUntil;
        private int failures;

        private Attempts(Instant windowStart) {
            this.windowStart = windowStart;
        }

        private void reset(Instant start) {
            this.windowStart = start;
            this.lockedUntil = null;
            this.failures = 0;
        }

        private boolean isExpired(Instant now, Duration window) {
            return lockedUntil != null ? !now.isBefore(lockedUntil) : now.isAfter(windowStart.plus(window));
        }
    }
}
