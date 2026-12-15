package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.ShadeReport;
import gal.usc.etse.es.restdemo.shade.ShadeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/**
 * Predicción de sombra de un banco por horas (GET /benches/{id}/shade).
 * Está en su propio controlador para no mezclar con el CRUD de BenchController una
 * funcionalidad que depende de un servicio externo (Open-Meteo); la resiliencia ante sus
 * fallos (reintentos, límite de concurrencia, circuit breaker, respuesta degradada) está en shade/*.
 */
@NullMarked
@RestController
@RequestMapping("benches")
@Tag(name = "Sombra", description = "Predición de sombra dun banco por horas (posición solar + Open-Meteo)")
public class BenchShadeController {
    private static final int DEFAULT_FROM = 8;
    private static final int DEFAULT_TO = 20;

    private final ShadeService shade;

    public BenchShadeController(ShadeService shade) {
        this.shade = shade;
    }

    @GetMapping(path = "{id}/shade", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('benches:read')")
    @Operation(summary = "Predición de sombra por horas",
            description = """
                    Público (tamén sen conta). Indica para cada hora do intervalo [from, to] se o banco estará á sombra e por que: é de noite (NIGHT),
                    o sol está moi baixo e tapano edificios e árbores (LOW_SUN), o ceo está cuberto (OVERCAST) ou dálle o sol (DIRECT_SUN).
                    Combina a posición solar calculada polo servidor coa nubosidade prevista polo servizo externo Open-Meteo.
                    Se Open-Meteo non está dispoñible ou a data está fóra do seu rango, a resposta indica source=ASTRONOMICAL
                    (só posición solar) e o motivo en sourceDetail.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Predición calculada"),
            @ApiResponse(responseCode = "400", description = "Data ou horas non válidas (from > to, fóra de 0-23...)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "503", description = "Demasiadas consultas meteorolóxicas simultáneas (cabeceira Retry-After)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    public ResponseEntity<ShadeReport> shade(
            @Parameter(description = "Identificador do banco", example = "1") @PathVariable("id") Long id,
            @Parameter(description = "Día (por defecto, hoxe en Europe/Madrid)", example = "2026-12-15")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @Nullable LocalDate date,
            @Parameter(description = "Hora local inicial (0-23, por defecto 8)", example = "10")
            @RequestParam(required = false) @Min(value = 0, message = "A hora debe estar entre 0 e 23")
            @Max(value = 23, message = "A hora debe estar entre 0 e 23") @Nullable Integer from,
            @Parameter(description = "Hora local final (0-23, por defecto 20)", example = "18")
            @RequestParam(required = false) @Min(value = 0, message = "A hora debe estar entre 0 e 23")
            @Max(value = 23, message = "A hora debe estar entre 0 e 23") @Nullable Integer to
    ) throws BenchNotFoundException {
        int fromHour = from == null ? DEFAULT_FROM : from;
        int toHour = to == null ? DEFAULT_TO : to;
        // Validación entre dos parámetros: Bean Validation no la expresa en la firma, así que se
        // responde a mano con el mismo formato que el resto de errores de validación.
        if (fromHour > toHour) {
            String message = "A hora inicial (from) non pode ser posterior á hora final (to)";
            ProblemDetail problem = ProblemDetails.of(HttpStatus.BAD_REQUEST, "validation", message);
            problem.setProperty("errors", Map.of("from", message));
            throw new ErrorResponseException(HttpStatus.BAD_REQUEST, problem, null);
        }
        LocalDate day = date == null ? LocalDate.now(shade.zone()) : date;
        return ResponseEntity.ok(shade.forecast(id, day, fromHour, toHour));
    }
}
