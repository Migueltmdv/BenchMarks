package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de POST /photos. {@code data} lleva la imagen en Base64, con o sin prefijo de data URL.
 * resolution, size y contentType se aceptan por compatibilidad con clientes antiguos, pero se ignoran:
 * PhotoService los calcula a partir de los bytes.
 */
@Schema(description = "Foto para subir: imaxe en Base64 no campo data")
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
) { }
