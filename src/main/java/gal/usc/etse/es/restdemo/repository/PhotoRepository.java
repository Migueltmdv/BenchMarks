package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.Photo;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repositorio CRUD de fotos (metadatos y binario).
 */
@Repository
@NullMarked
public interface PhotoRepository extends JpaRepository<Photo, Long> {
    // Al borrar un usuario sus fotos se conservan (pueden estar en bancos) sin autor.
    @Modifying
    @Query(value = "update photos set uploader_id = null where uploader_id = :userId", nativeQuery = true)
    void clearUploader(@Param("userId") String userId);
}
