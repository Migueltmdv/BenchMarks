package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * Bytes de una foto: la misma tabla 'photos' que Photo, pero solo con el id, el tipo y la imagen.
 * Solo se carga al servir GET /photos/{id}/image. Es @Immutable porque los bytes se escriben una vez,
 * con PhotoImageRepository.storeImage, justo después de insertar los metadatos.
 */
@Entity
@Immutable
@Table(name = "photos")
public class PhotoImage {
    @Id
    @Column(name = "photo_id")
    private Long photoID;

    @Column(name = "content_type")
    private String contentType;

    @Column(name = "image_data", columnDefinition = "bytea")
    private byte[] data;

    protected PhotoImage() { }

    public Long getPhotoID() { return photoID; }
    public String getContentType() { return contentType; }
    public byte[] getData() { return data; }
}
