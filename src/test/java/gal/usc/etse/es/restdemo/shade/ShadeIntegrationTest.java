package gal.usc.etse.es.restdemo.shade;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import gal.usc.etse.es.restdemo.IntegrationTest;
import gal.usc.etse.es.restdemo.configuration.CacheConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba {@code GET /benches/{id}/shade} de extremo a extremo: caché de la predicción,
 * reintentos, circuit breaker, límite de concurrencia y respaldo astronómico.
 *
 * <p>Para no salir a Internet, {@code benchmarks.weather.base-url} apunta a un servidor HTTP local
 * (JDK {@code HttpServer}) que imita a Open-Meteo y que se puede hacer fallar o bloquear. La
 * concurrencia máxima y el umbral del circuito se bajan a 1 para provocar cada caso con una
 * sola petición.
 */
class ShadeIntegrationTest extends IntegrationTest {
    private static final HttpServer STUB = startStub();
    private static final AtomicInteger REQUESTS = new AtomicInteger();
    private static final AtomicReference<String> LAST_QUERY = new AtomicReference<>();
    private static volatile Mode mode = Mode.CLOUDY;
    private static volatile CountDownLatch entered = new CountDownLatch(1);
    private static volatile CountDownLatch release = new CountDownLatch(1);

    private enum Mode { CLOUDY, FAIL, SLOW }

    @DynamicPropertySource
    static void weatherStub(DynamicPropertyRegistry registry) {
        registry.add("benchmarks.weather.base-url", () -> "http://localhost:" + STUB.getAddress().getPort() + "/v1/forecast");
        registry.add("benchmarks.weather.max-concurrent", () -> "1");
        registry.add("benchmarks.weather.circuit.failure-threshold", () -> "1");
    }

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private WeatherCircuitBreaker circuit;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        token = login("user", "1234");
        cacheManager.getCache(CacheConfiguration.WEATHER).clear();
        circuit.reset();
        REQUESTS.set(0);
        mode = Mode.CLOUDY;
    }

    @AfterAll
    static void stopStub() {
        STUB.stop(0);
    }

    @Test
    void combinesSunPositionWithCloudCoverAndCachesTheForecast() throws Exception {
        String today = LocalDate.now(java.time.ZoneId.of("Europe/Madrid")).toString();

        mvc.perform(get("/benches/1/shade").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.benchID").value(1))
                .andExpect(jsonPath("$.date").value(today))
                .andExpect(jsonPath("$.timezone").value("Europe/Madrid"))
                .andExpect(jsonPath("$.source").value("OPEN_METEO"))
                .andExpect(jsonPath("$.hours", hasSize(13)))
                .andExpect(jsonPath("$.hours[0].hour").value(8))
                .andExpect(jsonPath("$.hours[12].hour").value(20))
                // El stub devuelve cielo cubierto (100 %) todo el día: ninguna hora tiene sol directo.
                .andExpect(jsonPath("$.sunnyHours").value(0))
                .andExpect(jsonPath("$.shadedHours").value(13))
                .andExpect(jsonPath("$.hours[6].hour").value(14))
                .andExpect(jsonPath("$.hours[6].reason").value("OVERCAST"))
                .andExpect(jsonPath("$.hours[6].cloudCover").value(100))
                .andExpect(jsonPath("$.hours[6].shaded").value(true));

        assertEquals(1, REQUESTS.get());
        // Coordenadas del banco 1 (40.4168,-3.7038) redondeadas a 2 decimales para la caché.
        assertTrue(LAST_QUERY.get().contains("latitude=40.42"), LAST_QUERY.get());
        assertTrue(LAST_QUERY.get().contains("longitude=-3.7"), LAST_QUERY.get());
        assertTrue(LAST_QUERY.get().contains("start_date=" + today), LAST_QUERY.get());

        // Segunda consulta con otro intervalo: sale de la caché "weather", sin volver a llamar.
        mvc.perform(get("/benches/1/shade").param("from", "12").param("to", "14").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("OPEN_METEO"))
                .andExpect(jsonPath("$.hours", hasSize(3)));
        assertEquals(1, REQUESTS.get());
    }

    @Test
    void fallsBackToAstronomicalAfterRetriesAndThenOpensTheCircuit() throws Exception {
        mode = Mode.FAIL;

        mvc.perform(get("/benches/1/shade").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("ASTRONOMICAL"))
                .andExpect(jsonPath("$.sourceDetail", containsString("non está dispoñible")))
                .andExpect(jsonPath("$.hours", hasSize(13)))
                .andExpect(jsonPath("$.hours[0].cloudCover").value(nullValue()));
        // 1 intento + 2 reintentos (@Retryable) ante el 500.
        assertEquals(3, REQUESTS.get());
        assertEquals(WeatherCircuitBreaker.State.OPEN, circuit.state());

        // Circuito abierto: fallback inmediato, sin llamar a Open-Meteo (aunque ya se haya recuperado).
        mode = Mode.CLOUDY;
        mvc.perform(get("/benches/1/shade").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("ASTRONOMICAL"));
        assertEquals(3, REQUESTS.get());
    }

    @Test
    void dateOutsideOpenMeteoRangeDoesNotCallTheService() throws Exception {
        mvc.perform(get("/benches/1/shade").param("date", "2020-06-21").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("ASTRONOMICAL"))
                .andExpect(jsonPath("$.sourceDetail", containsString("fóra do rango")))
                .andExpect(jsonPath("$.date").value("2020-06-21"));
        assertEquals(0, REQUESTS.get());
    }

    @Test
    void rejectsConcurrentCallsOverTheLimitWith503() throws Exception {
        mode = Mode.SLOW;
        entered = new CountDownLatch(1);
        release = new CountDownLatch(1);

        // La primera consulta ocupa el único hueco (max-concurrent=1) y queda esperando en el stub.
        CompletableFuture<MvcResult> first = CompletableFuture.supplyAsync(() -> {
            try {
                return mvc.perform(get("/benches/1/shade").header(HttpHeaders.AUTHORIZATION, token)).andReturn();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        try {
            assertTrue(entered.await(10, TimeUnit.SECONDS), "a primeira consulta non chegou ao stub");

            mvc.perform(get("/benches/2/shade").header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "2"))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value("O servizo está saturado. Téntao de novo nuns segundos"));
        } finally {
            release.countDown();
        }
        MvcResult result = first.get(15, TimeUnit.SECONDS);
        assertEquals(200, result.getResponse().getStatus());
        assertEquals("OPEN_METEO", json(result).get("source").asString());
        // El rechazo es saturación propia, no un fallo de Open-Meteo: no abre el circuito.
        assertEquals(WeatherCircuitBreaker.State.CLOSED, circuit.state());
    }

    @Test
    void invertedIntervalRespondsBadRequest() throws Exception {
        mvc.perform(get("/benches/1/shade").param("from", "18").param("to", "10").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("A hora inicial (from) non pode ser posterior á hora final (to)"))
                .andExpect(jsonPath("$.errors.from").exists())
                .andExpect(jsonPath("$.type").value("/error/validation"));

        mvc.perform(get("/benches/1/shade").param("to", "24").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.to").value("A hora debe estar entre 0 e 23"));

        mvc.perform(get("/benches/1/shade").param("date", "mañá").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest());
        assertEquals(0, REQUESTS.get());
    }

    @Test
    void unknownBenchRespondsNotFoundAndAnInvalidTokenIsUnauthorized() throws Exception {
        mvc.perform(get("/benches/999999/shade").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("O banco 999999 non existe"));

        // La predicción es pública, pero un JWT caducado o falso responde 401 para que el cliente lo renueve.
        mvc.perform(get("/benches/1/shade").header(HttpHeaders.AUTHORIZATION, "Bearer non.e.valido"))
                .andExpect(status().isUnauthorized());
        assertEquals(0, REQUESTS.get());
    }

    @Test
    void anonymousVisitorsCanReadTheShadeForecast() throws Exception {
        // Una fecha fuera del rango de Open-Meteo da una respuesta solo astronómica, sin llamar al servicio externo.
        mvc.perform(get("/benches/1/shade").param("date", "2020-06-21"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("ASTRONOMICAL"));
        assertEquals(0, REQUESTS.get());
    }

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
            server.createContext("/v1/forecast", ShadeIntegrationTest::handle);
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        REQUESTS.incrementAndGet();
        String query = exchange.getRequestURI().getQuery();
        LAST_QUERY.set(query);
        try {
            if (mode == Mode.FAIL) {
                send(exchange, 500, "{\"error\":true,\"reason\":\"stub caído\"}");
                return;
            }
            if (mode == Mode.SLOW) {
                entered.countDown();
                release.await(10, TimeUnit.SECONDS);
            }
            String date = param(query, "start_date");
            List<String> times = new ArrayList<>();
            List<String> clouds = new ArrayList<>();
            for (int h = 0; h < 24; h++) {
                times.add("\"" + date + "T" + (h < 10 ? "0" : "") + h + ":00\"");
                clouds.add("100");
            }
            send(exchange, 200, "{\"latitude\":40.42,\"longitude\":-3.7,\"hourly\":{\"time\":[" + String.join(",", times)
                    + "],\"cloud_cover\":[" + String.join(",", clouds) + "]}}");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            send(exchange, 500, "{}");
        }
    }

    private static String param(String query, String name) {
        for (String pair : query.split("&")) {
            if (pair.startsWith(name + "=")) return pair.substring(name.length() + 1);
        }
        throw new IllegalArgumentException("Falta " + name);
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
