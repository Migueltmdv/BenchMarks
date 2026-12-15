package gal.usc.etse.es.restdemo.event;

import gal.usc.etse.es.restdemo.repository.BenchRatingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import static gal.usc.etse.es.restdemo.configuration.CacheConfiguration.BENCH_CATALOG;
import static gal.usc.etse.es.restdemo.configuration.CacheConfiguration.BENCH_DETAILS;

/**
 * Mantiene la nota media y el número de valoraciones de cada banco (benches.average_mark
 * y benches.review_count), que se guardan desnormalizados para no agregar en cada lectura.
 * - Reactivo: escucha cualquier {@link ReviewEvent} solo cuando la transacción que cambió la
 *   valoración hizo commit (AFTER_COMMIT), y recalcula en segundo plano (@Async) en una
 *   transacción nueva (REQUIRES_NEW): la original ya terminó. Así la petición HTTP no espera
 *   y, si hubo rollback, no se recalcula nada.
 * - Idempotente: no incrementa, recalcula con un agregado sobre 'valoraciones'. Procesar dos
 *   veces el mismo evento (o eventos desordenados) deja el mismo resultado.
 * - Programado: cada noche (y una vez al arrancar) reconcilia todos los bancos por si algún
 *   evento se perdió, p. ej. si la aplicación se detuvo con tareas pendientes en la cola.
 * Tras escribir invalida las cachés del banco; si no, se seguiría sirviendo la media antigua. La caché es
 * transaccional, así que la invalidación se aplica después del commit de esta transacción y nadie puede
 * volver a cachear la media vieja entre medias.
 */
@Component
public class RatingUpdater {
    private static final Logger log = LoggerFactory.getLogger(RatingUpdater.class);

    private final BenchRatingRepository ratings;
    private final CacheManager caches;
    private final ApplicationEventPublisher events;

    public RatingUpdater(BenchRatingRepository ratings, CacheManager caches, ApplicationEventPublisher events) {
        this.ratings = ratings;
        this.caches = caches;
        this.events = events;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onReviewChanged(ReviewEvent event) {
        Long benchId = event.benchID();
        if (ratings.refreshRating(benchId) == 0) {
            return; // El banco se borró entre tanto: no hay nada que actualizar.
        }
        evict(BENCH_DETAILS, benchId);
        clear(BENCH_CATALOG);
        // Se publica dentro de esta transacción: los clientes SSE lo reciben tras su commit.
        ratings.findRating(benchId).ifPresent(events::publishEvent);
        log.debug("Media del banco {} recalculada tras {}", benchId, event.getClass().getSimpleName());
    }

    /** Reconciliación nocturna, todos los días a las 03:00 (hora de Madrid). Es un único UPDATE que solo toca las filas desajustadas. */
    @Scheduled(cron = "0 0 3 * * *", zone = "Europe/Madrid")
    public void reconcileAllRatings() {
        int corrected = ratings.refreshAllRatings();
        if (corrected > 0) {
            clear(BENCH_DETAILS);
            clear(BENCH_CATALOG);
        }
        log.info("Reconciliación de valoraciones: {} bancos corrixidos", corrected);
    }

    /** También al arrancar, para que los datos de ejemplo (sql/*.sql) salgan con su media. */
    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        reconcileAllRatings();
    }

    private void evict(String cacheName, Object key) {
        Cache cache = caches.getCache(cacheName);
        if (cache != null) cache.evict(key);
    }

    private void clear(String cacheName) {
        Cache cache = caches.getCache(cacheName);
        if (cache != null) cache.clear();
    }
}
