package gal.usc.etse.es.restdemo.model.dto;

import gal.usc.etse.es.restdemo.model.GeoPoint;
import org.jspecify.annotations.Nullable;

/**
 * Filtros opcionales del listado de bancos. Se combinan con AND en BenchSpecifications:
 * - type: el tipo contiene el texto (sin distinguir mayúsculas).
 * - q: búsqueda libre en el tipo o en las coordenadas.
 * - near + radiusKm: bancos a menos de radiusKm km del punto.
 * - likedBy: solo los bancos a los que ese usuario dio «me gusta».
 * Un filtro vacío permite cachear la página (BenchService.getBenches).
 */
public record BenchFilter(@Nullable String type, @Nullable String q, @Nullable Point near, double radiusKm,
                          @Nullable String likedBy) {

    /** Centro de la búsqueda por cercanía. */
    public record Point(double lat, double lon) {
        /** El controlador ya validó el formato con Bench.CORDS_PATTERN, así que aquí no se espera un error. */
        public static Point parse(String cords) {
            GeoPoint point = GeoPoint.parse(cords);
            if (point == null) throw new IllegalArgumentException("Coordenadas no válidas: " + cords);
            return new Point(point.latitude(), point.longitude());
        }
    }

    public BenchFilter {
        type = type == null || type.isBlank() ? null : type.strip();
        q = q == null || q.isBlank() ? null : q.strip();
    }

    public boolean isEmpty() {
        return type == null && q == null && near == null && likedBy == null;
    }
}
