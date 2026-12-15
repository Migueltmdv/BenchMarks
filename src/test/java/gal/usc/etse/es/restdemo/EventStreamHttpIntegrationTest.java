package gal.usc.etse.es.restdemo;

import gal.usc.etse.es.restdemo.event.LiveEventBroadcaster;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Comprueba que {@code GET /events} entrega los eventos en streaming (sin compresión ni
 * búfer que los retenga) y que el cierre del stream (despacho ASYNC) termina limpio.
 *
 * <p>No extiende {@link IntegrationTest}: MockMvc no pasa por Tomcat, así que no detectaría
 * ni la compresión ni el búfer. Por eso se arranca un servidor real en un puerto aleatorio
 * y se usa un cliente HTTP de verdad.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.docker.compose.enabled=false")
@Import(TestcontainersConfiguration.class)
class EventStreamHttpIntegrationTest {
    @LocalServerPort
    private int port;

    @Autowired
    private LiveEventBroadcaster broadcaster;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void oNavegadorRecibeOsEventosEnTempoReal() throws Exception {
        String bearer = login();

        HttpResponse<Stream<String>> stream = http.send(HttpRequest.newBuilder(uri("/events"))
                .header("Authorization", bearer)
                .header("Accept", "text/event-stream")
                .header("Accept-Encoding", "gzip")
                .build(), HttpResponse.BodyHandlers.ofLines());
        assertEquals(200, stream.statusCode());
        assertTrue(stream.headers().firstValue("Content-Type").orElseThrow().startsWith("text/event-stream"));
        assertTrue(stream.headers().firstValue("Content-Encoding").isEmpty(), "O stream SSE non se comprime");

        BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        CompletableFuture<Void> reader = CompletableFuture.runAsync(() -> stream.body().forEach(lines::add));
        awaitLine(lines, "event:conectado");

        HttpResponse<String> created = http.send(HttpRequest.newBuilder(uri("/valoraciones"))
                .header("Authorization", bearer)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"benchOfReview\":{\"benchID\":5},\"mark\":7}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(201, created.statusCode());

        awaitLine(lines, "event:valoracion-creada");
        awaitLine(lines, "event:media-actualizada");

        // El servidor cierra el stream: el cliente debe ver el final normal de la respuesta.
        broadcaster.completeAll();
        reader.get(10, TimeUnit.SECONDS);
    }

    private String login() throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"userID\":\"user\",\"password\":\"1234\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(204, response.statusCode());
        String bearer = response.headers().firstValue("Authorization").orElse(null);
        assertNotNull(bearer);
        return bearer;
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static void awaitLine(BlockingQueue<String> lines, String expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            String line = lines.poll(100, TimeUnit.MILLISECONDS);
            if (expected.equals(line)) return;
        }
        fail("Non chegou '" + expected + "' polo stream SSE");
    }
}
