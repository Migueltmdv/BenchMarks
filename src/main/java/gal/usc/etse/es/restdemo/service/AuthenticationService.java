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
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Servicio central de autenticación.
 * - login: valida credenciales y emite un JWT firmado (RS256).
 * - refresh: renueva el JWT a partir del token registrado en PostgreSQL,
 *   sin volver a pedir la contraseña.
 * - regenerate/invalidate: gestionan los refresh tokens (TTL de 7 días).
 * - parseJWT: verifica el token y devuelve el usuario.
 * - loadRoleHierarchy: traduce roles y permisos de la BD a Spring Security.
 */
@Service
public class AuthenticationService {
    private final AuthenticationManager authenticationManager;
    private final KeyPair keyPair;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RefreshTokenRepository refreshTokenRepository;

    @Value("${auth.jwt.ttl:PT15M}")
    private Duration tokenTTL;

    @Value("${auth.refresh.ttl:P7D}")
    private Duration refreshTTL;

    @Autowired
    public AuthenticationService(
            AuthenticationManager authenticationManager,
            KeyPair keyPair,
            UserRepository userRepository,
            RoleRepository roleRepository,
            RefreshTokenRepository refreshTokenRepository
    ) {
        this.authenticationManager = authenticationManager;
        this.keyPair = keyPair;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.refreshTokenRepository = refreshTokenRepository;
    }

    // Solo se reintentan los fallos transitorios (p. ej. la BD no responde):
    // unas credenciales incorrectas o una cuenta bloqueada fallan a la primera.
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
        // 1. Spring Security valida el usuario y la contraseña (DaoAuthenticationProvider).
        Authentication auth = authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(user.userID(), user.password()));

        // 2. Se recogen las autoridades (ROLE_USER, ROLE_ADMIN...) para el claim.
        List<String> roles = auth.getAuthorities()
                .stream()
                .filter(authority -> authority instanceof SimpleGrantedAuthority)
                .map(GrantedAuthority::getAuthority)
                .toList();

        return issueToken(auth.getName(), roles);
    }

    // Construye y firma el JWT (15 minutos por defecto).
    private User issueToken(String username, List<String> roles) {
        String token = Jwts.builder()
                .subject(username)
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plus(tokenTTL)))
                .notBefore(Date.from(Instant.now()))
                .claim("roles", roles)
                .signWith(keyPair.getPrivate())
                .compact();

        // El DTO transporta el token en el campo password; el controller
        // lo copia a la cabecera Authorization y no lo serializa.
        return new User(username, null, null, null, null, null, null, token, null, new HashSet<>(roles));
    }

    @Transactional(rollbackFor = InvalidRefreshTokenException.class)
    public RefreshedSession refresh(String refreshToken) throws InvalidRefreshTokenException {
        String oldHash = hashRefreshToken(refreshToken);
        var storedToken = refreshTokenRepository.findByTokenHashAndExpiresAtAfter(oldHash, Instant.now())
                .orElseThrow(InvalidRefreshTokenException::new);
        var user = userRepository.findByUserID(storedToken.getUserId())
                .orElseThrow(InvalidRefreshTokenException::new);

        String nextToken = UUID.randomUUID().toString();
        Instant now = Instant.now();
        // Solo una petición puede cambiar el hash anterior, incluso entre instancias.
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

    // Cada inicio de sesión sustituye el refresh token anterior del usuario.
    public String regenerateRefreshToken(User user) {
        String token = UUID.randomUUID().toString();
        refreshTokenRepository.saveForUser(user.userID(), hashRefreshToken(token), Instant.now().plus(refreshTTL));
        return token;
    }

    // Logout: el usuario se identifica por el refresh token o, si no hay, por el
    // JWT (que tiene que ser válido). Si no se puede identificar no hay nada que cerrar.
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

    public User parseJWT(String token) throws JwtException {
        // Verifica la firma con la clave pública y extrae el payload.
        Claims claims = Jwts.parser()
                .verifyWith(keyPair.getPublic())
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String username = claims.getSubject();
        var user = userRepository.findByUserID(username);

        if (user.isPresent()) {
            return User.from(user.get());
        } else {
            throw new UsernameNotFoundException("Username not found");
        }
    }

    // Traduce las tablas role_hierarchy y role_permissions a la jerarquía
    // que entiende Spring Security (ADMIN incluye USER, etc.).
    public RoleHierarchy loadRoleHierarchy() {
        RoleHierarchyImpl.Builder builder = RoleHierarchyImpl.withRolePrefix("");

        roleRepository.findAll().forEach(role -> {
            if (!role.getIncludes().isEmpty()) {
                builder.role("ROLE_"+role.getRolename()).implies(
                        role.getIncludes().stream().map(i -> "ROLE_"+i.getRolename()).toArray(String[]::new)
                );
            }
            if (!role.getPermissions().isEmpty()) {
                builder.role("ROLE_"+role.getRolename()).implies(
                        role.getPermissions().stream().map(p -> p.getResource()+":"+p.getAction()).toArray(String[]::new)
                );
            }
        });

        return builder.build();
    }
}
