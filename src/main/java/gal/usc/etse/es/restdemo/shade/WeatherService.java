package gal.usc.etse.es.restdemo.shade;

import gal.usc.etse.es.restdemo.configuration.CacheConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

/**
 * Fachada sobre el servicio meteorológico externo:
 * <ul>
 *     <li>Caché Caffeine "weather" (1 h) por coordenadas redondeadas + fecha: bancos cercanos comparten entrada
 *         y no se vuelve a llamar a Open-Meteo mientras la predicción esté fresca. Solo se cachean predicciones
 *         válidas: un fallback no debe quedarse guardado una hora.</li>
 *     <li>Fallback controlado: si la fecha está fuera del rango de Open-Meteo, el circuito está abierto o el
 *         servicio falla tras los reintentos, devuelve un resultado sin datos y ShadeService usa solo la
 *         posición del sol (source=ASTRONOMICAL).</li>
 *     <li>InvocationRejectedException (límite de concurrencia) no se captura: es saturación nuestra, no un
 *         fallo de Open-Meteo, y se responde 503 + Retry-After.</li>
 * </ul>
 * La llamada HTTP está en otro bean (OpenMeteoClient) a propósito: @Retryable, @ConcurrencyLimit y
 * @Cacheable funcionan con proxies y no se aplicarían a una llamada dentro de la misma clase.
 */
@Service
public class WeatherService {
    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);

    /** Open-Meteo (API forecast) da predicción hasta 16 días vista (hoy + 15) y hasta 92 días hacia atrás. */
    static final int MAX_DAYS_AHEAD = 15;
    static final int MAX_DAYS_BEHIND = 92;

    private final OpenMeteoClient client;
    private final WeatherCircuitBreaker circuit;

    public WeatherService(OpenMeteoClient client, WeatherCircuitBreaker circuit) {
        this.client = client;
        this.circuit = circuit;
    }

    public enum Status { OK, OUT_OF_RANGE, CIRCUIT_OPEN, UNAVAILABLE }

    /** Nubosidad por hora local (0-23); vacía si status != OK. */
    public record CloudCover(Status status, Map<Integer, Integer> byHour) {
        public CloudCover {
            byHour = Map.copyOf(byHour);
        }

        static CloudCover unavailable(Status status) {
            return new CloudCover(status, Map.of());
        }

        public boolean available() {
            return status == Status.OK;
        }

        public Integer at(int hour) {
            return byHour.get(hour);
        }
    }

    /** Las coordenadas deben llegar redondeadas (2 decimales, ~1 km) para que la caché se comparta. */
    @Cacheable(cacheNames = CacheConfiguration.WEATHER, unless = "#result == null || !#result.available()")
    public CloudCover cloudCover(double latitude, double longitude, LocalDate date, ZoneId zone) {
        LocalDate today = LocalDate.now(zone);
        if (date.isAfter(today.plusDays(MAX_DAYS_AHEAD)) || date.isBefore(today.minusDays(MAX_DAYS_BEHIND))) {
            return CloudCover.unavailable(Status.OUT_OF_RANGE);
        }
        if (!circuit.allowRequest()) {
            return CloudCover.unavailable(Status.CIRCUIT_OPEN);
        }
        try {
            Map<Integer, Integer> values = client.hourlyCloudCover(latitude, longitude, date, zone);
            circuit.recordSuccess();
            return new CloudCover(Status.OK, values);
        } catch (HttpClientErrorException e) {
            // 4xx: Open-Meteo responde (está vivo) pero rechaza esta petición; no cuenta como caída.
            circuit.recordSuccess();
            log.warn("Open-Meteo rechazó la petición ({}): se usa solo la posición del sol", e.getStatusCode());
            return CloudCover.unavailable(Status.UNAVAILABLE);
        } catch (RestClientException | DateTimeException e) {
            circuit.recordFailure();
            log.warn("Open-Meteo no disponible (circuito {}): se usa solo la posición del sol. {}", circuit.state(), e.getMessage());
            return CloudCover.unavailable(Status.UNAVAILABLE);
        }
    }
}
