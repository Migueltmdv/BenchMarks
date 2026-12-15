package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import org.springframework.hateoas.server.core.Relation;

/**
 * Metadatos de una foto. La imagen no va aquí: se descarga aparte en /photos/{id}/image.
 * resolution, size y uploader los calcula el servidor al subirla, así que son de solo lectura.
 * Cuando un banco o una valoración referencian una foto basta con su photoID (grupo Reference).
 */
@Schema(description = "Metadatos dunha foto (a imaxe descárgase en /photos/{id}/image)")
@Relation(itemRelation = "photo", collectionRelation = "photos")
public record Photo (
        @NotNull(message = "Indica o photoID dunha foto subida antes con POST /photos", groups = Reference.class)
        @Schema(example = "1")
        Long photoID,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, example = "1920x1080")
        String resolution,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Tamaño en bytes")
        Long size,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Usuario que subiu a foto")
        String uploader
) {
    /** Grupo de validación para cuando la foto solo se referencia por su id. */
    public interface Reference {}

    public static Photo from(gal.usc.etse.es.restdemo.model.entity.Photo photo) {
        if (photo == null) return null;
        return new Photo(
                photo.getPhotoID(),
                photo.getResolution(),
                photo.getSize(),
                photo.getUploader() == null ? null : photo.getUploader().getUserID()
        );
    }
}
