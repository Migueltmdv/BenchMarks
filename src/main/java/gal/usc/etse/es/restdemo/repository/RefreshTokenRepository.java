package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.RefreshToken;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Refresh tokens. Solo se guarda el hash del token, nunca el token, y hay uno por usuario (la clave
 * primaria es {@code user_id}): un nuevo inicio de sesión sustituye la sesión anterior. Las
 * operaciones son sentencias {@code @Modifying} condicionadas, de modo que dos peticiones
 * concurrentes con el mismo token no pueden usarlo las dos.
 */
@NullMarked
public interface RefreshTokenRepository extends Repository<RefreshToken, String> {
    Optional<RefreshToken> findByTokenHashAndExpiresAtAfter(String tokenHash, Instant now);

    /** Crea o sustituye el token del usuario ({@code ON CONFLICT ... DO UPDATE}). */
    @Modifying
    @Transactional
    @Query(value = """
            insert into refresh_tokens (user_id, token_hash, expires_at) values (:userId, :tokenHash, :expiresAt)
            on conflict (user_id) do update set token_hash = excluded.token_hash, expires_at = excluded.expires_at
            """, nativeQuery = true)
    void saveForUser(@Param("userId") String userId, @Param("tokenHash") String tokenHash,
                     @Param("expiresAt") Instant expiresAt);

    /**
     * Rotación: cambia el hash solo si el anterior sigue vigente. Devuelve 0 si otra petición ya lo
     * ha rotado; como la fila queda bloqueada por el UPDATE, solo una de dos peticiones concurrentes gana.
     */
    @Modifying
    @Query("""
            update RefreshToken t set t.tokenHash = :newHash, t.expiresAt = :expiresAt
            where t.tokenHash = :oldHash and t.expiresAt > :now
            """)
    int rotate(@Param("oldHash") String oldHash, @Param("newHash") String newHash,
               @Param("now") Instant now, @Param("expiresAt") Instant expiresAt);

    @Modifying
    @Transactional
    @Query("delete from RefreshToken t where t.tokenHash = :tokenHash and t.expiresAt > :now")
    int deleteActiveToken(@Param("tokenHash") String tokenHash, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Transactional
    @Query("delete from RefreshToken t where t.userId = :userId")
    void deleteAllByUser(@Param("userId") String userId);

    @Modifying
    @Transactional
    @Query("delete from RefreshToken t where t.expiresAt <= :now")
    void deleteExpired(@Param("now") Instant now);
}
