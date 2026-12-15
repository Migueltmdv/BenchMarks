package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * Metadatos de una foto (tabla 'photos').
 * Los bytes están en la columna image_data de la misma tabla, pero se mapean aparte en PhotoImage:
 * así cargar un banco, una valoración o un listado nunca trae la imagen.
 */
@Entity
@Table(name = "photos")
public class Photo {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "photo_id")
    private Long photoID;

    @Column
    @NotBlank
    private String resolution;

    @Column
    @NotNull
    private Long size;

    @Column(name = "content_type")
    private String contentType;

    // Quien subió la foto: solo él (o un ADMIN) puede borrarla o usarla en un banco o una valoración.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploader_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private User uploader;

    protected Photo() {}

    /** Foto recién subida: los metadatos se calculan de los bytes (PhotoService). */
    public Photo(String resolution, long size, String contentType, User uploader) {
        this.resolution = resolution;
        this.size = size;
        this.contentType = contentType;
        this.uploader = uploader;
    }

    public Long getPhotoID() { return photoID; }
    public String getResolution() { return resolution; }
    public Long getSize() { return size; }
    public String getContentType() { return contentType; }
    public User getUploader() { return uploader; }
}
