package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.Bench;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repositorio de bancos. El listado con filtros combinables usa Specifications
 * ({@link BenchSpecifications}); la paginación por cursor usa consultas derivadas sobre
 * {@code benchID}. Todas las lecturas de bancos llevan {@code @EntityGraph} con la foto: la relación
 * es LAZY y, sin él, cada banco de una página lanzaría su propia consulta (problema N+1).
 * Los métodos {@code @Modifying} nativos limpian las referencias antes de borrar un banco (favoritos y
 * «me gusta») o un usuario (propietario), porque esas relaciones no tienen lado inverso con cascade.
 */
@Repository
@NullMarked
public interface BenchRepository extends JpaRepository<Bench, Long>, JpaSpecificationExecutor<Bench> {
    @Override
    @EntityGraph(attributePaths = "photo")
    Page<Bench> findAll(Specification<Bench> spec, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = "photo")
    Optional<Bench> findById(Long id);

    @EntityGraph(attributePaths = "photo")
    Slice<Bench> findAllBy(Pageable pageable);

    @EntityGraph(attributePaths = "photo")
    Slice<Bench> findByBenchIDGreaterThan(Long after, Pageable pageable);

    /**
     * Bloquea la fila del banco ({@code SELECT ... FOR UPDATE}) hasta el final de la transacción, para
     * que dos ediciones, «me gusta» o borrados del mismo banco no se pisen. El banco se carga después
     * con {@link #findById}.
     */
    @Query(value = "select bench_id from benches where bench_id = :id for update", nativeQuery = true)
    Optional<Long> lockById(@Param("id") Long id);

    boolean existsByBenchIDAndOwner_UserID(Long benchId, String userId);
    boolean existsByPhoto_PhotoID(Long photoId);

    /** Al borrar un usuario sus bancos se conservan sin propietario: desde entonces solo un ADMIN puede editarlos. */
    @Modifying
    @Query(value = "UPDATE benches SET owner_id = NULL WHERE owner_id = :userId", nativeQuery = true)
    void clearOwner(@Param("userId") String userId);

    @Modifying
    @Query(value = "DELETE FROM user_favorite_benches WHERE bench_id = :benchId", nativeQuery = true)
    void deleteFavoritesByBenchId(@Param("benchId") Long benchId);

    @Modifying
    @Query(value = "DELETE FROM bench_likes WHERE bench_id = :benchId", nativeQuery = true)
    void deleteLikesByBenchId(@Param("benchId") Long benchId);
}
