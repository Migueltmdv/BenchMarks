package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.event.LiveEventBroadcaster;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Segunda capa de acceso, además de REST: un stream SSE (text/event-stream) con la
 * actividad en tiempo real. Delega en LiveEventBroadcaster, que escucha los eventos de
 * dominio tras el commit; los servicios no saben nada de SSE.
 * Es una petición HTTP normal, así que pasa por la misma cadena de seguridad (JWT en
 * 'Authorization: Bearer'). Como EventSource no permite cabeceras, la web usa fetch().
 */
@RestController
@RequestMapping("events")
@Tag(name = "Eventos", description = "Actividade en tempo real (Server-Sent Events)")
public class EventStreamController {
    private final LiveEventBroadcaster broadcaster;

    public EventStreamController(LiveEventBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
    }

    @Operation(summary = "Subscribirse á actividade en tempo real (SSE)",
            description = "Stream text/event-stream. Eventos: conectado, banco-creado, valoracion-creada, "
                    + "valoracion-modificada, valoracion-borrada, like e media-actualizada (data en JSON). "
                    + "Cada 25 s envíase un comentario ': ping'. Require 'Authorization: Bearer'; "
                    + "proba con: curl -N -H 'Authorization: Bearer ...' http://localhost:18080/events")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Stream de eventos (text/event-stream)",
                    content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE, schema = @Schema(type = "string"))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "O usuario non ten rol USER nin ADMIN",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "406", description = "Accept non admite text/event-stream",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<SseEmitter> subscribe(@Parameter(hidden = true) Authentication authentication) {
        // X-Accel-Buffering: no evita que un proxy inverso (nginx) retenga los eventos en su búfer.
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Accel-Buffering", "no")
                .body(broadcaster.subscribe(authentication.getName()));
    }
}
