package gal.usc.etse.es.restdemo.shade;

import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.ShadeReport;
import gal.usc.etse.es.restdemo.model.dto.ShadeReport.Reason;
import gal.usc.etse.es.restdemo.service.BenchService;
import gal.usc.etse.es.restdemo.shade.WeatherService.CloudCover;
import gal.usc.etse.es.restdemo.shade.WeatherService.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Comprueba la lógica de {@link ShadeService} sin Spring: la clasificación de cada hora, el uso de
 * la nubosidad con coordenadas redondeadas y el respaldo astronómico cuando no hay predicción.
 */
class ShadeServiceTest {
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalDate SUMMER = LocalDate.of(2026, 6, 21);

    private final BenchService benches = mock(BenchService.class);
    private final WeatherService weather = mock(WeatherService.class);
    private final ShadeService service = new ShadeService(benches, weather, MADRID);

    @BeforeEach
    void santiagoBench() throws Exception {
        // Se simula Bench para no depender de sus campos: el servicio solo usa las coordenadas.
        Bench bench = mock(Bench.class);
        when(bench.cords()).thenReturn("42.88053, -8.54562");
        when(benches.getBench(1L)).thenReturn(bench);
    }

    @Test
    void classifyAppliesRulesInOrder() {
        assertEquals(Reason.NIGHT, ShadeService.classify(-3, 0));
        assertEquals(Reason.NIGHT, ShadeService.classify(-3, 100));
        assertEquals(Reason.LOW_SUN, ShadeService.classify(5, 0));
        assertEquals(Reason.OVERCAST, ShadeService.classify(50, 90));
        assertEquals(Reason.OVERCAST, ShadeService.classify(50, ShadeService.OVERCAST_CLOUD_COVER));
        assertEquals(Reason.DIRECT_SUN, ShadeService.classify(50, 20));
        assertEquals(Reason.DIRECT_SUN, ShadeService.classify(50, null));
    }

    @Test
    void usesCloudCoverFromWeatherServiceWithRoundedCoordinates() throws Exception {
        when(weather.cloudCover(42.88, -8.55, SUMMER, MADRID))
                .thenReturn(new CloudCover(Status.OK, Map.of(13, 10, 14, 95)));

        ShadeReport report = service.forecast(1L, SUMMER, 13, 14);

        assertEquals(ShadeReport.Source.OPEN_METEO, report.source());
        assertEquals(Reason.DIRECT_SUN, report.hours().get(0).reason());
        assertEquals(10, report.hours().get(0).cloudCover());
        assertEquals(Reason.OVERCAST, report.hours().get(1).reason());
        assertTrue(report.hours().get(1).shaded());
        assertEquals(1, report.sunnyHours());
        assertEquals(1, report.shadedHours());
        assertEquals("Europe/Madrid", report.timezone());
    }

    @Test
    void fallsBackToAstronomicalWhenWeatherIsUnavailable() throws Exception {
        when(weather.cloudCover(anyDouble(), anyDouble(), any(), any())).thenReturn(CloudCover.unavailable(Status.UNAVAILABLE));

        ShadeReport report = service.forecast(1L, SUMMER, 0, 23);

        assertEquals(ShadeReport.Source.ASTRONOMICAL, report.source());
        assertTrue(report.sourceDetail().contains("non está dispoñible"));
        assertEquals(24, report.hours().size());
        assertTrue(report.hours().stream().allMatch(h -> h.cloudCover() == null));
        assertEquals(Reason.NIGHT, report.hours().get(0).reason());
        assertEquals(Reason.DIRECT_SUN, report.hours().get(14).reason());
        assertEquals(24, report.shadedHours() + report.sunnyHours());
    }

    @Test
    void outOfRangeDateExplainsTheFallback() throws Exception {
        when(weather.cloudCover(anyDouble(), anyDouble(), any(), any())).thenReturn(CloudCover.unavailable(Status.OUT_OF_RANGE));

        ShadeReport report = service.forecast(1L, SUMMER, 8, 20);

        assertEquals(ShadeReport.Source.ASTRONOMICAL, report.source());
        assertTrue(report.sourceDetail().contains("fóra do rango"));
        assertEquals(13, report.hours().size());
    }

    @Test
    void rejectsInvalidInterval() {
        assertThrows(IllegalArgumentException.class, () -> service.forecast(1L, SUMMER, 18, 10));
        assertThrows(IllegalArgumentException.class, () -> service.forecast(1L, SUMMER, -1, 10));
        assertThrows(IllegalArgumentException.class, () -> service.forecast(1L, SUMMER, 10, 24));
        verifyNoInteractions(weather);
    }
}
