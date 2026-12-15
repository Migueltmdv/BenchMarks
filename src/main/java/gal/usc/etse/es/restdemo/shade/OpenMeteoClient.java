package gal.usc.etse.es.restdemo.shade;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.ConcurrencyLimit.ThrottlePolicy;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cliente del servicio externo Open-Meteo (https://open-meteo.com, sin clave de API).
 * Resiliencia con Spring Framework 7 (@EnableResilientMethods en AuthenticationConfiguration):
 * <ul>
 *     <li>Timeouts de conexión y lectura cortos (benchmarks.weather.timeout).</li>
 *     <li>@Retryable solo para fallos transitorios: red/timeout (ResourceAccessException) y 5xx
 *         (HttpServerErrorException). Un 4xx es determinista y no se reintenta. Espera exponencial
 *         200 ms → 400 ms (tope 1 s) con jitter para no sincronizar reintentos de varios clientes.</li>
 *     <li>@ConcurrencyLimit con REJECT (bulkhead): como mucho N llamadas simultáneas a Open-Meteo; la
 *         siguiente falla al momento con InvocationRejectedException (503 + Retry-After en ErrorController)
 *         en vez de dejar hilos del servidor esperando.</li>
 * </ul>
 */
@Component
public class OpenMeteoClient {
    private final RestClient client;

    public OpenMeteoClient(@Value("${benchmarks.weather.base-url}") String baseUrl,
                           @Value("${benchmarks.weather.timeout:PT3S}") Duration timeout) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeout);
        requestFactory.setReadTimeout(timeout);
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    /** Porcentaje de nubosidad para cada hora local (0-23) de un día. */
    @Retryable(
            includes = {ResourceAccessException.class, HttpServerErrorException.class},
            maxRetries = 2,
            delay = 200,
            multiplier = 2,
            maxDelay = 1000,
            jitter = 50
    )
    @ConcurrencyLimit(limitString = "${benchmarks.weather.max-concurrent:4}", policy = ThrottlePolicy.REJECT)
    public Map<Integer, Integer> hourlyCloudCover(double latitude, double longitude, LocalDate date, ZoneId zone) {
        Forecast forecast = client.get()
                .uri(uri -> uri
                        .queryParam("latitude", latitude)
                        .queryParam("longitude", longitude)
                        .queryParam("hourly", "cloud_cover")
                        .queryParam("timezone", zone.getId())
                        .queryParam("start_date", date)
                        .queryParam("end_date", date)
                        .build())
                .retrieve()
                .body(Forecast.class);

        if (forecast == null || forecast.hourly() == null || forecast.hourly().time() == null || forecast.hourly().cloudCover() == null) {
            throw new RestClientException("Respuesta vacía de Open-Meteo");
        }

        Map<Integer, Integer> byHour = new HashMap<>();
        List<String> times = forecast.hourly().time();
        List<Integer> clouds = forecast.hourly().cloudCover();
        for (int i = 0; i < times.size() && i < clouds.size(); i++) {
            Integer value = clouds.get(i);
            if (value != null) byHour.put(LocalDateTime.parse(times.get(i)).getHour(), value);
        }
        return byHour;
    }

    /** Solo los campos de la respuesta de Open-Meteo que se usan. */
    record Forecast(Hourly hourly) {}

    record Hourly(List<String> time, @JsonProperty("cloud_cover") List<Integer> cloudCover) {}
}
