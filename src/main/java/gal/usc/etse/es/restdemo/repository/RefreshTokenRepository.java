package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.RefreshToken;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio CRUD de refresh tokens en Redis.
 * findByToken busca el UUID y deleteAllByUser invalida todas las sesiones
 * de un usuario (logout o rotación del token).
 */
@SuppressWarnings("UnusedReturnValue")
@NullMarked
@Repository
public interface RefreshTokenRepository extends CrudRepository<RefreshToken, String> {
    List<RefreshToken> findAllByUser(String user);

    // Los repositorios de Redis no ejecutan consultas derivadas de borrado
    // (deleteAllBy... no borraba nada), así que se buscan y se borran a mano.
    default Collection<RefreshToken> deleteAllByUser(String user) {
        List<RefreshToken> tokens = findAllByUser(user);
        deleteAll(tokens);
        return tokens;
    }

    Optional<RefreshToken> findByToken(String token);
}
