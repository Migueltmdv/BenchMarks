package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.Valoracion;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Valoraciones. El listado filtra con Query by Example: el servicio construye una valoración de
 * ejemplo con el banco o el autor y Spring Data genera el WHERE con los campos no nulos. Las lecturas
 * llevan {@code @EntityGraph} con el autor, el banco y las fotos, que son relaciones LAZY: sin él
 * habría una consulta extra por valoración (N+1). Los borrados derivados eliminan las valoraciones
 * de un banco o de un usuario antes de borrar este, porque el modelo no tiene cascade.
 */
@Repository
@NullMarked
public interface ValoracionRepository extends JpaRepository<Valoracion, Long> {
    @Override
    @EntityGraph(attributePaths = {"reviewer", "benchOfReview", "benchOfReview.photo", "photo"})
    <S extends Valoracion> Page<S> findAll(Example<S> example, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"reviewer", "benchOfReview", "benchOfReview.photo", "photo"})
    Optional<Valoracion> findById(Long id);

    @EntityGraph(attributePaths = {"benchOfReview", "benchOfReview.photo"})
    List<Valoracion> findByReviewer_UserIDOrderByDateDescReviewIdDesc(String userId);
    @EntityGraph(attributePaths = {"benchOfReview", "benchOfReview.photo"})
    Page<Valoracion> findByReviewer_UserIDOrderByDateDescReviewIdDesc(String userId, Pageable pageable);

    /** Id de la valoración del usuario sobre el banco, si la hay (como mucho una). */
    @Query("select v.reviewId from Valoracion v where v.reviewer.userID = :userId and v.benchOfReview.benchID = :benchId")
    Optional<Long> findIdByReviewerAndBench(@Param("userId") String userId, @Param("benchId") Long benchId);

    void deleteByBenchOfReview_BenchID(Long benchId);
    void deleteByReviewer_UserID(String userId);
    boolean existsByReviewIdAndReviewer_UserID(Long reviewId, String userId);
    boolean existsByPhoto_PhotoID(Long photoId);
}
