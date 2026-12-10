package gal.usc.etse.es.restdemo.controller;

import com.fasterxml.jackson.annotation.JsonView;
import gal.usc.etse.es.restdemo.exception.DuplicateUserException;
import gal.usc.etse.es.restdemo.exception.InvalidRefreshTokenException;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.service.AuthenticationService;
import gal.usc.etse.es.restdemo.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.groups.Default;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.Cookie;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder;

import java.time.Duration;

/**
 * Endpoints de autenticación.
 * - login: valida credenciales, devuelve el JWT en la cabecera Authorization
 *   y el refresh token en una cookie HttpOnly.
 * - register: crea un usuario nuevo con rol USER.
 * - refresh: renueva el JWT usando solo la cookie de refresh (el JWT puede
 *   haber caducado) y rota el refresh token.
 * - logout: invalida los refresh tokens del usuario y borra la cookie.
 */
@NullMarked
@RestController
@RequestMapping("auth")
@Tag(name = "Autenticación", description = "Rexistro, inicio de sesión con JWT, renovación e peche de sesión")
public class AuthenticationController {
    // Sin el prefijo __Secure-: los navegadores descartan esas cookies si la app se sirve por http
    // (por ejemplo en http://localhost). El atributo Secure lo decide auth.refresh.cookie-secure.
    private static final String REFRESH_TOKEN_COOKIE_NAME = "RefreshToken";
    // La cookie vale para todo /auth para que también llegue a /auth/logout.
    private static final String REFRESH_PATH = "/auth";
    // Ruta que usaban las versiones anteriores: se borra también al cerrar sesión.
    private static final String LEGACY_REFRESH_PATH = "/auth/refresh";

    private final AuthenticationService authentication;
    private final UserService users;
    private final boolean secureCookie;

    @Autowired
    public AuthenticationController(AuthenticationService authentication, UserService users,
                                    @Value("${auth.refresh.cookie-secure:true}") boolean secureCookie) {
        this.authentication = authentication;
        this.users = users;
        this.secureCookie = secureCookie;
    }

    // Login: responde 204 sin cuerpo. El JWT va en la cabecera Authorization
    // y el refresh token en una cookie HttpOnly limitada a /auth.
    @Operation(
            summary = "Iniciar sesión",
            description = "Devolve o JWT (válido 15 minutos) na cabeceira Authorization e un refresh token (7 días) nunha cookie HttpOnly."
    )
    @ApiResponse(responseCode = "204", headers = @Header(name = HttpHeaders.AUTHORIZATION, description = "Bearer <JWT>"))
    @SecurityRequirements
    @PostMapping(
            path = "login",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    @PreAuthorize("isAnonymous()")
    public ResponseEntity<Void> login(@RequestBody User user) {
        if (user.userID() == null || user.userID().isBlank() || user.password() == null || user.password().isEmpty()) {
            throw new BadCredentialsException("Missing credentials");
        }
        User loggedUser = authentication.login(user);
        return tokenResponse(loggedUser);
    }

    @Operation(summary = "Crear unha conta", description = "Os usuarios novos teñen sempre o rol USER.")
    @SecurityRequirements
    @PostMapping(
            path = "register",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    @PreAuthorize("isAnonymous()")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<User> register(@RequestBody @Validated({Default.class, User.Views.Create.class}) User user) throws DuplicateUserException {
        User createdUser = users.create(user);

        return ResponseEntity.created(MvcUriComponentsBuilder.fromMethodName(UserController.class, "get", createdUser.userID()).build().toUri())
                .body(createdUser);
    }

    // Renueva el JWT leyendo el refresh token de la cookie. No exige un JWT válido.
    @Operation(
            summary = "Renovar o JWT",
            description = "Usa só o refresh token da cookie (o JWT pode estar caducado). Devolve un JWT novo na cabeceira Authorization e rota o refresh token."
    )
    @ApiResponse(responseCode = "204", headers = @Header(name = HttpHeaders.AUTHORIZATION, description = "Bearer <JWT>"))
    @SecurityRequirements
    @PostMapping("refresh")
    public ResponseEntity<Void> refresh(@CookieValue(name = REFRESH_TOKEN_COOKIE_NAME, required = false) @Nullable String refreshToken)
            throws InvalidRefreshTokenException {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new InvalidRefreshTokenException("");
        }
        User user = authentication.login(refreshToken);
        return tokenResponse(user);
    }

    // Logout: invalida los refresh tokens del usuario y borra la cookie.
    // Funciona aunque el JWT haya caducado: el usuario se identifica por la cookie.
    @Operation(
            summary = "Pechar sesión",
            description = "Invalida os refresh tokens do usuario (identificado pola cookie ou, na súa falta, polo JWT) e borra a cookie. Responde sempre 204."
    )
    @SecurityRequirements
    @PostMapping("logout")
    public ResponseEntity<Void> logout(@CookieValue(name = REFRESH_TOKEN_COOKIE_NAME, required = false) @Nullable String refreshToken,
                                       @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Nullable String token) {
        authentication.logout(refreshToken, token == null ? null : token.replaceFirst("^Bearer ", ""));

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", REFRESH_PATH, Duration.ZERO).toString())
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", LEGACY_REFRESH_PATH, Duration.ZERO).toString())
                .build();
    }

    private ResponseEntity<Void> tokenResponse(User loggedUser) {
        String refreshToken = authentication.regenerateRefreshToken(loggedUser);

        return ResponseEntity.noContent()
                .headers(headers -> headers.setBearerAuth(loggedUser.password()))
                .header(HttpHeaders.SET_COOKIE, refreshCookie(refreshToken, REFRESH_PATH, authentication.getRefreshTTL()).toString())
                .build();
    }

    private ResponseCookie refreshCookie(String value, String path, Duration maxAge) {
        return ResponseCookie.from(REFRESH_TOKEN_COOKIE_NAME, value)
                .secure(secureCookie)
                .httpOnly(true)
                .sameSite(Cookie.SameSite.STRICT.toString())
                .path(path)
                .maxAge(maxAge)
                .build();
    }
}
