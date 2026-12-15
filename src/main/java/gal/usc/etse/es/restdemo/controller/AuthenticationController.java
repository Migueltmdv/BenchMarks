package gal.usc.etse.es.restdemo.controller;

import com.fasterxml.jackson.annotation.JsonView;
import gal.usc.etse.es.restdemo.annotation.RateLimited;
import gal.usc.etse.es.restdemo.configuration.GoogleLoginConfiguration;
import gal.usc.etse.es.restdemo.exception.DuplicateUserException;
import gal.usc.etse.es.restdemo.exception.InvalidRefreshTokenException;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.service.AuthenticationService;
import gal.usc.etse.es.restdemo.service.LoginRateLimiter;
import gal.usc.etse.es.restdemo.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.groups.Default;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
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
import java.time.temporal.ChronoUnit;

/**
 * Alta de cuentas y sesión.
 * <ul>
 *   <li>login: valida las credenciales y devuelve el JWT (15 min) en la cabecera Authorization
 *       y el refresh token (7 días) en una cookie HttpOnly, fuera del alcance de JavaScript.</li>
 *   <li>register: crea un usuario con rol USER (nunca otro, aunque se envíe).</li>
 *   <li>refresh: renueva el JWT con solo la cookie (el JWT puede haber caducado) y rota el refresh
 *       token, de modo que uno robado deja de valer en cuanto el dueño lo usa.</li>
 *   <li>logout: invalida los refresh tokens del usuario y borra la cookie.</li>
 *   <li>google/*: completan el inicio de sesión con Google (ver GoogleLoginConfiguration) y emiten
 *       el mismo JWT propio que el login con contraseña.</li>
 * </ul>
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
    private final boolean googleEnabled;

    public AuthenticationController(AuthenticationService authentication, UserService users,
                                    LoginRateLimiter rateLimiter,
                                    @Value("${auth.refresh.cookie-secure:true}") boolean secureCookie,
                                    @Value("${benchmarks.google.enabled:false}") boolean googleEnabled) {
        this.authentication = authentication;
        this.users = users;
        this.rateLimiter = rateLimiter;
        this.secureCookie = secureCookie;
        this.googleEnabled = googleEnabled;
    }

    // Responde 204 sin cuerpo: el JWT va en la cabecera Authorization y el refresh token en la cookie.
    @Operation(
            summary = "Iniciar sesión",
            description = "Devolve o JWT (válido 15 minutos) na cabeceira Authorization e un refresh token (7 días) nunha cookie HttpOnly."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Sesión iniciada",
                    headers = {@Header(name = HttpHeaders.AUTHORIZATION, description = "Bearer <JWT>"), @Header(name = HttpHeaders.SET_COOKIE, description = "Refresh token (RefreshToken, HttpOnly, SameSite=Strict, Path=/auth)")}),
            @ApiResponse(responseCode = "400", description = "O corpo falta ou non é JSON válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Usuario ou contrasinal incorrectos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Demasiados intentos: límite do endpoint ou bloqueo por fallos (Retry-After)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @PostMapping(
            path = "login",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    @PreAuthorize("isAnonymous()")
    // Cuenta los intentos por cliente, acierten o fallen. El bloqueo tras varios fallos
    // (LoginRateLimiter, por IP y por usuario) es una protección aparte contra fuerza bruta.
    @RateLimited(capacity = 20, duration = 1, unit = ChronoUnit.MINUTES)
    public ResponseEntity<Void> login(@RequestBody User user, HttpServletRequest request) {
        if (user.userID() == null || user.userID().isBlank() || user.password() == null || user.password().isEmpty()) {
            throw new BadCredentialsException("Missing credentials");
        }
        // getRemoteAddr() no lo controla el cliente. En producción, detrás del proxy,
        // server.forward-headers-strategy=native hace que sea la IP real (X-Forwarded-For del proxy).
        String ip = request.getRemoteAddr();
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

    @Operation(summary = "Crear unha conta",
            description = "Os usuarios novos teñen sempre o rol USER. Usuario de 3 a 30 letras, números, '.', '_' ou '-'; "
                    + "contrasinal de polo menos 8 caracteres cunha maiúscula e un número. Responde 201 con Location.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Conta creada",
                    headers = @Header(name = HttpHeaders.LOCATION, description = "URI do usuario creado", schema = @Schema(type = "string", format = "uri"))),
            @ApiResponse(responseCode = "400", description = "Datos non válidos (errors indica o problema de cada campo)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "O usuario xa existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións (Retry-After)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @PostMapping(
            path = "register",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    @PreAuthorize("isAnonymous()")
    @RateLimited(capacity = 20, duration = 1, unit = ChronoUnit.HOURS)
    @JsonView(User.Views.Public.class)
    public ResponseEntity<User> register(@RequestBody @Validated({Default.class, User.Views.Create.class}) User user) throws DuplicateUserException {
        User createdUser = users.create(user);

        return ResponseEntity.created(MvcUriComponentsBuilder.fromMethodName(UserController.class, "get", createdUser.userID(), null).build().toUri())
                .body(createdUser);
    }

    @Operation(summary = "Estado do acceso con Google",
            description = "Indica se o acceso con Google está activado e, se hai un inicio con Google pendente, o seu flowToken "
                    + "e se esa conta de Google xa está rexistrada.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Estado do acceso con Google"),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións (Retry-After)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping(path = "google/status", produces = MediaType.APPLICATION_JSON_VALUE)
    @SecurityRequirements
    public ResponseEntity<GoogleStatus> googleStatus(HttpServletRequest request) {
        var pending = googleEnabled ? GoogleLoginConfiguration.pending(request).orElse(null) : null;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new GoogleStatus(googleEnabled,
                pending == null ? null : pending.flowToken(),
                pending != null && users.findByGoogleSubject(pending.subject()).isPresent()));
    }

    @Operation(summary = "Completar o acceso con Google",
            description = "Tras volver de Google: se a conta é nova crea o usuario co userID indicado. Devolve o JWT en Authorization "
                    + "e o refresh token na cookie, coma o login.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Sesión iniciada",
                    headers = {@Header(name = HttpHeaders.AUTHORIZATION, description = "Bearer <JWT>"), @Header(name = HttpHeaders.SET_COOKIE, description = "Refresh token (RefreshToken, HttpOnly, SameSite=Strict, Path=/auth)")}),
            @ApiResponse(responseCode = "400", description = "Falta escoller un nome de usuario ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "O acceso con Google caducou ou o flowToken non coincide",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O acceso con Google non está activado",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "O nome de usuario xa existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións (Retry-After)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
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

    @Operation(summary = "Vincular Google á conta activa",
            description = "Asocia a conta de Google verificada á conta local do JWT (userID debe ser o da sesión).")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Conta vinculada"),
            @ApiResponse(responseCode = "400", description = "Datos non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "O acceso con Google caducou ou a sesión é doutra conta",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O acceso con Google non está activado",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións (Retry-After)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping(path = "google/link", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> linkGoogleLogin(@Valid @RequestBody GoogleCompletion body, HttpServletRequest request,
                                                @Parameter(hidden = true) Principal principal) {
        var verified = requireGoogleLogin(request, body.flowToken());
        // Cada cuenta solo puede vincular su propio Google, nunca el de otra.
        if (!principal.getName().equals(body.userID())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A sesión non pertence á conta que queres vincular");
        }
        users.linkGoogleUser(principal.getName(), verified.subject());
        GoogleLoginConfiguration.clearPending(request);
        return ResponseEntity.noContent().build();
    }

    // El flowToken liga la petición con el inicio de sesión verificado que guardó Spring Security en
    // la sesión: sin él, otra pestaña o sitio no puede completar un acceso ajeno. Con Google
    // desactivado las rutas responden 404, como si no existiesen.
    private GoogleLoginConfiguration.VerifiedLogin requireGoogleLogin(HttpServletRequest request, String flowToken) {
        if (!googleEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return GoogleLoginConfiguration.pending(request).filter(login -> login.flowToken().equals(flowToken))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "O acceso con Google caducou. Comeza de novo"));
    }

    @Schema(description = "Estado do acceso con Google")
    public record GoogleStatus(@Schema(description = "Se o acceso con Google está activado") boolean enabled,
                               @Schema(description = "Token do inicio con Google pendente (null se non hai)", nullable = true) @Nullable String flowToken,
                               @Schema(description = "Se a conta de Google pendente xa ten usuario") boolean registered) { }

    @Schema(description = "Datos para completar ou vincular o acceso con Google")
    public record GoogleCompletion(@Schema(description = "flowToken de GET /auth/google/status") @NotBlank String flowToken,
                                   @Schema(description = "Nome de usuario (para contas novas ou para vincular)", example = "alba.souto")
                                   @Nullable @Pattern(regexp = User.USER_ID_PATTERN) String userID) { }

    @Operation(
            summary = "Renovar o JWT",
            description = "Usa só o refresh token da cookie (o JWT pode estar caducado). Devolve un JWT novo na cabeceira Authorization e rota o refresh token."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "JWT renovado e refresh token rotado",
                    headers = {@Header(name = HttpHeaders.AUTHORIZATION, description = "Bearer <JWT>"), @Header(name = HttpHeaders.SET_COOKIE, description = "Refresh token (RefreshToken, HttpOnly, SameSite=Strict, Path=/auth)")}),
            @ApiResponse(responseCode = "401", description = "Falta a cookie de refresh, caducou ou xa se usou",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións (Retry-After)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirement(name = "refresh")
    @PostMapping("refresh")
    @RateLimited(capacity = 30, duration = 1, unit = ChronoUnit.MINUTES)
    public ResponseEntity<Void> refresh(@Parameter(hidden = true) @CookieValue(name = REFRESH_TOKEN_COOKIE_NAME, required = false) @Nullable String refreshToken)
            throws InvalidRefreshTokenException {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new InvalidRefreshTokenException();
        }
        var session = authentication.refresh(refreshToken);
        return tokenResponse(session.user(), session.refreshToken());
    }

    // Funciona aunque el JWT haya caducado: el usuario se identifica por la cookie y, si no la hay,
    // por el JWT. Sin ninguno de los dos también responde 204: cerrar sesión siempre "funciona".
    @Operation(
            summary = "Pechar sesión",
            description = "Invalida os refresh tokens do usuario (identificado pola cookie ou, na súa falta, polo JWT) e borra a cookie. Responde sempre 204."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Sesión pechada e cookie borrada",
                    headers = @Header(name = HttpHeaders.SET_COOKIE, description = "RefreshToken baleira con Max-Age=0"))
    })
    @SecurityRequirements({@SecurityRequirement(name = "refresh"), @SecurityRequirement(name = "jwt"), @SecurityRequirement(name = "")})
    @PostMapping("logout")
    public ResponseEntity<Void> logout(@Parameter(hidden = true) @CookieValue(name = REFRESH_TOKEN_COOKIE_NAME, required = false) @Nullable String refreshToken,
                                       @Parameter(hidden = true) @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Nullable String token,
                                       HttpServletRequest request) {
        authentication.logout(refreshToken, token == null ? null : token.replaceFirst("^Bearer ", ""));
        GoogleLoginConfiguration.clearPending(request);
        // También se borra la cookie con la ruta antigua, por si el navegador aún la conserva.

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", REFRESH_PATH, Duration.ZERO).toString())
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", LEGACY_REFRESH_PATH, Duration.ZERO).toString())
                .build();
    }

    private ResponseEntity<Void> tokenResponse(User loggedUser) {
        return tokenResponse(loggedUser, authentication.regenerateRefreshToken(loggedUser));
    }

    // AuthenticationService devuelve el JWT firmado en el campo password del DTO; aquí pasa a la
    // cabecera Authorization y el DTO nunca se serializa.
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
