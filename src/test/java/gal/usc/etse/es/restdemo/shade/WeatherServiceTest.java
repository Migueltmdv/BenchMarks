package gal.usc.etse.es.restdemo.shade;

import gal.usc.etse.es.restdemo.shade.WeatherService.Status;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Comprueba el fallback, el rango de fechas admitido y el circuit breaker de {@link WeatherService}.
 *
 * <p>Va sin Spring y con un reloj manipulable para controlar la apertura del circuito; la caché
 * y los reintentos dependen de proxies de Spring y se prueban en {@link ShadeIntegrationTest}.
 */
class WeatherServiceTest {
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final OpenMeteoClient client = mock(OpenMeteoClient.class);
    private final MutableClock clock = new MutableClock();
    private final WeatherCircuitBreaker circuit = new WeatherCircuitBreaker(2, Duration.ofMinutes(1), clock);
    private final WeatherService service = new WeatherService(client, circuit);
    private final LocalDate today = LocalDate.now(MADRID);

    @Test
    void returnsCloudCoverWhenServiceAnswers() {
        when(client.hourlyCloudCover(42.88, -8.55, today, MADRID)).thenReturn(Map.of(12, 30));

        var result = service.cloudCover(42.88, -8.55, today, MADRID);

        assertTrue(result.available());
        assertEquals(30, result.at(12));
        assertNull(result.at(13));
    }

    @Test
    void datesOutsideOpenMeteoRangeDoNotCallTheService() {
        assertEquals(Status.OUT_OF_RANGE, service.cloudCover(0, 0, today.plusDays(WeatherService.MAX_DAYS_AHEAD + 1), MADRID).status());
        assertEquals(Status.OUT_OF_RANGE, service.cloudCover(0, 0, today.minusDays(WeatherService.MAX_DAYS_BEHIND + 1), MADRID).status());
        verifyNoInteractions(client);
    }

    @Test
    void circuitOpensAfterRepeatedFailuresAndClosesAfterASuccessfulProbe() {
        when(client.hourlyCloudCover(anyDouble(), anyDouble(), any(), any()))
                .thenThrow(new ResourceAccessException("timeout"))
                .thenThrow(new HttpServerErrorException(HttpStatus.BAD_GATEWAY))
                .thenReturn(Map.of(12, 10));

        assertEquals(Status.UNAVAILABLE, service.cloudCover(0, 0, today, MADRID).status());
        assertEquals(WeatherCircuitBreaker.State.CLOSED, circuit.state());
        assertEquals(Status.UNAVAILABLE, service.cloudCover(0, 0, today, MADRID).status());
        assertEquals(WeatherCircuitBreaker.State.OPEN, circuit.state());

        // Con el circuito abierto, el fallback es inmediato y no se llama al servicio.
        assertEquals(Status.CIRCUIT_OPEN, service.cloudCover(0, 0, today, MADRID).status());
        verify(client, times(2)).hourlyCloudCover(anyDouble(), anyDouble(), any(), any());

        // Pasado el tiempo queda semiabierto: se prueba una vez y el éxito lo cierra.
        clock.advance(Duration.ofMinutes(1));
        assertEquals(WeatherCircuitBreaker.State.HALF_OPEN, circuit.state());
        assertTrue(service.cloudCover(0, 0, today, MADRID).available());
        assertEquals(WeatherCircuitBreaker.State.CLOSED, circuit.state());
    }

    @Test
    void failureWhileHalfOpenReopensTheCircuit() {
        circuit.recordFailure();
        circuit.recordFailure();
        clock.advance(Duration.ofMinutes(2));
        when(client.hourlyCloudCover(anyDouble(), anyDouble(), any(), any())).thenThrow(new ResourceAccessException("timeout"));

        assertEquals(Status.UNAVAILABLE, service.cloudCover(0, 0, today, MADRID).status());
        assertEquals(WeatherCircuitBreaker.State.OPEN, circuit.state());
    }

    @Test
    void clientErrorsFallBackWithoutOpeningTheCircuit() {
        when(client.hourlyCloudCover(anyDouble(), anyDouble(), any(), any()))
                .thenThrow(new HttpClientErrorException(HttpStatus.BAD_REQUEST));

        for (int i = 0; i < 3; i++) {
            assertEquals(Status.UNAVAILABLE, service.cloudCover(0, 0, today, MADRID).status());
        }
        assertEquals(WeatherCircuitBreaker.State.CLOSED, circuit.state());
    }

    @Test
    void concurrencyRejectionIsNotSwallowed() {
        when(client.hourlyCloudCover(anyDouble(), anyDouble(), any(), any()))
                .thenThrow(new InvocationRejectedException("limit", client));

        assertThrows(InvocationRejectedException.class, () -> service.cloudCover(0, 0, today, MADRID));
        assertEquals(WeatherCircuitBreaker.State.CLOSED, circuit.state());
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-15T10:00:00Z");

        void advance(Duration duration) { now = now.plus(duration); }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
