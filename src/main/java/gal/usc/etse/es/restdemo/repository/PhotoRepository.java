package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.Photo;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Metadatos de las fotos. Los bytes de la imagen están en la misma tabla, pero se leen y escriben
 * con {@link PhotoImageRepository}: así los listados de fotos, bancos y valoraciones no cargan la
 * imagen de cada fila.
 */
@Repository
@NullMarked
public interface PhotoRepository extends JpaRepository<Photo, Long> {
    boolean existsByPhotoIDAndUploader_UserID(Long photoId, String userId);

    /** Al borrar un usuario sus fotos se conservan sin autor, porque pueden estar en bancos y valoraciones de otros. */
    @Modifying
    @Query(value = "update photos set uploader_id = null where uploader_id = :userId", nativeQuery = true)
    void clearUploader(@Param("userId") String userId);
}
