package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.BenchLike;
import gal.usc.etse.es.restdemo.model.entity.Bench;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * «Me gusta» de los usuarios a los bancos. Dar y quitar un «me gusta» son consultas nativas
 * idempotentes que devuelven las filas afectadas: el servicio solo actualiza el contador
 * {@code benches.likes} cuando el resultado es 1, así que repetir la petición no lo descuadra.
 */
@Repository
@NullMarked
public interface BenchLikeRepository extends JpaRepository<BenchLike, Long> {

    /** Devuelve 1 si se ha insertado y 0 si ya existía; la restricción única (bench_id, user_id) evita duplicados. */
    @Modifying
    @Query(value = """
            insert into bench_likes(bench_id, user_id) values (:benchId, :userId)
            on conflict (bench_id, user_id) do nothing
            """, nativeQuery = true)
    int register(@Param("benchId") Long benchId, @Param("userId") String userId);

    /** Devuelve 1 si existía y 0 si no. */
    @Modifying
    @Query(value = "delete from bench_likes where bench_id = :benchId and user_id = :userId", nativeQuery = true)
    int unregister(@Param("benchId") Long benchId, @Param("userId") String userId);

    @Query("select vote.bench.benchID from BenchLike vote where vote.user.userID = :userId")
    List<Long> findBenchIdsByUser(@Param("userId") String userId);

    /** El {@code join fetch} trae la foto de cada banco en la misma consulta (evita N+1). */
    @Query("""
            select bench from BenchLike vote join vote.bench bench left join fetch bench.photo
            where vote.user.userID = :userId order by vote.benchLikeID desc
            """)
    List<Bench> findBenchesByUser(@Param("userId") String userId);

    /** Al borrar una cuenta, quita sus «me gusta» y descuenta cada uno del contador de su banco en una sola sentencia. */
    @Modifying
    @Query(value = """
            with removed as (delete from bench_likes where user_id = :userId returning bench_id)
            update benches set likes = greatest(0, coalesce(likes, 0) - 1)
            where bench_id in (select bench_id from removed)
            """, nativeQuery = true)
    void removeUserVotes(@Param("userId") String userId);
}
