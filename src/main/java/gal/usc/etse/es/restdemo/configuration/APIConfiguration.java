package gal.usc.etse.es.restdemo.configuration;

import gal.usc.etse.es.restdemo.interceptor.RateLimitingInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.accept.StandardApiVersionDeprecationHandler;
import org.springframework.web.servlet.config.annotation.ApiVersionConfigurer;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.net.URI;
import java.time.ZonedDateTime;

/**
 * Configuración de Spring MVC: versionado de la API e interceptor de límites por endpoint.
 * <p>
 * Versionado nativo de Spring Framework 7. La versión se indica por cabecera (API-Version: 2.0),
 * por query (?version=2.0) o por parámetro del tipo de medio (Accept: application/json;v=2.0).
 * Es opcional y por defecto vale 1.0, así que los clientes que no la indican siguen funcionando.
 * Los métodos sin 'version' valen para todas; GET /benches/{id} tiene dos: "1.0+" (cords como
 * texto) y "2.0" (location numérica). Una versión que no existe responde 400.
 * <p>
 * La 1.0 de GET /benches/{id} está obsoleta: StandardApiVersionDeprecationHandler añade
 * Deprecation (RFC 9745), Sunset (RFC 8594) y Link (rel="sunset") con la guía de migración.
 * El predicado limita los avisos a esa ruta, porque el resto de la API sigue en 1.0 sin estar obsoleta.
 */
@Configuration
public class APIConfiguration implements WebMvcConfigurer {
    private static final ZonedDateTime BENCH_V1_DEPRECATION = ZonedDateTime.parse("2026-12-15T00:00:00Z");
    private static final ZonedDateTime BENCH_V1_SUNSET = ZonedDateTime.parse("2027-06-30T23:59:59Z");
    private static final URI BENCH_V1_MIGRATION = URI.create("/docs/swagger#/Bancos/getBench");

    private final RateLimitingInterceptor rateLimitingInterceptor;

    public APIConfiguration(RateLimitingInterceptor rateLimitingInterceptor) {
        this.rateLimitingInterceptor = rateLimitingInterceptor;
    }

    // Se aplica a todas las rutas, pero solo actúa en los métodos anotados con @RateLimited.
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimitingInterceptor).addPathPatterns("/**");
    }

    @Override
    public void configureApiVersioning(ApiVersionConfigurer configurer) {
        StandardApiVersionDeprecationHandler deprecations = new StandardApiVersionDeprecationHandler();
        deprecations.configureVersion("1.0")
                .setRequestPredicate(APIConfiguration::isBenchDetail)
                .setDeprecationDate(BENCH_V1_DEPRECATION)
                .setSunsetDate(BENCH_V1_SUNSET)
                .setSunsetLink(BENCH_V1_MIGRATION);

        configurer.useRequestHeader("API-Version");
        configurer.useQueryParam("version");
        configurer.useMediaTypeParameter(MediaType.ALL, "v");
        configurer.setDefaultVersion("1.0");
        configurer.setVersionRequired(false);
        configurer.setDeprecationHandler(deprecations);
    }

    // GET /benches/{id} con id numérico: la única ruta que tiene versión 2.0.
    private static boolean isBenchDetail(HttpServletRequest request) {
        return HttpMethod.GET.matches(request.getMethod()) && request.getRequestURI().matches(".*/benches/\\d+/?");
    }
}
