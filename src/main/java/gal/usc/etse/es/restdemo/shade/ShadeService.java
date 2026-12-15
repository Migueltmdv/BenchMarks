package gal.usc.etse.es.restdemo.shade;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.model.GeoPoint;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.ShadeReport;
import gal.usc.etse.es.restdemo.model.dto.ShadeReport.Hour;
import gal.usc.etse.es.restdemo.model.dto.ShadeReport.Reason;
import gal.usc.etse.es.restdemo.model.dto.ShadeReport.Source;
import gal.usc.etse.es.restdemo.service.BenchService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Predice si un banco estará a la sombra en cada hora de un intervalo, combinando la posición del sol
 * (calculada aquí, {@link SolarPosition}) con la nubosidad prevista por Open-Meteo ({@link WeatherService}).
 * Si no hay predicción, la respuesta se degrada a solo posición del sol (source=ASTRONOMICAL) en lugar
 * de fallar: un dato aproximado es más útil que un 503.
 */
@Service
public class ShadeService {
    /** Por debajo de esta elevación (grados) las sombras de edificios y árboles cercanos cubren el banco. */
    static final double LOW_SUN_ELEVATION = 10.0;
    /** A partir de este porcentaje de nubes no hay sol directo. */
    static final int OVERCAST_CLOUD_COVER = 75;

    private final BenchService benches;
    private final WeatherService weather;
    private final ZoneId zone;

    public ShadeService(BenchService benches, WeatherService weather,
                        @Value("${benchmarks.timezone:Europe/Madrid}") ZoneId zone) {
        this.benches = benches;
        this.weather = weather;
        this.zone = zone;
    }

    public ZoneId zone() {
        return zone;
    }

    public ShadeReport forecast(Long benchID, LocalDate date, int fromHour, int toHour) throws BenchNotFoundException {
        if (fromHour < 0 || toHour > 23 || fromHour > toHour) {
            throw new IllegalArgumentException("Intervalo de horas no válido: " + fromHour + ".." + toHour);
        }
        Bench bench = benches.getBench(benchID);
        GeoPoint position = GeoPoint.parse(bench.cords());
        if (position == null) {
            throw new IllegalStateException("El banco " + benchID + " no tiene coordenadas válidas: " + bench.cords());
        }

        // Coordenadas redondeadas a ~1 km para que bancos cercanos compartan la entrada de la caché.
        WeatherService.CloudCover clouds = weather.cloudCover(
                round(position.latitude()), round(position.longitude()), date, zone);

        List<Hour> hours = new ArrayList<>();
        for (int h = fromHour; h <= toHour; h++) {
            var sun = SolarPosition.at(date.atTime(h, 0).atZone(zone).toInstant(), position.latitude(), position.longitude());
            Integer cloudCover = clouds.available() ? clouds.at(h) : null;
            Reason reason = classify(sun.elevation(), cloudCover);
            hours.add(new Hour(h, round(sun.elevation()), round(sun.azimuth()), cloudCover, reason != Reason.DIRECT_SUN, reason));
        }

        int shaded = (int) hours.stream().filter(Hour::shaded).count();
        return new ShadeReport(benchID, date, zone.getId(),
                clouds.available() ? Source.OPEN_METEO : Source.ASTRONOMICAL,
                describe(clouds.status()),
                shaded, hours.size() - shaded, hours);
    }

    /** Las reglas se aplican en orden: la noche y el sol bajo ganan a la nubosidad. */
    static Reason classify(double sunElevation, Integer cloudCover) {
        if (sunElevation <= 0) return Reason.NIGHT;
        if (sunElevation < LOW_SUN_ELEVATION) return Reason.LOW_SUN;
        if (cloudCover != null && cloudCover >= OVERCAST_CLOUD_COVER) return Reason.OVERCAST;
        return Reason.DIRECT_SUN;
    }

    static String describe(WeatherService.Status status) {
        return switch (status) {
            case OK -> "Posición do sol e nubosidade prevista por Open-Meteo";
            case OUT_OF_RANGE -> "A data está fóra do rango de Open-Meteo (ata " + WeatherService.MAX_DAYS_BEHIND
                    + " días atrás e " + WeatherService.MAX_DAYS_AHEAD + " días vista): só se ten en conta a posición do sol (ceo despexado)";
            case CIRCUIT_OPEN, UNAVAILABLE -> "O servizo meteorolóxico non está dispoñible agora mesmo: só se ten en conta a posición do sol (ceo despexado)";
        };
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
