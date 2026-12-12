package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.Valoracion;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Acceso a valoraciones con filtros derivados por banco y por usuario.
 * deleteByBenchOfReview_BenchID se usa para borrar en cascada manualmente
 * cuando se elimina un banco.
 */
@Repository
@NullMarked
public interface ValoracionRepository extends JpaRepository<Valoracion, Long> {
    Page<Valoracion> findByBenchOfReview_BenchID(Long benchId, Pageable pageable);
    Page<Valoracion> findByReviewer_UserID(String userId, Pageable pageable);
    @EntityGraph(attributePaths = "benchOfReview")
    List<Valoracion> findByReviewer_UserIDOrderByDateDescReviewIdDesc(String userId);
    @EntityGraph(attributePaths = "benchOfReview")
    Page<Valoracion> findByReviewer_UserIDOrderByDateDescReviewIdDesc(String userId, Pageable pageable);
    void deleteByBenchOfReview_BenchID(Long benchId);
    void deleteByReviewer_UserID(String userId);
    boolean existsByPhoto_PhotoID(Long photoId);
}
