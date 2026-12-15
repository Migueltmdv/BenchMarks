package gal.usc.etse.es.restdemo.configuration;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.time.Duration;
import java.util.List;

/**
 * Cachés Caffeine en memoria, cada una con su tamaño y TTL:
 * - benchDetails: detalle de cada banco (1.000 entradas, 2 min).
 * - benchCatalog: primeras páginas sin filtros de GET /benches (64 entradas, 30 s).
 * - weather: nubosidad de Open-Meteo por coordenadas redondeadas y fecha (500 entradas, 1 h).
 * <p>
 * TransactionAwareCacheManagerProxy retrasa los put y evict hasta el commit: una escritura que
 * acaba en rollback no invalida ni ensucia la caché, y nadie lee de la caché un dato que todavía
 * no está confirmado en la BD.
 * El order de @EnableCaching (justo antes de LOWEST_PRECEDENCE, el de @Transactional) hace que el
 * consejo de caché envuelva al transaccional: un acierto se sirve sin abrir una transacción.
 */
@Configuration
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
public class CacheConfiguration {
    public static final String BENCH_DETAILS = "benchDetails";
    public static final String BENCH_CATALOG = "benchCatalog";
    // La usa shade/WeatherService.
    public static final String WEATHER = "weather";

    @Bean
    public CacheManager cacheManager() {
        var manager = new CaffeineCacheManager();
        manager.setCacheNames(List.of(BENCH_DETAILS, BENCH_CATALOG, WEATHER));
        manager.setAllowNullValues(false);
        manager.registerCustomCache(BENCH_DETAILS, Caffeine.newBuilder()
                .maximumSize(1_000)
                .expireAfterWrite(Duration.ofMinutes(2))
                .recordStats()
                .build());
        manager.registerCustomCache(BENCH_CATALOG, Caffeine.newBuilder()
                .maximumSize(64)
                .expireAfterWrite(Duration.ofSeconds(30))
                .recordStats()
                .build());
        manager.registerCustomCache(WEATHER, Caffeine.newBuilder()
                .maximumSize(500)
                .expireAfterWrite(Duration.ofHours(1))
                .recordStats()
                .build());
        return new TransactionAwareCacheManagerProxy(manager);
    }
}
