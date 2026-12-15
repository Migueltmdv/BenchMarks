package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.PhotoImage;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Bytes de las fotos (columna {@code image_data} de {@code photos}), separados de {@link PhotoRepository}
 * para que solo se carguen al pedir la imagen. Se leen con {@code findById} y se escriben con
 * {@link #storeImage} justo después de crear la Photo, con un UPDATE directo sobre la misma fila.
 */
@NullMarked
public interface PhotoImageRepository extends JpaRepository<PhotoImage, Long> {
    @Modifying
    @Query(value = "update photos set image_data = :data where photo_id = :id", nativeQuery = true)
    void storeImage(@Param("id") Long id, @Param("data") byte[] data);
}
