package gal.usc.etse.es.restdemo.filter;

import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.service.AuthenticationService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Filtro que autentica cada petición a partir del token JWT.
 * 1. Si no hay 'Authorization: Bearer ...', deja pasar sin autenticar.
 * 2. Verifica la firma del token y carga el usuario desde la BD.
 * 3. Publica la autenticación en el SecurityContext con sus roles.
 * 4. Si el token es inválido o ha expirado (o su usuario ya no existe), limpia
 *    el contexto, lo marca en la petición y continúa; el AuthenticationEntryPoint
 *    de SecurityConfiguration responderá 401 en las rutas protegidas.
 */
@Component
public class JWTFilter extends OncePerRequestFilter {
    // Atributo de la petición que indica que llegó un token, pero no era válido.
    public static final String INVALID_TOKEN_ATTRIBUTE = JWTFilter.class.getName() + ".invalid";

    private final AuthenticationService authenticationService;

    @Autowired
    public JWTFilter(AuthenticationService authenticationService) {
        this.authenticationService = authenticationService;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain chain
    ) throws ServletException, IOException {
        String token = request.getHeader(HttpHeaders.AUTHORIZATION);

        // Sin cabecera Bearer no hay nada que autenticar: se deja pasar.
        if (token == null || !token.startsWith("Bearer ")) {
            chain.doFilter(request, response);
            return;
        }

        try {
            // Verifica la firma con la clave pública y carga el usuario de la BD.
            User user = authenticationService.parseJWT(token.replaceFirst("^Bearer ", ""));

            // Autenticación válida para el resto de la petición: usuario + roles
            // (sin credenciales: el hash de la contraseña no se guarda en el contexto).
            UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                    user.userID(),
                    null,
                    user.roles().stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList()
            );

            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (JwtException | AuthenticationException | IllegalArgumentException e) {
            // Token expirado, manipulado o de un usuario borrado: se limpia el contexto y se sigue.
            // La cadena de seguridad devolverá 401 en las rutas protegidas.
            SecurityContextHolder.clearContext();
            request.setAttribute(INVALID_TOKEN_ATTRIBUTE, Boolean.TRUE);
        }

        chain.doFilter(request, response);
    }
}