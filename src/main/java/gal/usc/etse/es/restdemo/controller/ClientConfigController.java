package gal.usc.etse.es.restdemo.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Configuración pública que necesita el cliente web antes de iniciar sesión.
 * La clave de navegador de Google Maps JavaScript API es pública por diseño (acaba en el
 * HTML/JS), así que no es un secreto: se protege restringiéndola por HTTP referrer y por API
 * en Google Cloud. Sin clave, el cliente usa Leaflet con teselas de OpenStreetMap.
 */
@RestController
@Tag(name = "Cliente", description = "Configuración pública da interface web")
public class ClientConfigController {
    private final String googleMapsApiKey;

    public ClientConfigController(@Value("${benchmarks.google.maps-api-key:}") String googleMapsApiKey) {
        this.googleMapsApiKey = googleMapsApiKey.isBlank() ? null : googleMapsApiKey.strip();
    }

    @Operation(summary = "Configuración do cliente", description = "Público. Clave pública de Google Maps ou null.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Configuración pública"),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "/client-config", produces = MediaType.APPLICATION_JSON_VALUE)
    public ClientConfig config() {
        return new ClientConfig(googleMapsApiKey);
    }

    @Schema(description = "Configuración pública do cliente web")
    public record ClientConfig(@Schema(description = "Clave de navegador de Google Maps (null: Leaflet + OpenStreetMap)", nullable = true) String googleMapsApiKey) { }
}
