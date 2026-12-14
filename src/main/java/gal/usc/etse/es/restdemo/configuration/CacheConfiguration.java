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

@Configuration
// La caché envuelve la transacción para servir los aciertos sin abrirla.
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
public class CacheConfiguration {
    public static final String BENCH_DETAILS = "benchDetails";
    public static final String BENCH_CATALOG = "benchCatalog";

    @Bean
    public CacheManager cacheManager() {
        var manager = new CaffeineCacheManager();
        manager.setCacheNames(List.of(BENCH_DETAILS, BENCH_CATALOG));
        manager.setAllowNullValues(false);
        manager.registerCustomCache(BENCH_DETAILS, Caffeine.newBuilder()
                .maximumSize(1_000)
                .expireAfterWrite(Duration.ofMinutes(2))
                .build());
        manager.registerCustomCache(BENCH_CATALOG, Caffeine.newBuilder()
                .maximumSize(64)
                .expireAfterWrite(Duration.ofSeconds(30))
                .build());
        return new TransactionAwareCacheManagerProxy(manager);
    }
}
