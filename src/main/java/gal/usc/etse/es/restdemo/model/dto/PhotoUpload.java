package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Datos para subir una foto desde el dispositivo del cliente.
 * {@code data} contiene la imagen codificada en Base64 (puede incluir el prefijo data URL).
 * Solo se aceptan JPEG y PNG (se detectan por sus bytes) de hasta 2 MB y 4096 px
 * por lado. resolution, size y contentType se calculan en el servidor a partir de
 * la imagen: los valores del cliente se ignoran.
 */
public record PhotoUpload(
        @Size(max = 20, message = "A resolución admite ata 20 caracteres")
        @Schema(description = "Ignorado: calcúlase a partir da imaxe", example = "1920x1080")
        String resolution,

        @Schema(description = "Ignorado: calcúlase a partir da imaxe")
        Long size,

        @Size(max = 100, message = "O tipo de contido admite ata 100 caracteres")
        @Schema(description = "Ignorado: detéctase polos bytes da imaxe", example = "image/jpeg")
        String contentType,

        @NotBlank(message = "Falta a imaxe (campo data en Base64)")
        @Schema(description = "Imaxe JPEG ou PNG en Base64 ou como data URL")
        String data
) {
}
