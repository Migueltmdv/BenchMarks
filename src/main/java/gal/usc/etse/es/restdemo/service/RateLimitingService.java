package gal.usc.etse.es.restdemo.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.VerboseResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Cubos de rate limiting y cuotas (token bucket, Bucket4j).
 * - Límite global: un cubo por cliente con dos Bandwidth a la vez, y la petición solo pasa si quedan
 *   tokens en los dos. La ráfaga ({@code capacity} peticiones por {@code period}) se recarga de forma
 *   gradual (refillGreedy) y protege la infraestructura; la cuota ({@code quota} por {@code quota-period})
 *   se recarga de golpe al acabar el periodo (refillIntervally) y limita el uso a largo plazo.
 * - Límites por endpoint (@RateLimited): un cubo propio por cliente y método.
 * - Los cubos viven en cachés Caffeine acotadas y caducan si el cliente no los
 *   usa, para que miles de IPs de una sola petición no llenen la memoria.
 *   La caducidad es al menos el periodo de la cuota: si se borrase antes, un
 *   cliente que deja de llamar un rato recuperaría la cuota entera.
 * - En memoria: vale para una instancia; con varias haría falta un almacén
 *   compartido (Bucket4j tiene integraciones con Redis, JCache...).
 * Es independiente del LoginRateLimiter, que bloquea por inicios de sesión fallidos.
 */
@Service
public class RateLimitingService {
    private static final int MAX_CLIENTS = 50_000;
    // Los cubos de endpoint se conservan un día sin uso: cubre cualquier ventana de @RateLimited de hasta un día.
    private static final Duration ENDPOINT_BUCKET_TTL = Duration.ofDays(1);

    private final boolean enabled;
    private final boolean endpointLimitsEnabled;
    private final long capacity;
    private final Duration period;
    private final long quota;
    private final Duration quotaPeriod;
    private final Cache<String, Bucket> clients;
    private final Cache<String, Bucket> endpoints;

    public RateLimitingService(
            @Value("${benchmarks.rate-limit.enabled:true}") boolean enabled,
            @Value("${benchmarks.rate-limit.capacity:600}") long capacity,
            @Value("${benchmarks.rate-limit.period:PT1M}") Duration period,
            @Value("${benchmarks.rate-limit.quota:20000}") long quota,
            @Value("${benchmarks.rate-limit.quota-period:P1D}") Duration quotaPeriod,
            @Value("${benchmarks.rate-limit.endpoints.enabled:true}") boolean endpointLimitsEnabled) {
        if (capacity <= 0 || quota <= 0 || period.isNegative() || period.isZero()
                || quotaPeriod.isNegative() || quotaPeriod.isZero()) {
            throw new IllegalArgumentException("benchmarks.rate-limit.*: os límites e os periodos teñen que ser positivos");
        }
        this.enabled = enabled;
        this.endpointLimitsEnabled = enabled && endpointLimitsEnabled;
        this.capacity = capacity;
        this.period = period;
        this.quota = quota;
        this.quotaPeriod = quotaPeriod;
        this.clients = Caffeine.newBuilder()
                .maximumSize(MAX_CLIENTS)
                .expireAfterAccess(period.compareTo(quotaPeriod) > 0 ? period : quotaPeriod)
                .build();
        this.endpoints = Caffeine.newBuilder()
                .maximumSize(MAX_CLIENTS)
                .expireAfterAccess(ENDPOINT_BUCKET_TTL)
                .build();
    }

    /** Si está desactivado (benchmarks.rate-limit.enabled=false) no se limita nada. */
    public boolean isEnabled() {
        return enabled;
    }

    /** Límites de @RateLimited (benchmarks.rate-limit.endpoints.enabled). */
    public boolean isEndpointLimitsEnabled() {
        return endpointLimitsEnabled;
    }

    /**
     * Identifica al cliente: {@code user:<sub>} si un JWT válido autenticó la
     * petición y, si no, {@code ip:<remoteAddr>}. No se lee X-Forwarded-For a
     * mano (lo podría falsificar el cliente): en producción
     * server.forward-headers-strategy=native hace que remoteAddr ya sea la IP
     * real que indica el proxy de confianza.
     */
    public static String clientKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            return "user:" + auth.getName();
        }
        return "ip:" + request.getRemoteAddr();
    }

    /** Consume un token del cubo global del cliente (ráfaga + cuota). */
    public Result consume(String clientKey) {
        Bucket bucket = clients.get(clientKey, ignored -> Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(capacity).refillGreedy(capacity, period).build())
                .addLimit(Bandwidth.builder().capacity(quota).refillIntervally(quota, quotaPeriod).build())
                .build());
        VerboseResult<ConsumptionProbe> result = bucket.asVerbose().tryConsumeAndReturnRemaining(1);
        ConsumptionProbe probe = result.getValue();
        // Tokens que quedan en cada Bandwidth, en el orden en que se añadieron: [ráfaga, cuota].
        long[] available = result.getDiagnostics().getAvailableTokensPerEachBandwidth();
        long burstRemaining = available[0];
        long quotaRemaining = available[1];
        return new Result(probe.isConsumed(), capacity, probe.getRemainingTokens(),
                secondsToRefill(capacity - burstRemaining, capacity, period),
                probe.isConsumed() ? 0 : ceilSeconds(probe.getNanosToWaitForRefill()),
                new Quota(quota, quotaRemaining),
                !probe.isConsumed() && quotaRemaining < 1);
    }

    /**
     * Consume un token del cubo de un endpoint con límite propio (@RateLimited).
     * {@code key} combina el cliente y el método destino.
     */
    public Result consume(String key, long endpointCapacity, Duration endpointPeriod) {
        Bucket bucket = endpoints.get(key, ignored -> Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(endpointCapacity).refillGreedy(endpointCapacity, endpointPeriod).build())
                .build());
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        return new Result(probe.isConsumed(), endpointCapacity, probe.getRemainingTokens(),
                ceilSeconds(probe.getNanosToWaitForReset()),
                probe.isConsumed() ? 0 : ceilSeconds(probe.getNanosToWaitForRefill()),
                null, false);
    }

    // Recarga gradual: los tokens que faltan vuelven de forma lineal a lo largo del periodo.
    private static long secondsToRefill(long missing, long capacity, Duration period) {
        if (missing <= 0) return 0;
        return ceilSeconds((long) Math.ceil((double) missing / capacity * period.toNanos()));
    }

    // Retry-After nunca es 0 si hay que esperar: se redondea hacia arriba.
    private static long ceilSeconds(long nanos) {
        if (nanos <= 0) return 0;
        long seconds = TimeUnit.NANOSECONDS.toSeconds(nanos);
        return TimeUnit.SECONDS.toNanos(seconds) < nanos ? seconds + 1 : seconds;
    }

    /** Cuota a largo plazo: total del periodo y tokens que quedan. */
    public record Quota(long limit, long remaining) { }

    /**
     * Resultado de consumir un token.
     * @param limit             capacidad de la ventana corta (ráfaga o endpoint)
     * @param remaining         peticiones que quedan ahora (el mínimo de todos los límites)
     * @param resetSeconds      segundos hasta que la ventana corta vuelve a estar llena
     * @param retryAfterSeconds si se rechazó, segundos que hay que esperar (Retry-After)
     * @param quota             cuota a largo plazo, o null en los límites de endpoint
     * @param quotaExceeded     se rechazó porque se agotó la cuota, no la ráfaga
     */
    public record Result(boolean consumed, long limit, long remaining, long resetSeconds, long retryAfterSeconds,
                         @Nullable Quota quota, boolean quotaExceeded) {
        // Nombres de la nota de la asignatura (X-Rate-Limit-*) y de las diapositivas (X-RateLimit-*).
        public static final String LIMIT = "X-Rate-Limit-Limit";
        public static final String REMAINING = "X-Rate-Limit-Remaining";
        public static final String RESET = "X-Rate-Limit-Reset";
        public static final String SLIDES_LIMIT = "X-RateLimit-Limit";
        public static final String SLIDES_REMAINING = "X-RateLimit-Remaining";
        public static final String SLIDES_RESET = "X-RateLimit-Reset";
        public static final String QUOTA_LIMIT = "X-Quota-Limit";
        public static final String QUOTA_REMAINING = "X-Quota-Remaining";

        /**
         * Escribe las cabeceras informativas. Se usa setHeader: si un endpoint con
         * @RateLimited tiene un límite propio, sus valores (más estrictos)
         * sustituyen a los del límite global en esa respuesta.
         */
        public void applyTo(HttpServletResponse response) {
            response.setHeader(LIMIT, Long.toString(limit));
            response.setHeader(REMAINING, Long.toString(remaining));
            response.setHeader(RESET, Long.toString(resetSeconds));
            response.setHeader(SLIDES_LIMIT, Long.toString(limit));
            response.setHeader(SLIDES_REMAINING, Long.toString(remaining));
            response.setHeader(SLIDES_RESET, Long.toString(resetSeconds));
            if (quota != null) {
                response.setHeader(QUOTA_LIMIT, Long.toString(quota.limit()));
                response.setHeader(QUOTA_REMAINING, Long.toString(quota.remaining()));
            }
        }
    }
}
