package gal.usc.etse.es.restdemo.interceptor;

import gal.usc.etse.es.restdemo.annotation.RateLimited;
import gal.usc.etse.es.restdemo.exception.RateLimitExceededException;
import gal.usc.etse.es.restdemo.service.RateLimitingService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;

/**
 * Límites por endpoint: lee @RateLimited del método (o de la clase) del controlador y aplica
 * un cubo propio por cliente y método, además del límite global de RateLimitingFilter.
 * A diferencia del filtro, se ejecuta dentro de Spring MVC (hace falta para conocer el método
 * destino), así que basta con lanzar RateLimitExceededException: ErrorController la convierte en
 * 429 con Retry-After. Se registra en APIConfiguration.
 */
@Component
public class RateLimitingInterceptor implements HandlerInterceptor {
    private final RateLimitingService rateLimiting;

    public RateLimitingInterceptor(RateLimitingService rateLimiting) {
        this.rateLimiting = rateLimiting;
    }

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                             @NonNull Object handler) {
        // En el redespacho de una petición asíncrona (SSE, DeferredResult...) ya se contó al entrar.
        if (!(handler instanceof HandlerMethod method) || !rateLimiting.isEndpointLimitsEnabled()
                || request.getDispatcherType() == DispatcherType.ASYNC) {
            return true;
        }

        RateLimited config = method.getMethodAnnotation(RateLimited.class);
        if (config == null) {
            config = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RateLimited.class);
        }
        if (config == null) {
            return true; // Endpoint sin límite propio: solo cuenta el global.
        }

        // El método forma parte de la clave para que cada endpoint tenga su propio cubo.
        String key = RateLimitingService.clientKey(request) + "|" + method.getMethod().toGenericString();
        RateLimitingService.Result result = rateLimiting.consume(key, config.capacity(),
                Duration.of(config.duration(), config.unit()));
        result.applyTo(response);
        if (result.consumed()) {
            return true;
        }
        throw new RateLimitExceededException(RateLimitExceededException.Limit.ENDPOINT, result.retryAfterSeconds());
    }
}
