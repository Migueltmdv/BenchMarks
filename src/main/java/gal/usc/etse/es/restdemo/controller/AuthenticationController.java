package gal.usc.etse.es.restdemo.controller;

import com.fasterxml.jackson.annotation.JsonView;
import gal.usc.etse.es.restdemo.configuration.GoogleLoginConfiguration;
import gal.usc.etse.es.restdemo.exception.DuplicateUserException;
import gal.usc.etse.es.restdemo.exception.InvalidRefreshTokenException;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.service.AuthenticationService;
import gal.usc.etse.es.restdemo.service.LoginRateLimiter;
import gal.usc.etse.es.restdemo.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.groups.Default;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.Cookie;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder;

import java.security.Principal;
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
    private final LoginRateLimiter rateLimiter;
    private final boolean secureCookie;

    @Value("${benchmarks.google.enabled:false}")
    private boolean googleEnabled;

    @Autowired
    public AuthenticationController(AuthenticationService authentication, UserService users,
                                    LoginRateLimiter rateLimiter,
                                    @Value("${auth.refresh.cookie-secure:true}") boolean secureCookie) {
        this.authentication = authentication;
        this.users = users;
        this.rateLimiter = rateLimiter;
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
    public ResponseEntity<Void> login(@RequestBody User user, HttpServletRequest request) {
        if (user.userID() == null || user.userID().isBlank() || user.password() == null || user.password().isEmpty()) {
            throw new BadCredentialsException("Missing credentials");
        }
        String ip = clientIp(request);
        rateLimiter.checkAllowed(ip, user.userID());
        try {
            User loggedUser = authentication.login(user);
            rateLimiter.onSuccess(user.userID());
            return tokenResponse(loggedUser);
        } catch (AuthenticationException ex) {
            rateLimiter.onFailure(ip, user.userID());
            throw ex;
        }
    }

    // request.getRemoteAddr() no se puede falsificar desde el cliente. Si algún día
    // la app va detrás de un proxy de confianza, habrá que habilitar su ForwardedHeaderFilter.
    private static String clientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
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

    @GetMapping("google/status")
    @SecurityRequirements
    public ResponseEntity<GoogleStatus> googleStatus(HttpServletRequest request) {
        var pending = googleEnabled ? GoogleLoginConfiguration.pending(request).orElse(null) : null;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new GoogleStatus(googleEnabled,
                pending == null ? null : pending.flowToken(),
                pending != null && users.findByGoogleSubject(pending.subject()).isPresent()));
    }

    @PostMapping(path = "google/complete", consumes = MediaType.APPLICATION_JSON_VALUE)
    @SecurityRequirements
    public ResponseEntity<Void> completeGoogleLogin(@Valid @RequestBody GoogleCompletion body, HttpServletRequest request)
            throws DuplicateUserException {
        var verified = requireGoogleLogin(request, body.flowToken());
        if (users.findByGoogleSubject(verified.subject()).isEmpty()) {
            if (body.userID() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Escolle un nome de usuario");
            }
            users.registerGoogleUser(body.userID(), verified.subject());
        }
        var response = tokenResponse(authentication.loginVerifiedGoogleUser(verified.subject()));
        GoogleLoginConfiguration.clearPending(request);
        return response;
    }

    @PostMapping(path = "google/link", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Void> linkGoogleLogin(@Valid @RequestBody GoogleCompletion body, HttpServletRequest request,
                                                Principal principal) {
        var verified = requireGoogleLogin(request, body.flowToken());
        if (!principal.getName().equals(body.userID())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A sesión non pertence á conta que queres vincular");
        }
        users.linkGoogleUser(principal.getName(), verified.subject());
        GoogleLoginConfiguration.clearPending(request);
        return ResponseEntity.noContent().build();
    }

    private GoogleLoginConfiguration.VerifiedLogin requireGoogleLogin(HttpServletRequest request, String flowToken) {
        if (!googleEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return GoogleLoginConfiguration.pending(request).filter(login -> login.flowToken().equals(flowToken))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "O acceso con Google caducou. Comeza de novo"));
    }

    public record GoogleStatus(boolean enabled, @Nullable String flowToken, boolean registered) { }

    public record GoogleCompletion(@NotBlank String flowToken,
                                   @Nullable @Pattern(regexp = User.USER_ID_PATTERN) String userID) { }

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
            throw new InvalidRefreshTokenException();
        }
        var session = authentication.refresh(refreshToken);
        return tokenResponse(session.user(), session.refreshToken());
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
                                       @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Nullable String token,
                                       HttpServletRequest request) {
        authentication.logout(refreshToken, token == null ? null : token.replaceFirst("^Bearer ", ""));
        GoogleLoginConfiguration.clearPending(request);

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", REFRESH_PATH, Duration.ZERO).toString())
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", LEGACY_REFRESH_PATH, Duration.ZERO).toString())
                .build();
    }

    private ResponseEntity<Void> tokenResponse(User loggedUser) {
        return tokenResponse(loggedUser, authentication.regenerateRefreshToken(loggedUser));
    }

    private ResponseEntity<Void> tokenResponse(User loggedUser, String refreshToken) {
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
