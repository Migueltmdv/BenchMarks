package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.exception.InvalidRefreshTokenException;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.repository.RefreshTokenRepository;
import gal.usc.etse.es.restdemo.repository.RoleRepository;
import gal.usc.etse.es.restdemo.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Autenticación propia de BenchMarks: emite y verifica los JWT y gestiona los refresh tokens.
 * <ul>
 *   <li>El JWT dura poco (15 min) y no se guarda: se firma con la clave privada del almacén de claves y se
 *       verifica con la pública, así que cada petición se autentica sin consultar sesiones.</li>
 *   <li>El refresh token dura 7 días, viaja en una cookie HttpOnly y en la BD solo se guarda su hash.
 *       Cada uso lo rota; la rotación es una actualización condicional, de modo que si dos peticiones
 *       usan el mismo token solo una lo consigue.</li>
 *   <li>Los permisos no van en el JWT: el claim lleva los roles y {@link #loadRoleHierarchy} los expande
 *       a autoridades recurso:acción, así un cambio en sql/auth.sql no obliga a reemitir tokens.</li>
 * </ul>
 */
@Service
public class AuthenticationService {
    private final AuthenticationManager authenticationManager;
    private final KeyPair keyPair;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final Duration tokenTTL;
    private final Duration refreshTTL;

    public AuthenticationService(AuthenticationManager authenticationManager, KeyPair keyPair,
                                 UserRepository userRepository, RoleRepository roleRepository,
                                 RefreshTokenRepository refreshTokenRepository,
                                 @Value("${auth.jwt.ttl:PT15M}") Duration tokenTTL,
                                 @Value("${auth.refresh.ttl:P7D}") Duration refreshTTL) {
        this.authenticationManager = authenticationManager;
        this.keyPair = keyPair;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.tokenTTL = tokenTTL;
        this.refreshTTL = refreshTTL;
    }

    /**
     * Comprueba usuario y contraseña (DaoAuthenticationProvider) y emite el JWT. Solo se reintentan los
     * fallos transitorios, como una BD que no responde: unas credenciales incorrectas o una cuenta
     * bloqueada fallan a la primera. El límite de concurrencia protege el hash de contraseñas, que es caro.
     */
    @Retryable(
            excludes = {BadCredentialsException.class, AccountStatusException.class},
            maxRetries = 3,
            delay = 300,
            jitter = 50,
            timeUnit = TimeUnit.MILLISECONDS,
            multiplier = 2
    )
    @ConcurrencyLimit(10)
    public User login(User user) throws AuthenticationException {
        Authentication auth = authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(user.userID(), user.password()));
        List<String> roles = auth.getAuthorities()
                .stream()
                .filter(authority -> authority instanceof SimpleGrantedAuthority)
                .map(GrantedAuthority::getAuthority)
                .toList();

        return issueToken(auth.getName(), roles);
    }

    private User issueToken(String username, List<String> roles) {
        String token = Jwts.builder()
                .subject(username)
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plus(tokenTTL)))
                .notBefore(Date.from(Instant.now()))
                .claim("roles", roles)
                .signWith(keyPair.getPrivate())
                .compact();

        // El DTO lleva el token en el campo password (WRITE_ONLY, nunca se serializa) y el controlador
        // lo copia a la cabecera Authorization.
        return new User(username, null, null, null, null, null, null, token, null, new HashSet<>(roles));
    }

    /** Canjea un refresh token vigente por un JWT nuevo y lo rota. */
    @Transactional(rollbackFor = InvalidRefreshTokenException.class)
    public RefreshedSession refresh(String refreshToken) throws InvalidRefreshTokenException {
        String oldHash = hashRefreshToken(refreshToken);
        var storedToken = refreshTokenRepository.findByTokenHashAndExpiresAtAfter(oldHash, Instant.now())
                .orElseThrow(InvalidRefreshTokenException::new);
        var user = userRepository.findByUserID(storedToken.getUserId())
                .orElseThrow(InvalidRefreshTokenException::new);

        String nextToken = UUID.randomUUID().toString();
        Instant now = Instant.now();
        // UPDATE ... WHERE token_hash = viejo: solo una petición puede cambiarlo, aunque haya varias instancias.
        if (refreshTokenRepository.rotate(oldHash, hashRefreshToken(nextToken), now, now.plus(refreshTTL)) == 0) {
            throw new InvalidRefreshTokenException();
        }
        return new RefreshedSession(issueTokenForAccount(user), nextToken);
    }

    public record RefreshedSession(User user, String refreshToken) {}

    public User loginVerifiedGoogleUser(String subject) {
        return issueTokenForAccount(userRepository.findByGoogleSubject(subject)
                .orElseThrow(() -> new UsernameNotFoundException("Conta de Google sen vincular")));
    }

    private User issueTokenForAccount(gal.usc.etse.es.restdemo.model.entity.User user) {
        return issueToken(user.getUserID(), user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }

    public Duration getRefreshTTL() {
        return refreshTTL;
    }

    /** Cada inicio de sesión sustituye el refresh token anterior del usuario. */
    public String regenerateRefreshToken(User user) {
        String token = UUID.randomUUID().toString();
        refreshTokenRepository.saveForUser(user.userID(), hashRefreshToken(token), Instant.now().plus(refreshTTL));
        return token;
    }

    /**
     * Cierra la sesión. El usuario se identifica por el refresh token o, si no lo hay, por un JWT válido;
     * así el logout funciona aunque el JWT haya caducado. Si no se identifica, no hay nada que cerrar.
     */
    public void logout(@Nullable String refreshToken, @Nullable String jwt) {
        if (refreshToken != null && !refreshToken.isBlank()
                && refreshTokenRepository.deleteActiveToken(hashRefreshToken(refreshToken), Instant.now()) > 0) {
            return;
        }
        if (jwt != null && !jwt.isBlank()) {
            try {
                refreshTokenRepository.deleteAllByUser(parseJWT(jwt).userID());
            } catch (JwtException | AuthenticationException | IllegalArgumentException e) {
                // Token inválido o caducado: no hay sesión que cerrar.
            }
        }
    }

    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    public void deleteExpiredRefreshTokens() {
        refreshTokenRepository.deleteExpired(Instant.now());
    }

    private static String hashRefreshToken(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no está disponible", e);
        }
    }

    /** Verifica la firma y la caducidad del JWT y devuelve el usuario, que tiene que seguir existiendo. */
    public User parseJWT(String token) throws JwtException {
        Claims claims = Jwts.parser()
                .verifyWith(keyPair.getPublic())
                .build()
                .parseSignedClaims(token)
                .getPayload();

        return userRepository.findByUserID(claims.getSubject())
                .map(User::from)
                .orElseThrow(() -> new UsernameNotFoundException("Username not found"));
    }

    /**
     * Traduce role_hierarchy y role_permissions a la jerarquía de Spring Security: ROLE_ADMIN implica
     * ROLE_USER y cada rol implica sus permisos recurso:acción, que son las autoridades de los @PreAuthorize.
     */
    public RoleHierarchy loadRoleHierarchy() {
        RoleHierarchyImpl.Builder builder = RoleHierarchyImpl.withRolePrefix("");

        roleRepository.findAll().forEach(role -> {
            if (!role.getIncludes().isEmpty()) {
                builder.role("ROLE_" + role.getRolename()).implies(
                        role.getIncludes().stream().map(i -> "ROLE_" + i.getRolename()).toArray(String[]::new)
                );
            }
            if (!role.getPermissions().isEmpty()) {
                builder.role("ROLE_" + role.getRolename()).implies(
                        role.getPermissions().stream().map(p -> p.getResource() + ":" + p.getAction()).toArray(String[]::new)
                );
            }
        });

        return builder.build();
    }
}
