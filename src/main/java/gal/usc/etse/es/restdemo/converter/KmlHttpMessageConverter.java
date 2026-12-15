package gal.usc.etse.es.restdemo.converter;

import gal.usc.etse.es.restdemo.model.dto.BenchListMap;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractHttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

/**
 * Escribe el mapa de una lista en KML 2.2 (application/vnd.google-earth.kml+xml) para importarlo
 * en Google My Maps o Google Earth. Spring Boot registra cualquier bean HttpMessageConverter, así
 * que la negociación de contenido lo elige cuando el cliente pide KML; el mismo BenchListMap sale
 * como GeoJSON con el conversor JSON. Se envía como adjunto (Content-Disposition) para que el
 * navegador lo descargue. Solo escribe: KML nunca se acepta como cuerpo de una petición.
 */
@Component
public class KmlHttpMessageConverter extends AbstractHttpMessageConverter<BenchListMap> {
    public KmlHttpMessageConverter() {
        super(StandardCharsets.UTF_8, BenchListMap.KML);
    }

    @Override
    protected boolean supports(Class<?> clazz) {
        return BenchListMap.class.isAssignableFrom(clazz);
    }

    @Override
    protected boolean canRead(MediaType mediaType) {
        return false;
    }

    @Override
    protected BenchListMap readInternal(Class<? extends BenchListMap> clazz, HttpInputMessage inputMessage) {
        throw new HttpMessageNotReadableException("KML só se admite como resposta", inputMessage);
    }

    @Override
    protected void writeInternal(BenchListMap map, HttpOutputMessage outputMessage) throws IOException {
        outputMessage.getHeaders().setContentDisposition(ContentDisposition.attachment()
                .filename("benchmarks-lista-" + map.listId() + ".kml").build());
        Writer out = new OutputStreamWriter(outputMessage.getBody(), StandardCharsets.UTF_8);
        out.write("""
                <?xml version="1.0" encoding="UTF-8"?>
                <kml xmlns="http://www.opengis.net/kml/2.2">
                  <Document>
                """);
        out.write("    <name>" + xml(map.name()) + "</name>\n");
        out.write("    <description>Lista de BenchMarks con " + map.points().size() + " bancos</description>\n");
        for (BenchListMap.Point point : map.points()) {
            String type = point.type() == null || point.type().isBlank() ? "Banco" : point.type();
            int likes = point.likes() == null ? 0 : point.likes();
            out.write("    <Placemark id=\"bench-" + point.benchID() + "\">\n");
            out.write("      <name>" + xml(type + " #" + point.benchID()) + "</name>\n");
            out.write("      <description>" + xml("Gústalle a " + likes + " persoas. " + point.googleMapsUrl())
                    + "</description>\n");
            out.write("      <ExtendedData>\n");
            out.write("        <Data name=\"benchID\"><value>" + point.benchID() + "</value></Data>\n");
            out.write("        <Data name=\"type\"><value>" + xml(type) + "</value></Data>\n");
            out.write("        <Data name=\"likes\"><value>" + likes + "</value></Data>\n");
            out.write("        <Data name=\"googleMapsUrl\"><value>" + xml(point.googleMapsUrl()) + "</value></Data>\n");
            out.write("      </ExtendedData>\n");
            // Como en GeoJSON, KML pone primero la longitud: longitud,latitud[,altitud].
            out.write("      <Point><coordinates>" + point.lon() + "," + point.lat() + ",0</coordinates></Point>\n");
            out.write("    </Placemark>\n");
        }
        out.write("  </Document>\n</kml>\n");
        out.flush();
    }

    // Escapa los caracteres especiales de XML y descarta los de control que XML 1.0 no admite.
    private static String xml(String value) {
        if (value == null) return "";
        StringBuilder escaped = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&apos;");
                default -> { if (c >= 0x20 || c == '\t' || c == '\n' || c == '\r') escaped.append(c); }
            }
        }
        return escaped.toString();
    }
}
