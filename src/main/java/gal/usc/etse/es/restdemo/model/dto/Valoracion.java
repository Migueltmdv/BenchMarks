package gal.usc.etse.es.restdemo.model.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import jakarta.validation.groups.ConvertGroup;
import jakarta.validation.groups.Default;

import java.time.LocalDate;

/**
 * DTO de valoración.
 * Anida los DTO de usuario, banco y foto para que el JSON sea autocontenido
 * sin serializar entidades JPA ni provocar ciclos.
 */
public record Valoracion (
        @Schema(accessMode = Schema.AccessMode.READ_ONLY)
        Long reviewId,

        @JsonIgnoreProperties({"password", "roles"})
        @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "Autor (o usuario autenticado)")
        User reviewer,

        // Solo se exige el id del banco: el resto de campos de Bench no se validan aquí.
        @NotNull(message = "Indica o banco que valoras")
        @Valid
        @ConvertGroup(from = Default.class, to = Bench.Reference.class)
        @Schema(description = "Banco valorado; abonda con {\"benchID\": 1}")
        Bench benchOfReview,

        @Schema(description = "Foto opcional xa subida con POST /photos (abonda co photoID)")
        Photo photo,

        @PastOrPresent(message = "A data non pode ser futura")
        LocalDate date,

        @NotNull(message = "A nota é obrigatoria")
        @Min(value = 0, message = "A nota debe estar entre 0 e 10")
        @Max(value = 10, message = "A nota debe estar entre 0 e 10")
        @Schema(example = "8")
        Integer mark,

        @Size(max = 2000, message = "O comentario admite ata 2000 caracteres")
        String note
) {
    public static Valoracion from(gal.usc.etse.es.restdemo.model.entity.Valoracion valoracion) {
        if (valoracion == null) return null;
        return new Valoracion(
                valoracion.getReviewId(),
                User.from(valoracion.getReviewer()),
                Bench.from(valoracion.getBenchOfReview()),
                Photo.from(valoracion.getPhoto()),
                valoracion.getDate(),
                valoracion.getMark(),
                valoracion.getNote()
        );
    }
}
