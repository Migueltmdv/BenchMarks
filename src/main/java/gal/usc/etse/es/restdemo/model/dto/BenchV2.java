package gal.usc.etse.es.restdemo.model.dto;

import gal.usc.etse.es.restdemo.model.GeoPoint;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;
import org.springframework.hateoas.server.core.Relation;

import java.time.Instant;

/**
 * Representación de un banco en la versión 2.0 de la API (GET /benches/{id} con API-Version: 2.0).
 * El cambio respecto a la 1.0 no es compatible: las coordenadas dejan de ser el texto "lat,lon"
 * (cords) y pasan a ser un objeto location con dos números. Por eso es una versión mayor nueva;
 * la 1.0 sigue disponible, marcada como obsoleta, durante la transición.
 */
@Schema(description = "Banco público (versión 2.0: coordenadas numéricas en location)")
@Relation(itemRelation = "bench", collectionRelation = "benches")
public record BenchV2(
        @Schema(example = "1") Long benchID,
        @Schema(description = "Posición do banco (WGS84)") @Nullable Location location,
        @Schema(example = "Wooden") String type,
        @Schema(description = "Número de likes") Integer likes,
        @Schema(description = "Metadatos da foto do banco") Photo photo,
        @Schema(description = "Usuario que deu de alta o banco", example = "alba.souto") String owner,
        @Schema(description = "Nota media das valoracións (null se aínda non ten)", example = "7.5", nullable = true) Double averageMark,
        @Schema(description = "Número de valoracións", example = "4") Integer reviewCount,
        @Schema(description = "Data e hora de alta") Instant createdAt
) {
    @Schema(description = "Coordenadas xeográficas en graos decimais")
    public record Location(
            @Schema(description = "Latitude (-90 a 90)", example = "42.8805") double latitude,
            @Schema(description = "Lonxitude (-180 a 180)", example = "-8.546") double longitude) { }

    public static BenchV2 from(Bench bench) {
        GeoPoint point = GeoPoint.parse(bench.cords());
        Location location = point == null ? null : new Location(point.latitude(), point.longitude());
        return new BenchV2(bench.benchID(), location, bench.type(), bench.likes(), bench.photo(),
                bench.owner(), bench.averageMark(), bench.reviewCount(), bench.createdAt());
    }
}
