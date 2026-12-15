package gal.usc.etse.es.restdemo.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Comprueba la interpretación del texto "lat,lon" que comparten el catálogo, los mapas, la sombra y MCP. */
class GeoPointTest {

    @Test
    void parsesCordsWithSpacesAndSign() {
        assertEquals(new GeoPoint(42.8805, -8.546), GeoPoint.parse(" +42.8805 , -8.546 "));
        assertEquals("42.8805,-8.546", GeoPoint.normalize(" 42.8805 , -8.546 "));
    }

    @Test
    void rejectsMalformedOrOutOfRangeCords() {
        assertNull(GeoPoint.parse(null));
        assertNull(GeoPoint.parse("42.8805"));
        assertNull(GeoPoint.parse("norte,sur"));
        assertNull(GeoPoint.parse("91,0"));
        assertNull(GeoPoint.parse("0,181"));
        assertNull(GeoPoint.parse("NaN,0"));
    }
}
