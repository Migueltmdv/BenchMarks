package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.controller.hal.HalModels;
import gal.usc.etse.es.restdemo.controller.hal.ValoracionAssembler;
import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.DuplicateReviewException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.exception.ValoracionNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Valoracion;
import gal.usc.etse.es.restdemo.security.AccessControl;
import gal.usc.etse.es.restdemo.service.ValoracionService;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.MediaTypes;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Set;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Valoraciones (reseñas) de bancos.
 * <ul>
 *   <li>Respuestas HAL: cada valoración enlaza a su banco (bench) y a su autor (author); el
 *       listado va en _embedded.reviews.</li>
 *   <li>Lectura pública (también sin cuenta); crear, editar y borrar requieren JWT.</li>
 *   <li>El autor se toma siempre del JWT y se muestra como un resumen público (sin datos privados).</li>
 *   <li>Una valoración por usuario y banco: la segunda responde 409 con Location de la existente.</li>
 *   <li>GET /{id} devuelve ETag y PATCH admite If-Match (412 si la valoración cambió).</li>
 *   <li>Editar o borrar exige el permiso reviews:update/delete (ADMIN) o ser el autor.</li>
 * </ul>
 */
@NullMarked
@RestController
@RequestMapping("valoraciones")
@Tag(name = "Valoracións", description = "Notas (0-10) e comentarios sobre os bancos")
public class ValoracionController {
    // Lista blanca de 'sort'.
    public static final Set<String> SORTABLE = Set.of("reviewId", "date", "mark");

    private final ValoracionService reviews;
    private final AccessControl access;
    private final ValoracionAssembler assembler;
    private final ETags etags;

    public ValoracionController(ValoracionService reviews, AccessControl access, ValoracionAssembler assembler, ETags etags) {
        this.reviews = reviews;
        this.access = access;
        this.assembler = assembler;
        this.etags = etags;
    }

    @Operation(summary = "Listar valoracións",
            description = "Público. Paxinado en HAL: as valoracións van en _embedded.reviews e a paxinación en page. "
                    + "Filtros opcionais e combinables por banco (benchId) e autor (userId). "
                    + "sort=campo ou -campo con reviewId, date ou mark; por defecto, as máis recentes primeiro.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Páxina de valoracións (HAL)"),
            @ApiResponse(responseCode = "400", description = "Parámetros non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('reviews:read')")
    public ResponseEntity<PagedModel<EntityModel<Valoracion>>> get(
            @Parameter(description = "Só as valoracións deste banco", example = "1")
            @RequestParam(value = "benchId", required = false) @Nullable Long benchId,
            @Parameter(description = "Só as valoracións deste usuario", example = "alba.souto")
            @RequestParam(value = "userId", required = false) @Nullable String userId,
            @Parameter(description = "Número de páxina (desde 0)", example = "0")
            @RequestParam(value = "page", required = false, defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Tamaño da páxina (1-200)", example = "10")
            @RequestParam(value = "size", required = false, defaultValue = "10") @Min(1) @Max(200) int size,
            @Parameter(description = "Ordenación: campo ascendente, -campo descendente", example = "-mark")
            @RequestParam(value = "sort", required = false, defaultValue = "") List<String> sort
    ) {
        Sort order = SortParameters.parse(sort, SORTABLE, Sort.by(Sort.Order.desc("date"), Sort.Order.desc("reviewId")), "reviewId");
        var result = reviews.getValoraciones(benchId, userId, PageRequest.of(page, size, order));
        return ResponseEntity.ok(HalModels.page(result, assembler::toModel, Valoracion.class));
    }

    @Operation(summary = "Obter unha valoración",
            description = "Público. Devolve ETag: con If-None-Match e o mesmo ETag responde 304 sen corpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "A valoración (HAL)",
                    headers = @Header(name = HttpHeaders.ETAG, description = "Versión do estado da valoración")),
            @ApiResponse(responseCode = "304", description = "Non cambiou desde o ETag de If-None-Match (sen corpo)", content = @Content),
            @ApiResponse(responseCode = "404", description = "A valoración non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "{id}", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('reviews:read')")
    public ResponseEntity<EntityModel<Valoracion>> get(
            @Parameter(description = "Identificador da valoración", example = "1") @PathVariable("id") Long id)
            throws ValoracionNotFoundException {
        Valoracion review = reviews.getValoracion(id);
        return etags.ok(review).body(assembler.toModel(review));
    }

    @Operation(summary = "Valorar un banco",
            description = "Corpo mínimo: {\"benchOfReview\": {\"benchID\": 1}, \"mark\": 8, \"note\": \"...\"}. A nota é un enteiro de 0 a 10. "
                    + "A data ponse no servidor. Só se pode valorar cada banco unha vez: se xa o valoraches, 409 con Location da valoración existente.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Valoración creada (HAL)",
                    headers = @Header(name = HttpHeaders.LOCATION, description = "URI da valoración creada", schema = @Schema(type = "string", format = "uri"))),
            @ApiResponse(responseCode = "400", description = "Datos non válidos (errors indica o problema de cada campo)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso reviews:create ou a foto é doutra persoa",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco ou a foto non existen",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Xa valoraches este banco (Location apunta á valoración existente)",
                    headers = @Header(name = HttpHeaders.LOCATION, description = "URI da valoración existente"),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('reviews:create')")
    public ResponseEntity<EntityModel<Valoracion>> add(@RequestBody @Valid Valoracion review, @Parameter(hidden = true) Principal principal)
            throws BenchNotFoundException, PhotoNotFoundException, DuplicateReviewException {
        Valoracion created = reviews.addValoracion(review, principal.getName());
        return ResponseEntity.created(linkTo(HalModels.on(() -> methodOn(ValoracionController.class).get(created.reviewId()))).toUri())
                .eTag(etags.of(created))
                .body(assembler.toModel(created));
    }

    @Operation(summary = "Modificar unha valoración (JSON Patch)",
            description = "Só o autor ou quen ten o permiso reviews:update (ADMIN). Pódense cambiar mark, note e photo/photoID "
                    + "(remove borra o campo); calquera outra ruta (date, reviewer, benchOfReview...) responde 422. "
                    + "Con If-Match (opcional) só se aplica se a valoración non cambiou desde que se leu (se non, 412). "
                    + "A resposta leva o ETag novo.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Valoración modificada (HAL)",
                    headers = @Header(name = HttpHeaders.ETAG, description = "ETag do novo estado")),
            @ApiResponse(responseCode = "400", description = "O resultado non é válido ou o parche está mal formado",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es o autor nin tes reviews:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A valoración ou a foto non existen",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "412", description = "If-Match non coincide: a valoración cambiou (a resposta leva o ETag actual)",
                    headers = @Header(name = HttpHeaders.ETAG, description = "ETag actual da valoración"),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json-patch+json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "422", description = "O parche toca unha ruta non editable ou non se pode aplicar",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PatchMapping(path = "{id}", consumes = "application/json-patch+json", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('reviews:update') or @access.ownsReview(#id, authentication.name)")
    public ResponseEntity<EntityModel<Valoracion>> update(
            @Parameter(description = "Identificador da valoración", example = "1") @PathVariable("id") Long id,
            @RequestBody List<JsonPatchOperation> changes,
            @Parameter(description = "ETag lido antes (opcional). Se non coincide co actual: 412", example = "\"5d41402abc4b2a76b9719d911017c592\"")
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
            @Parameter(hidden = true) Authentication authentication) throws ValoracionNotFoundException, PhotoNotFoundException {
        Valoracion updated = reviews.updateValoracion(id, changes, authentication.getName(), access.can(authentication, "reviews:update"),
                current -> etags.checkIfMatch(ifMatch, etags.of(current)));
        return ResponseEntity.ok().eTag(etags.of(updated)).body(assembler.toModel(updated));
    }

    @Operation(summary = "Borrar unha valoración", description = "Só o autor ou quen ten o permiso reviews:delete (ADMIN).")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Valoración borrada"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es o autor nin tes reviews:delete",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A valoración non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping(path = "{id}")
    @PreAuthorize("hasAuthority('reviews:delete') or @access.ownsReview(#id, authentication.name)")
    public ResponseEntity<Void> delete(
            @Parameter(description = "Identificador da valoración", example = "1") @PathVariable("id") Long id,
            @Parameter(hidden = true) Authentication authentication) throws ValoracionNotFoundException {
        reviews.deleteValoracion(id, authentication.getName(), access.can(authentication, "reviews:delete"));
        return ResponseEntity.noContent().build();
    }
}
