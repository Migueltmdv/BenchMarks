package gal.usc.etse.es.restdemo.model.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.groups.ConvertGroup;
import jakarta.validation.groups.Default;
import org.springframework.hateoas.server.core.Relation;

import java.time.Instant;

/**
 * Banco tal como viaja por HTTP (versión 1.0 de la API); nunca se expone la entidad JPA.
 * - cords: "latitud,longitud" con latitud en [-90, 90] y longitud en [-180, 180] (CORDS_PATTERN).
 * - benchID, likes, owner, averageMark, reviewCount y createdAt los pone el servidor y se ignoran
 *   al crear o editar.
 * - photo es obligatoria, pero basta con el photoID de una foto ya subida con POST /photos.
 * - El grupo de validación Reference se usa cuando el banco solo se referencia por su id
 *   (benchOfReview de una valoración): entonces solo se exige benchID.
 */
@Schema(description = "Banco público (representación da versión 1 da API: coordenadas en cords)")
@Relation(itemRelation = "bench", collectionRelation = "benches")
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

        @NotNull(message = "Engade unha foto para dar de alta o banco")
        @Valid
        @ConvertGroup(from = Default.class, to = Photo.Reference.class)
        @Schema(description = "Foto xa subida con POST /photos; abonda con enviar o seu photoID")
        Photo photo,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Usuario que deu de alta o banco")
        String owner,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, nullable = true, example = "7.5",
                description = "Nota media das valoracións (null se aínda non ten). Calcúlase de forma asíncrona tras cada valoración")
        Double averageMark,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, example = "4", description = "Número de valoracións do banco")
        Integer reviewCount,

        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Data e hora de alta do banco")
        Instant createdAt
) {
    public static final String CORDS_PATTERN = "\\s*[-+]?(?:90(?:\\.0+)?|[1-8]?\\d(?:\\.\\d+)?)\\s*,"
            + "\\s*[-+]?(?:180(?:\\.0+)?|(?:1[0-7]\\d|[1-9]?\\d)(?:\\.\\d+)?)\\s*";

    /** Grupo de validación para cuando el banco solo se referencia por su id. */
    public interface Reference {}

    /** Banco referenciado solo por su id, como el de una valoración nueva. */
    public static Bench reference(Long benchID) {
        return new Bench(benchID, null, null, null, null, null, null, null, null);
    }

    public static Bench from(gal.usc.etse.es.restdemo.model.entity.Bench bench) {
        if (bench == null) return null;
        return new Bench(
                bench.getBenchID(),
                bench.getCords(),
                bench.getType(),
                bench.getLikes(),
                Photo.from(bench.getPhoto()),
                bench.getOwner() == null ? null : bench.getOwner().getUserID(),
                bench.getAverageMark(),
                bench.getReviewCount(),
                bench.getCreatedAt()
        );
    }
}
