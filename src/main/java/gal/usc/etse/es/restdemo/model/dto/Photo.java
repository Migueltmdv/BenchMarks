package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * DTO con los metadatos de una foto.
 * No incluye la imagen (imageData): el binario se descarga aparte
 * desde /photos/{id}/image.
 */
public record Photo (
        @Schema(example = "1")
        Long photoID,

        @NotBlank(message = "A resolución é obrigatoria")
        @Size(max = 20, message = "A resolución admite ata 20 caracteres")
        @Schema(example = "1920x1080")
        String resolution,

        @NotNull(message = "O tamaño é obrigatorio")
        @PositiveOrZero(message = "O tamaño non pode ser negativo")
        Long size,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Usuario que subiu a foto")
        String uploader
) {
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