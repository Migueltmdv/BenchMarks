package gal.usc.etse.es.restdemo.configuration;

import gal.usc.etse.es.restdemo.controller.ErrorController;
import gal.usc.etse.es.restdemo.filter.JWTFilter;
import gal.usc.etse.es.restdemo.service.AuthenticationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.util.Collection;

/**
 * Cadena de seguridad HTTP de la aplicación.
 * - Rutas públicas: auth, errores, documentación, estáticos, health y las imágenes.
 * - El resto requiere autenticación mediante JWT.
 * - Sin CSRF y sin sesiones: cada petición se autentica con su token.
 * - Sin token válido -> 401 con 'WWW-Authenticate: Bearer'; con token pero sin
 *   permiso -> 403. Ambos con cuerpo ProblemDetail.
 * - Registra el JWTFilter y construye la jerarquía de roles desde la BD.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {
    private final JWTFilter jwtFilter;
    private final AuthenticationService authenticationService;
    private final JsonMapper mapper;

    @Autowired
    public SecurityConfiguration(JWTFilter jwtFilter, AuthenticationService authenticationService, JsonMapper mapper) {
        this.jwtFilter = jwtFilter;
        this.authenticationService = authenticationService;
        this.mapper = mapper;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectProvider<GoogleLoginConfiguration> googleLogin)
            throws Exception {
        var google = googleLogin.getIfAvailable();
        if (google != null) google.configure(http);
        return http.authorizeHttpRequests(authorize ->
                        // --- Rutas públicas (no requieren token) ---
                        authorize.requestMatchers("/auth/**").permitAll()          // login, registro, refresh, logout
                                .requestMatchers("/oauth2/authorization/google", "/login/oauth2/code/google").permitAll()
                                .requestMatchers("/error").permitAll()               // errores internos de Spring
                                .requestMatchers("/docs/**").permitAll()             // Swagger/OpenAPI/Scalar
                                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                                .requestMatchers("/", "/index.html", "/favicon.*").permitAll()
                                .requestMatchers("/*.js", "/*.css", "/*.html", "/*.png", "/*.ico", "/assets/**").permitAll()
                                .requestMatchers("/img/**").permitAll()              // imágenes de demostración
                                .requestMatchers(HttpMethod.GET, "/photos/*/image").permitAll()
                                .requestMatchers(HttpMethod.GET, "/users/*/avatar").permitAll()
                                // --- Todo lo demás requiere usuario autenticado ---
                                .anyRequest().authenticated()
                )
                // API sin formularios ni cookies de sesión: no hace falta CSRF.
                // (La cookie de refresh es SameSite=Strict y solo vale para /auth.)
                .csrf(AbstractHttpConfigurer::disable)
                // El filtro JWT se ejecuta en cada petición para autenticarla.
                .addFilterAfter(jwtFilter, BasicAuthenticationFilter.class)
                // Sin HttpSession: el estado de autenticación viaja en el token.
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

    private void writeProblem(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                              String type, String detail) throws IOException {
        ProblemDetail problem = ErrorController.problem(status, type, detail);
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        if (status == HttpStatus.UNAUTHORIZED) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        mapper.writeValue(response.getOutputStream(), problem);
    }

    // El JWTFilter solo debe ejecutarse dentro de la cadena de seguridad, no
    // también como filtro de servlet (Spring Boot registra todos los @Component Filter).
    @Bean
    public FilterRegistrationBean<JWTFilter> jwtFilterRegistration(JWTFilter filter) {
        FilterRegistrationBean<JWTFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    // Jerarquía leída de la BD: permite que ADMIN herede los permisos de USER
    // y que cada rol herede sus permisos (recurso:acción). Se carga en la primera
    // comprobación, cuando los scripts SQL de datos ya se han ejecutado.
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
