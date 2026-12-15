package gal.usc.etse.es.restdemo.filter;

import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.service.AuthenticationService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Autentica cada petición a partir del JWT de la cabecera 'Authorization: Bearer ...'.
 * Sin cabecera la petición sigue como anónima: SecurityConfiguration decide si la ruta lo admite.
 * Con un token válido se publica el usuario y sus roles en el SecurityContext.
 * Un token caducado, manipulado o de un usuario borrado no corta aquí la petición: se marca con
 * INVALID_TOKEN_ATTRIBUTE para que la cadena de seguridad responda 401 incluso en las rutas
 * públicas, y así el cliente sepa que debe renovar el token en vez de navegar como anónimo.
 * Solo se ejecuta dentro de la cadena de seguridad (ver SecurityConfiguration).
 */
@Component
public class JWTFilter extends OncePerRequestFilter {
    /** Atributo de la petición que indica que llegó un token, pero no era válido. */
    public static final String INVALID_TOKEN_ATTRIBUTE = JWTFilter.class.getName() + ".invalid";

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthenticationService authenticationService;

    public JWTFilter(AuthenticationService authenticationService) {
        this.authenticationService = authenticationService;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            chain.doFilter(request, response);
            return;
        }

        try {
            User user = authenticationService.parseJWT(header.substring(BEARER_PREFIX.length()));
            // Sin credenciales: el hash de la contraseña no tiene que viajar en el contexto.
            UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                    user.userID(),
                    null,
                    user.roles().stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList()
            );
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (JwtException | AuthenticationException | IllegalArgumentException e) {
            SecurityContextHolder.clearContext();
            request.setAttribute(INVALID_TOKEN_ATTRIBUTE, Boolean.TRUE);
        }

        chain.doFilter(request, response);
    }
}
