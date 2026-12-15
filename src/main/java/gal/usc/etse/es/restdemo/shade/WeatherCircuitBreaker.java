package gal.usc.etse.es.restdemo.shade;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Circuit breaker mínimo para Open-Meteo. Spring Framework 7 trae @Retryable y @ConcurrencyLimit, pero no
 * circuit breaker; para algo más completo (ventanas deslizantes, métricas) se usaría Resilience4j.
 * Evita que, con Open-Meteo caído, cada petición pague los reintentos y los timeouts antes del fallback.
 * <ul>
 *     <li>CLOSED: se llama al servicio. Tras {@code failureThreshold} fallos seguidos pasa a OPEN.</li>
 *     <li>OPEN: durante {@code openDuration} no se llama; WeatherService responde con el fallback.</li>
 *     <li>HALF_OPEN: pasado ese tiempo se vuelve a probar. Un éxito lo cierra; un fallo lo reabre.</li>
 * </ul>
 */
@Component
public class WeatherCircuitBreaker {
    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final int failureThreshold;
    private final Duration openDuration;
    private final Clock clock;

    private int consecutiveFailures;
    private Instant openUntil;

    @Autowired
    public WeatherCircuitBreaker(@Value("${benchmarks.weather.circuit.failure-threshold:3}") int failureThreshold,
                                 @Value("${benchmarks.weather.circuit.open-duration:PT1M}") Duration openDuration) {
        this(failureThreshold, openDuration, Clock.systemUTC());
    }

    /** Con reloj inyectable para probar las transiciones sin esperar. */
    WeatherCircuitBreaker(int failureThreshold, Duration openDuration, Clock clock) {
        this.failureThreshold = Math.max(1, failureThreshold);
        this.openDuration = openDuration;
        this.clock = clock;
    }

    public synchronized State state() {
        if (openUntil == null) return State.CLOSED;
        return clock.instant().isBefore(openUntil) ? State.OPEN : State.HALF_OPEN;
    }

    /** false mientras el circuito está abierto: no hay que llamar al servicio externo. */
    public boolean allowRequest() {
        return state() != State.OPEN;
    }

    public synchronized void recordSuccess() {
        consecutiveFailures = 0;
        openUntil = null;
    }

    public synchronized void recordFailure() {
        consecutiveFailures++;
        if (state() == State.HALF_OPEN || consecutiveFailures >= failureThreshold) {
            openUntil = clock.instant().plus(openDuration);
        }
    }

    /** Vuelve a CLOSED; lo usan los tests para no arrastrar el estado de una prueba a otra. */
    public synchronized void reset() {
        recordSuccess();
    }
}
