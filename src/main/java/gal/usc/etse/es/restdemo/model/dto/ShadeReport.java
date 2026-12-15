package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Predición de sombra dun banco hora a hora")
public record ShadeReport(
        @Schema(example = "1") Long benchID,
        @Schema(example = "2026-12-15") LocalDate date,
        @Schema(example = "Europe/Madrid") String timezone,
        @Schema(description = "Orixe dos datos: OPEN_METEO (posición solar + nubosidade prevista) "
                + "ou ASTRONOMICAL (só posición solar, supoñendo ceo despexado)")
        Source source,
        @Schema(description = "Explicación da fonte usada (por que non hai datos meteorolóxicos, se é o caso)")
        String sourceDetail,
        @Schema(example = "5") int shadedHours,
        @Schema(example = "8") int sunnyHours,
        List<Hour> hours
) {
    public enum Source { OPEN_METEO, ASTRONOMICAL }

    /** Por que o banco está (ou non) á sombra nunha hora. */
    public enum Reason { NIGHT, LOW_SUN, OVERCAST, DIRECT_SUN }

    @Schema(description = "Estado do banco nunha hora concreta (hora local)")
    public record Hour(
            @Schema(example = "16") int hour,
            @Schema(description = "Elevación do sol en graos (negativa = de noite)", example = "24.5") double sunElevation,
            @Schema(description = "Acimut do sol en graos dende o norte", example = "215.3") double sunAzimuth,
            @Schema(description = "Porcentaxe de ceo cuberto (null se non hai predición)", example = "40") Integer cloudCover,
            boolean shaded,
            Reason reason
    ) {}
}
