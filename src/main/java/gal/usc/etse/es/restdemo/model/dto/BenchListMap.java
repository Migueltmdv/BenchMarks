package gal.usc.etse.es.restdemo.model.dto;

import com.fasterxml.jackson.annotation.JsonValue;
import gal.usc.etse.es.restdemo.model.GeoPoint;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Mapa de una lista: sus bancos como datos geográficos.
 * La misma representación se sirve en dos formatos según la negociación de contenido:
 * - application/geo+json (RFC 7946): Jackson serializa lo que devuelve {@link #toGeoJson()}.
 * - application/vnd.google-earth.kml+xml: lo escribe KmlHttpMessageConverter a partir de {@link #points()}.
 * Los bancos con coordenadas no válidas no aparecen en el mapa.
 */
@Schema(description = "Mapa dunha lista: en JSON sérvese como GeoJSON FeatureCollection (RFC 7946); tamén en KML")
public record BenchListMap(Long listId, String name, List<Point> points) {
    public static final String GEO_JSON_VALUE = "application/geo+json";
    public static final String KML_VALUE = "application/vnd.google-earth.kml+xml";
    public static final MediaType GEO_JSON = MediaType.parseMediaType(GEO_JSON_VALUE);
    public static final MediaType KML = MediaType.parseMediaType(KML_VALUE);

    /** Un banco situado en el mapa. */
    public record Point(Long benchID, String type, Integer likes, double lat, double lon, String googleMapsUrl) {
        static @Nullable Point from(Bench bench) {
            GeoPoint position = GeoPoint.parse(bench.cords());
            if (position == null) return null;
            return new Point(bench.benchID(), bench.type(), bench.likes(), position.latitude(), position.longitude(),
                    "https://www.google.com/maps/search/?api=1&query=" + GeoPoint.normalize(bench.cords()));
        }
    }

    public static BenchListMap of(Long listId, String name, List<Bench> benches) {
        return new BenchListMap(listId, name, benches.stream().map(Point::from).filter(Objects::nonNull).toList());
    }

    /** FeatureCollection con un Feature de tipo Point por banco. En GeoJSON el orden es [longitud, latitud]. */
    @JsonValue
    public FeatureCollection toGeoJson() {
        return new FeatureCollection("FeatureCollection", name, points.stream().map(point -> new Feature(
                "Feature", point.benchID(),
                new Geometry("Point", List.of(point.lon(), point.lat())),
                Map.of("benchID", point.benchID(),
                        "type", point.type() == null ? "" : point.type(),
                        "likes", point.likes() == null ? 0 : point.likes(),
                        "googleMapsUrl", point.googleMapsUrl()))).toList());
    }

    /** "name" es un miembro ajeno a la especificación (RFC 7946 §6.1) que muchos visores usan como título de la capa. */
    public record FeatureCollection(String type, String name, List<Feature> features) { }
    public record Feature(String type, Long id, Geometry geometry, Map<String, Object> properties) { }
    public record Geometry(String type, List<Double> coordinates) { }
}
