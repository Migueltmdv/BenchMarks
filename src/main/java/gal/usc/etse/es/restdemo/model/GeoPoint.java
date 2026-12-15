package gal.usc.etse.es.restdemo.model;

import org.jspecify.annotations.Nullable;

/**
 * Coordenadas geográficas (WGS84) en grados decimales.
 * <p>
 * Los bancos guardan su posición como texto {@code "lat,lon"} ({@code Bench.cords}), que es lo que
 * expone la versión 1 de la API. Este record es el único sitio que interpreta ese texto, para que el
 * filtro por cercanía, la versión 2, el mapa de las listas, la sombra y MCP lo lean igual.
 */
public record GeoPoint(double latitude, double longitude) {

    /**
     * {@code "42.88, -8.54"} → {@code GeoPoint(42.88, -8.54)}. Devuelve null si el texto no tiene
     * dos números separados por una coma o si se salen de rango: quien llama decide si eso es un error
     * (sombra) o si el banco simplemente no se pinta (mapa).
     */
    public static @Nullable GeoPoint parse(@Nullable String cords) {
        if (cords == null) return null;
        String[] parts = cords.split(",");
        if (parts.length != 2) return null;
        try {
            double latitude = Double.parseDouble(parts[0].strip());
            double longitude = Double.parseDouble(parts[1].strip());
            // Escrito en positivo para que NaN también quede fuera.
            boolean inRange = Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180;
            return inRange ? new GeoPoint(latitude, longitude) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Quita los espacios: {@code "42.88, -8.54"} → {@code "42.88,-8.54"}. Así se guarda en la BD y va en las URL de mapas. */
    public static String normalize(String cords) {
        return cords.replaceAll("\\s+", "");
    }
}
