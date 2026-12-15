package gal.usc.etse.es.restdemo.event;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Capa de acceso SSE (Server-Sent Events): reenvía los eventos de dominio a los clientes
 * conectados a GET /events.
 * - Los listeners son @TransactionalEventListener (AFTER_COMMIT por defecto): un cambio que
 *   acaba en rollback nunca se emite. Son @Async para que la petición que originó el cambio
 *   no espere a que se escriba en todas las conexiones.
 * - Cada suscriptor guarda el usuario que se autenticó al abrir el stream: el hilo que emite
 *   no es el de esa petición y no tiene SecurityContext.
 * - Solo se envían datos públicos (ids, tipo, nota, usuario), nunca comentarios ni datos personales.
 * - Cada 25 s se envía un comentario (": ping") para que proxies y navegadores no corten la
 *   conexión por inactividad y para detectar y retirar las conexiones muertas.
 */
@Component
public class LiveEventBroadcaster {
    private static final Logger log = LoggerFactory.getLogger(LiveEventBroadcaster.class);

    /** El JSON ya va serializado, así que se escribe como texto en UTF-8. */
    private static final MediaType JSON_TEXT = new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);

    /** Conexión abierta y el usuario autenticado que la abrió. */
    private record Subscriber(String userID, SseEmitter emitter) {}

    /** Datos del evento "like", el mismo para dar y para quitar el «me gusta». */
    public record LikeChanged(Long benchID, int likes, boolean liked, String userID) {}

    /** Datos del evento "conectado". */
    public record Connected(String userID) {}

    // CopyOnWriteArrayList: se recorre en cada evento y solo cambia al conectar o desconectar.
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final AtomicLong sequence = new AtomicLong();
    private final ObjectWriter json;
    private final long timeoutMillis;

    public LiveEventBroadcaster(JsonMapper mapper,
                                @Value("${benchmarks.events.timeout:PT30M}") Duration timeout) {
        // JSON en una sola línea: con indent-output los saltos de línea partirían el campo data de SSE.
        this.json = mapper.writer().without(SerializationFeature.INDENT_OUTPUT);
        this.timeoutMillis = timeout.toMillis();
    }

    /** Abre una conexión SSE para el usuario autenticado. */
    public SseEmitter subscribe(String userID) {
        // Con timeout: el cliente reconecta solo y así no se acumulan conexiones zombis.
        SseEmitter emitter = new SseEmitter(timeoutMillis);
        Subscriber subscriber = new Subscriber(userID, emitter);
        subscribers.add(subscriber);
        emitter.onCompletion(() -> subscribers.remove(subscriber));
        emitter.onTimeout(() -> {
            subscribers.remove(subscriber);
            emitter.complete();
        });
        emitter.onError(e -> subscribers.remove(subscriber));
        // Primer evento: confirma la conexión y hace que las cabeceras salgan ya hacia el cliente.
        send(subscriber, event("conectado", new Connected(userID)));
        return emitter;
    }

    public int subscriberCount() {
        return subscribers.size();
    }

    @Async
    @TransactionalEventListener
    public void onBenchCreated(BenchCreatedEvent event) {
        broadcast("banco-creado", event);
    }

    @Async
    @TransactionalEventListener
    public void onBenchLiked(BenchLikedEvent event) {
        broadcast("like", new LikeChanged(event.benchID(), event.likes(), true, event.userID()));
    }

    @Async
    @TransactionalEventListener
    public void onBenchUnliked(BenchUnlikedEvent event) {
        broadcast("like", new LikeChanged(event.benchID(), event.likes(), false, event.userID()));
    }

    @Async
    @TransactionalEventListener
    public void onReviewCreated(ReviewCreatedEvent event) {
        broadcast("valoracion-creada", event);
    }

    @Async
    @TransactionalEventListener
    public void onReviewChanged(ReviewChangedEvent event) {
        broadcast("valoracion-modificada", event);
    }

    @Async
    @TransactionalEventListener
    public void onReviewDeleted(ReviewDeletedEvent event) {
        broadcast("valoracion-borrada", event);
    }

    @Async
    @TransactionalEventListener
    public void onRatingUpdated(BenchRatingUpdatedEvent event) {
        broadcast("media-actualizada", event);
    }

    // Latido: un comentario SSE que el cliente ignora, pero mantiene viva la conexión.
    @Scheduled(initialDelay = 25, fixedRate = 25, timeUnit = TimeUnit.SECONDS)
    public void heartbeat() {
        Set<DataWithMediaType> ping = SseEmitter.event().comment("ping").build();
        for (Subscriber subscriber : subscribers) {
            send(subscriber, ping);
        }
    }

    // Al parar la aplicación se cierran los streams para que los clientes reconecten a la nueva instancia.
    @PreDestroy
    public void completeAll() {
        for (Subscriber subscriber : subscribers) {
            subscribers.remove(subscriber);
            subscriber.emitter().complete();
        }
    }

    private void broadcast(String name, Object payload) {
        // El evento se construye una sola vez y se envía la misma trama a todos.
        Set<DataWithMediaType> frame = event(name, payload);
        for (Subscriber subscriber : subscribers) {
            send(subscriber, frame);
        }
    }

    // Un único id por evento (el mismo para todos los clientes) y datos en JSON compacto UTF-8.
    private Set<DataWithMediaType> event(String name, Object payload) {
        return SseEmitter.event()
                .id(Long.toString(sequence.incrementAndGet()))
                .name(name)
                .data(json.writeValueAsString(payload), JSON_TEXT)
                .build();
    }

    private void send(Subscriber subscriber, Set<DataWithMediaType> frame) {
        try {
            subscriber.emitter().send(frame);
        } catch (IOException | IllegalStateException e) {
            // Cliente desconectado (o emisor ya completado): se retira de la lista.
            // No se llama a complete(): el contenedor ya notifica el error al emisor.
            subscribers.remove(subscriber);
            log.debug("Conexión SSE de {} retirada: {}", subscriber.userID(), e.getMessage());
        }
    }
}
