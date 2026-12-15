package gal.usc.etse.es.restdemo.exception;

/**
 * El cliente ha agotado sus tokens. ErrorController la traduce a 429 Too Many Requests con la
 * cabecera {@code Retry-After}; el tipo de límite decide el mensaje y el {@code type} del problema.
 * La generan RateLimitingFilter (límites globales) y RateLimitingInterceptor ({@code @RateLimited}).
 */
public class RateLimitExceededException extends RuntimeException {

    public enum Limit {
        /** Límite global de ráfaga (peticiones por minuto). */
        RATE,
        /** Cuota global del periodo largo (por defecto, diaria). */
        QUOTA,
        /** Límite propio de un endpoint anotado con {@code @RateLimited}. */
        ENDPOINT
    }

    private final Limit limit;
    private final long retryAfterSeconds;

    public RateLimitExceededException(Limit limit, long retryAfterSeconds) {
        super("Límite de peticións superado (" + limit + ")");
        this.limit = limit;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public Limit getLimit() {
        return limit;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
