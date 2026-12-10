package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * DTO de entrada y salida de un banco.
 * Es un record inmutable con los datos que viajan por HTTP, no la entidad JPA.
 * from(entity) convierte la entidad en DTO; la entidad tiene el from(dto) inverso.
 * - cords: "latitud,longitud" con latitud en [-90, 90] y longitud en [-180, 180].
 * - owner, likes y benchID los calcula el servidor (se ignoran al crear o editar).
 * - El grupo Reference se usa cuando el banco solo se referencia por su id
 *   (p. ej. benchOfReview en una valoración).
 */
@Schema(description = "Banco público")
public record Bench (
        @NotNull(message = "Indica o identificador do banco", groups = Reference.class)
        @Schema(example = "1")
        Long benchID,

        @NotBlank(message = "As coordenadas son obrigatorias")
        @Pattern(regexp = CORDS_PATTERN, message = "As coordenadas deben ter o formato latitude,lonxitude (latitude entre -90 e 90, lonxitude entre -180 e 180)")
        @Schema(example = "42.8805,-8.5460")
        String cords,

        @NotBlank(message = "O tipo de banco é obrigatorio")
        @Size(max = 50, message = "O tipo de banco admite ata 50 caracteres")
        @Schema(example = "Wooden")
        String type,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY)
        Integer likes,

        @Schema(description = "Foto xa subida con POST /photos; abonda con enviar o seu photoID")
        Photo photo,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Usuario que deu de alta o banco")
        String owner
) {
    public static final String CORDS_PATTERN = "\\s*[-+]?(?:90(?:\\.0+)?|[1-8]?\\d(?:\\.\\d+)?)\\s*,"
            + "\\s*[-+]?(?:180(?:\\.0+)?|(?:1[0-7]\\d|[1-9]?\\d)(?:\\.\\d+)?)\\s*";

    // Grupo de validación para cuando el banco solo se referencia por su id.
    public interface Reference {}

    public static Bench from(gal.usc.etse.es.restdemo.model.entity.Bench bench) {
        if (bench == null) return null;
        return new Bench(
                bench.getBenchID(),
                bench.getCords(),
                bench.getType(),
                bench.getLikes(),
                Photo.from(bench.getPhoto()),
                bench.getOwner() == null ? null : bench.getOwner().getUserID()
        );
    }
}
