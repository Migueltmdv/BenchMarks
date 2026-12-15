package gal.usc.etse.es.restdemo.filter;

import gal.usc.etse.es.restdemo.configuration.SecurityConfiguration;
import gal.usc.etse.es.restdemo.exception.RateLimitExceededException;
import gal.usc.etse.es.restdemo.service.RateLimitingService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.util.UrlPathHelper;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

/**
 * Límite global de peticiones (rate limit + cuota) por cliente, con el token bucket de
 * RateLimitingService. El cliente es {@code user:<sub>} si el JWT es válido y {@code ip:<IP>} si no.
 * Cada respuesta lleva las cabeceras X-Rate-Limit-* / X-RateLimit-* y X-Quota-*; sin tokens se
 * responde 429 con Retry-After.
 * <p>
 * Va dentro de la SecurityFilterChain, justo después del JWTFilter: así ya conoce al usuario
 * (varios usuarios detrás de la misma NAT no comparten cubo) y todavía no se ha decidido la
 * autorización, de modo que también frena a quien martillea rutas protegidas y recibe 401/403.
 * Un filtro de servlet colocado después de Spring Security no contaría esas peticiones.
 * <p>
 * El 429 se delega en el HandlerExceptionResolver de Spring MVC para que lo genere el mismo
 * ErrorController que el resto de errores. No cuentan los estáticos, la documentación,
 * /actuator/health, /error ni la suscripción SSE, que es una conexión larga y no una ráfaga.
 */
@Component
public class RateLimitingFilter extends OncePerRequestFilter {
    private static final List<PathPattern> SKIPPED = Stream.concat(
            Stream.of(SecurityConfiguration.STATIC_RESOURCES),
            Stream.of("/docs/**", "/actuator/health", "/actuator/health/**", "/error")
    ).map(PathPatternParser.defaultInstance::parse).toList();

    private final RateLimitingService rateLimiting;
    private final HandlerExceptionResolver exceptionResolver;

    public RateLimitingFilter(RateLimitingService rateLimiting,
                              @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        this.rateLimiting = rateLimiting;
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        if (!rateLimiting.isEnabled() || isEventStream(request)) {
            return true;
        }
        PathContainer path = PathContainer.parsePath(UrlPathHelper.defaultInstance.getPathWithinApplication(request));
        return SKIPPED.stream().anyMatch(pattern -> pattern.matches(path));
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        RateLimitingService.Result result = rateLimiting.consume(RateLimitingService.clientKey(request));
        result.applyTo(response);
        if (result.consumed()) {
            chain.doFilter(request, response);
            return;
        }

        RateLimitExceededException ex = new RateLimitExceededException(
                result.quotaExceeded() ? RateLimitExceededException.Limit.QUOTA : RateLimitExceededException.Limit.RATE,
                result.retryAfterSeconds());
        if (exceptionResolver.resolveException(request, response, null, ex) == null) {
            // El contrato del resolver permite devolver null: aun así el cliente recibe un 429 con Retry-After.
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(result.retryAfterSeconds()));
            response.sendError(HttpStatus.TOO_MANY_REQUESTS.value());
        }
    }

    // Solo la suscripción (GET) a un stream SSE queda fuera: los clientes MCP también aceptan
    // text/event-stream, pero envían cada llamada con POST y sí deben contar.
    private static boolean isEventStream(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return "GET".equals(request.getMethod())
                && accept != null && accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE);
    }
}
