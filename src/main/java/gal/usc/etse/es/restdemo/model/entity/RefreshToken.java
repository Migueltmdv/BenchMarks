package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

/**
 * Refresh token vigente de un usuario (tabla 'refresh_tokens'). Solo se guarda el hash SHA-256: si se
 * filtra la base de datos, los tokens no sirven. Hay uno por usuario (la clave es user_id), así que
 * iniciar sesión de nuevo sustituye al anterior. Se escribe con las consultas de RefreshTokenRepository.
 */
@Entity
@Table(name = "refresh_tokens", indexes = @Index(name = "idx_refresh_tokens_expires_at", columnList = "expires_at"))
public class RefreshToken {
    @Id
    @Column(name = "user_id")
    private String userId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected RefreshToken() {}

    public String getUserId() { return userId; }
}
