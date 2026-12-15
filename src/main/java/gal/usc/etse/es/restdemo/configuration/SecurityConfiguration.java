package gal.usc.etse.es.restdemo.configuration;

import gal.usc.etse.es.restdemo.controller.ProblemDetails;
import gal.usc.etse.es.restdemo.filter.JWTFilter;
import gal.usc.etse.es.restdemo.filter.RateLimitingFilter;
import gal.usc.etse.es.restdemo.service.AuthenticationService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Collection;

/**
 * Cadena de seguridad HTTP de la aplicación.
 * - Rutas siempre públicas: autenticación, errores, documentación, estáticos y health.
 * - Lectura anónima: un visitante puede hacer GET del catálogo, valoraciones, fotos, listas
 *   públicas y perfiles. El usuario anónimo recibe los permisos de lectura (ANONYMOUS_AUTHORITIES),
 *   así que los mismos @PreAuthorize("hasAuthority('x:read')") sirven con y sin cuenta, y las
 *   escrituras quedan cerradas porque exigen permisos que el anónimo no tiene.
 * - El resto (escrituras, likes, favoritos, listas propias, /events, /mcp...) requiere JWT.
 * - Sin sesiones ni CSRF: cada petición se autentica con su token.
 * - Sin token válido, 401 con 'WWW-Authenticate: Bearer'; con token pero sin permiso, 403.
 *   Los dos con cuerpo ProblemDetail, igual que los errores de los controladores.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {
    /** Permisos del usuario anónimo: puede navegar, pero no actuar. */
    public static final String[] ANONYMOUS_AUTHORITIES = {
            "ROLE_ANONYMOUS", "benches:read", "reviews:read", "photos:read", "lists:read", "users:read"
    };

    /** Recursos estáticos del cliente web. RateLimitingFilter tampoco los cuenta. */
    public static final String[] STATIC_RESOURCES = {
            "/", "/index.html", "/favicon.*", "/*.js", "/*.css", "/*.html", "/*.png", "/*.ico", "/assets/**", "/img/**"
    };

    // GET que también puede hacer un visitante sin cuenta. Los {id:\\d+} evitan que
    // /benches/liked o /benches/favorites (datos de la cuenta activa) encajen como /benches/{id}.
    private static final String[] PUBLIC_READS = {
            "/benches", "/benches/cursor", "/benches/{id:\\d+}", "/benches/{id:\\d+}/shade",
            "/valoraciones", "/valoraciones/{id:\\d+}",
            "/photos/{id:\\d+}", "/photos/{id:\\d+}/image",
            "/bench-lists/public", "/bench-lists/page", "/bench-lists/{id:\\d+}",
            "/bench-lists/{id:\\d+}/map", "/bench-lists/{id:\\d+}/members",
            "/users/{id}", "/users/{id}/profile", "/users/{id}/summary", "/users/{id}/reviews", "/users/{id}/avatar"
    };

    // Lecturas que siempre dependen de la cuenta activa: nunca son públicas.
    private static final String[] PRIVATE_READS = {
            "/benches/liked", "/benches/favorites", "/bench-lists/mine", "/bench-lists/saved", "/bench-lists/shared",
            "/users/search"
    };

    // Lectura pública salvo que llegase un JWT no válido o caducado: entonces se responde 401 para
    // que el cliente renueve el token en lugar de ver la API como anónimo sin saberlo.
    private static final AuthorizationManager<RequestAuthorizationContext> PUBLIC_READ = (authentication, context) ->
            new AuthorizationDecision(context.getRequest().getAttribute(JWTFilter.INVALID_TOKEN_ATTRIBUTE) == null);

    private final JWTFilter jwtFilter;
    private final AuthenticationService authenticationService;
    private final JsonMapper mapper;

    public SecurityConfiguration(JWTFilter jwtFilter, AuthenticationService authenticationService, JsonMapper mapper) {
        this.jwtFilter = jwtFilter;
        this.authenticationService = authenticationService;
        this.mapper = mapper;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectProvider<GoogleLoginConfiguration> googleLogin,
                                                   RateLimitingFilter rateLimitingFilter)
            throws Exception {
        var google = googleLogin.getIfAvailable();
        if (google != null) google.configure(http);
        return http.authorizeHttpRequests(authorize ->
                        // El redespacho ASYNC (fin del stream SSE de /events) ya se autorizó con el JWT de la
                        // petición original; sin esto se intentaría responder 401 sobre una respuesta ya enviada.
                        authorize.dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                                .requestMatchers("/auth/**").permitAll()
                                .requestMatchers("/oauth2/authorization/google", "/login/oauth2/code/google").permitAll()
                                .requestMatchers("/error").permitAll()
                                .requestMatchers("/docs/**").permitAll()
                                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                                .requestMatchers(STATIC_RESOURCES).permitAll()
                                // Configuración pública del cliente web (clave de navegador de Google Maps).
                                .requestMatchers("/client-config").permitAll()
                                // PRIVATE_READS va antes porque gana el primer patrón que encaja
                                // (/users/search también encajaría en /users/{id}).
                                .requestMatchers(HttpMethod.GET, PRIVATE_READS).authenticated()
                                .requestMatchers(HttpMethod.GET, PUBLIC_READS).access(PUBLIC_READ)
                                .anyRequest().authenticated()
                )
                // Sin formularios ni cookie de sesión no hay CSRF que proteger; la cookie de refresh
                // es SameSite=Strict y solo se envía a /auth.
                .csrf(AbstractHttpConfigurer::disable)
                .anonymous(anonymous -> anonymous.authorities(ANONYMOUS_AUTHORITIES))
                .addFilterAfter(jwtFilter, BasicAuthenticationFilter.class)
                // Justo después del JWT: el límite ya es por usuario y aún no se ha decidido la
                // autorización, así que también frena a quien abusa de rutas protegidas sin token.
                .addFilterAfter(rateLimitingFilter, JWTFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, ex) ->
                                writeProblem(request, response, HttpStatus.UNAUTHORIZED, "unauthorized",
                                        request.getAttribute(JWTFilter.INVALID_TOKEN_ATTRIBUTE) != null
                                                ? "A sesión caducou ou o token non é válido. Inicia sesión de novo"
                                                : "Precisas iniciar sesión"))
                        .accessDeniedHandler((request, response, ex) ->
                                writeProblem(request, response, HttpStatus.FORBIDDEN, "forbidden",
                                        "Non tes permiso para realizar esta operación"))
                )
                .build();
    }

    // Estos errores se producen fuera de Spring MVC, así que no pasan por ErrorController.
    private void writeProblem(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                              String type, String detail) throws IOException {
        if (status == HttpStatus.UNAUTHORIZED) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        ProblemDetails.write(request, response, mapper, ProblemDetails.of(status, type, detail));
    }

    @Bean
    public FilterRegistrationBean<JWTFilter> jwtFilterRegistration(JWTFilter filter) {
        return securityChainOnly(filter);
    }

    @Bean
    public FilterRegistrationBean<RateLimitingFilter> rateLimitingFilterRegistration(RateLimitingFilter filter) {
        return securityChainOnly(filter);
    }

    // Spring Boot registra como filtro de servlet cualquier Filter que sea @Component. Estos dos solo
    // deben ejecutarse dentro de la cadena de seguridad; si no, se ejecutarían dos veces por petición.
    private static <F extends Filter> FilterRegistrationBean<F> securityChainOnly(F filter) {
        FilterRegistrationBean<F> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    // Jerarquía leída de la BD: ADMIN hereda los permisos de USER y cada rol sus permisos
    // "recurso:acción". Se carga de forma perezosa en la primera comprobación, cuando los scripts
    // SQL de datos ya se han ejecutado.
    @Bean
    public RoleHierarchy roleHierarchy() {
        return new RoleHierarchy() {
            private volatile RoleHierarchy delegate;

            @Override
            public Collection<? extends GrantedAuthority> getReachableGrantedAuthorities(Collection<? extends GrantedAuthority> authorities) {
                RoleHierarchy hierarchy = delegate;
                if (hierarchy == null) {
                    hierarchy = delegate = authenticationService.loadRoleHierarchy();
                }
                return hierarchy.getReachableGrantedAuthorities(authorities);
            }
        };
    }
}
