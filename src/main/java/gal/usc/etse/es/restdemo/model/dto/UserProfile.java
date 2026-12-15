package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.hateoas.server.core.Relation;

import java.time.LocalDate;
import java.util.List;

/** Perfil público de un usuario (GET /users/{id}/profile): nunca incluye la fecha de nacimiento. */
@Schema(description = "Perfil público dun usuario")
public record UserProfile(
        @Schema(description = "Datos públicos do usuario") UserSummary user,
        @Schema(description = "Valoracións, das máis recentes ás máis antigas (baleiro con includeReviews=false)") List<Review> reviews,
        @Schema(description = "Listas visibles: as públicas e, no perfil propio, tamén as privadas") List<BenchListView> lists,
        @Schema(description = "Bancos aos que deu like") List<Bench> likes) {
    @Schema(description = "Valoración mostrada no perfil")
    @Relation(itemRelation = "review", collectionRelation = "reviews")
    public record Review(
            @Schema(description = "Banco valorado") Bench bench,
            @Schema(description = "Data da valoración", example = "2026-12-01") LocalDate date,
            @Schema(description = "Nota de 0 a 10", example = "8") Integer mark,
            @Schema(description = "Comentario") String note) {
        public static Review from(gal.usc.etse.es.restdemo.model.entity.Valoracion review) {
            return new Review(Bench.from(review.getBenchOfReview()), review.getDate(), review.getMark(), review.getNote());
        }
    }
}
