package gal.usc.etse.es.restdemo.model.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.groups.ConvertGroup;
import jakarta.validation.groups.Default;
import org.springframework.hateoas.server.core.Relation;

import java.time.LocalDate;

/**
 * Valoración tal como viaja por HTTP. Anida los DTO del autor, el banco y la foto para que el JSON
 * sea autocontenido sin serializar entidades JPA (ni sus ciclos).
 * - El autor es un resumen público ({@link Author}), sin fecha de nacimiento.
 * - reviewId, reviewer y date los pone el servidor y se ignoran en la entrada.
 */
@Schema(description = "Valoración (nota de 0 a 10 e comentario) dun banco")
@Relation(itemRelation = "review", collectionRelation = "reviews")
public record Valoracion (
        @Schema(accessMode = Schema.AccessMode.READ_ONLY)
        Long reviewId,

        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Autor (o usuario autenticado)")
        Author reviewer,

        // Con el grupo Reference solo se valida el benchID; el resto de campos de Bench se ignoran.
        @NotNull(message = "Indica o banco que valoras")
        @Valid
        @ConvertGroup(from = Default.class, to = Bench.Reference.class)
        @Schema(description = "Banco valorado; abonda con {\"benchID\": 1}")
        Bench benchOfReview,

        @Valid
        @ConvertGroup(from = Default.class, to = Photo.Reference.class)
        @Schema(description = "Foto opcional xa subida con POST /photos (abonda co photoID)")
        Photo photo,

        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Data da valoración (a pon o servidor)")
        LocalDate date,

        @NotNull(message = "A nota é obrigatoria")
        @Min(value = 0, message = "A nota debe estar entre 0 e 10")
        @Max(value = 10, message = "A nota debe estar entre 0 e 10")
        @Schema(example = "8")
        Integer mark,

        @Size(max = 2000, message = "O comentario admite ata 2000 caracteres")
        String note
) {
    /** Datos públicos del autor que se muestran junto a la valoración. */
    @Schema(description = "Datos públicos do autor dunha valoración")
    public record Author(String userID, String name, String lastName, String nickname) {
        public static Author from(gal.usc.etse.es.restdemo.model.entity.User user) {
            if (user == null) return null;
            return new Author(user.getUserID(), user.getName(), user.getLastName(), user.getNickname());
        }
    }

    public static Valoracion from(gal.usc.etse.es.restdemo.model.entity.Valoracion valoracion) {
        if (valoracion == null) return null;
        return new Valoracion(
                valoracion.getReviewId(),
                Author.from(valoracion.getReviewer()),
                Bench.from(valoracion.getBenchOfReview()),
                Photo.from(valoracion.getPhoto()),
                valoracion.getDate(),
                valoracion.getMark(),
                valoracion.getNote()
        );
    }
}
