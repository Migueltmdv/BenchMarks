package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.annotation.OptionalAuthentication;
import gal.usc.etse.es.restdemo.controller.hal.BenchAssembler;
import gal.usc.etse.es.restdemo.controller.hal.HalModels;
import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.BenchCursorPage;
import gal.usc.etse.es.restdemo.model.dto.BenchFilter;
import gal.usc.etse.es.restdemo.model.dto.BenchV2;
import gal.usc.etse.es.restdemo.security.AccessControl;
import gal.usc.etse.es.restdemo.service.BenchService;
import gal.usc.etse.es.restdemo.service.UserService;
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
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.hateoas.CollectionModel;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.IanaLinkRelations;
import org.springframework.hateoas.Link;
import org.springframework.hateoas.MediaTypes;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Set;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Bancos: CRUD, «me gusta» y favoritos.
 * <ul>
 *   <li>Respuestas HAL (application/hal+json, también servidas como application/json): cada banco
 *       lleva sus enlaces (BenchAssembler) y los listados van en _embedded.benches.</li>
 *   <li>Lectura pública: un visitante sin cuenta puede listar y consultar bancos (ver SecurityConfiguration).</li>
 *   <li>Dos paginaciones: por páginas, con filtros combinables y ordenación por una lista blanca de
 *       campos, y por cursor, estable aunque se inserten bancos mientras se recorre.</li>
 *   <li>GET /benches/{id} tiene dos versiones (1.0 obsoleta con cords como texto, 2.0 con location
 *       numérica) y ETag; PATCH y DELETE admiten If-Match (concurrencia optimista).</li>
 *   <li>Likes y favoritos usan siempre el usuario del JWT, nunca uno recibido en la petición.</li>
 *   <li>Editar o borrar exige el permiso benches:update/delete (ADMIN) o ser el propietario.</li>
 * </ul>
 */
@NullMarked
@RestController
@RequestMapping("benches")
@Tag(name = "Bancos", description = "Alta, consulta, edición e borrado de bancos; likes e favoritos")
public class BenchController {
    // Lista blanca de 'sort' ("reviews" = número de valoraciones).
    public static final Set<String> SORTABLE = Set.of("benchID", "type", "cords", "likes", "createdAt", "reviews", "averageMark");

    private final BenchService benches;
    private final UserService userService;
    private final AccessControl access;
    private final BenchAssembler assembler;
    private final ETags etags;

    public BenchController(BenchService benches, UserService userService, AccessControl access, BenchAssembler assembler,
                           ETags etags) {
        this.benches = benches;
        this.userService = userService;
        this.access = access;
        this.assembler = assembler;
        this.etags = etags;
    }

    @Operation(summary = "Listar bancos",
            description = "Público (sen conta tamén). Paxinado en HAL: os bancos van en _embedded.benches, a paxinación en page "
                    + "e os enlaces first/prev/next/last en _links. Filtros opcionais e combinables: type (o tipo contén o texto), "
                    + "q (texto no tipo ou nas coordenadas), near=lat,lon con radius en km (por defecto 1) e liked=true "
                    + "(só os bancos cos que deches like: require JWT). sort=campo ascendente, sort=-campo descendente; campos: "
                    + "benchID, type, cords, likes, createdAt, reviews (número de valoracións) e averageMark. Por defecto ordena por benchID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Páxina de bancos (HAL)"),
            @ApiResponse(responseCode = "400", description = "Parámetros non válidos (sort, near, radius, page, size)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "liked=true sen sesión ou cun JWT non válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "406", description = "O formato pedido en Accept non está dispoñible",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @OptionalAuthentication
    @GetMapping(produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('benches:read')")
    public ResponseEntity<PagedModel<EntityModel<Bench>>> get(
            @Parameter(description = "Texto que debe conter o tipo de banco", example = "madeira")
            @RequestParam(value = "type", required = false) @Nullable String type,
            @Parameter(description = "Busca libre no tipo ou nas coordenadas", example = "granito")
            @RequestParam(value = "q", required = false) @Nullable String q,
            @Parameter(description = "Centro da busca por proximidade (latitude,lonxitude)", example = "42.88,-8.54")
            @RequestParam(value = "near", required = false)
            @Pattern(regexp = Bench.CORDS_PATTERN, message = "near debe ter o formato latitude,lonxitude") @Nullable String near,
            @Parameter(description = "Radio da busca por proximidade en km (0-500]", example = "2")
            @RequestParam(value = "radius", required = false, defaultValue = "1")
            @Positive(message = "O radio debe ser maior que 0") @Max(value = 500, message = "O radio máximo é 500 km") double radius,
            @Parameter(description = "Só os bancos cos que a conta activa deu like (require JWT)", example = "false")
            @RequestParam(value = "liked", required = false, defaultValue = "false") boolean liked,
            @Parameter(description = "Número de páxina (desde 0)", example = "0")
            @RequestParam(value = "page", required = false, defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Tamaño da páxina (1-200)", example = "10")
            @RequestParam(value = "size", required = false, defaultValue = "10") @Min(1) @Max(200) int size,
            @Parameter(description = "Ordenación: campo ascendente, -campo descendente (pódense encadear)", example = "-likes,benchID")
            @RequestParam(value = "sort", required = false, defaultValue = "") List<String> sort,
            @Parameter(hidden = true) @Nullable Principal principal
    ) {
        if (liked && principal == null) {
            // Un visitante no tiene likes. ErrorController convierte la excepción en 401 para el anónimo.
            throw new AccessDeniedException("liked=true require sesión");
        }
        BenchFilter filter = new BenchFilter(type, q, near == null ? null : BenchFilter.Point.parse(near), radius,
                liked ? principal.getName() : null);
        Sort order = SortParameters.parse(sort, SORTABLE, Sort.by("benchID"), "benchID");
        var result = benches.getBenches(filter, PageRequest.of(page, size, order));
        return ResponseEntity.ok(HalModels.page(result, assembler::toModel, Bench.class));
    }

    @Operation(summary = "Listar bancos por cursor",
            description = "Público. Paxinación por cursor (benchID do último banco recibido), por benchID ascendente. "
                    + "Os bancos van en _embedded.benches; se quedan máis, _links.next apunta ao seguinte bloque (?cursor=...). "
                    + "Sen enlace next chegouse ao final.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bloque de bancos (HAL) co enlace next se quedan máis"),
            @ApiResponse(responseCode = "400", description = "cursor ou limit non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "cursor", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('benches:read')")
    public ResponseEntity<CollectionModel<EntityModel<Bench>>> getWithCursor(
            @Parameter(description = "benchID do último banco recibido (sen el, empeza polo principio)", example = "42")
            @RequestParam(value = "cursor", required = false) @Nullable Long cursor,
            @Parameter(description = "Número máximo de bancos (1-100)", example = "20")
            @RequestParam(value = "limit", defaultValue = "20") @Min(1) @Max(100) int limit
    ) {
        BenchCursorPage result = benches.getBenchesAfter(cursor, limit);
        var model = HalModels.collection(result.data().stream().map(assembler::toModel).toList(), Bench.class);
        if (result.nextCursor() != null) {
            model.add(Link.of(HalModels.currentRequestWith("cursor", result.nextCursor()), IanaLinkRelations.NEXT));
        }
        return ResponseEntity.ok(model);
    }

    @Operation(summary = "Bancos favoritos do usuario autenticado", description = "Lista (array JSON) dos favoritos da conta activa.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Favoritos da conta activa"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso favorites:read",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping(path = "favorites", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('favorites:read')")
    public ResponseEntity<Set<Bench>> getFavorites(@Parameter(hidden = true) Principal principal) {
        return ResponseEntity.ok(userService.getFavoriteBenches(principal.getName()));
    }

    // PUT y no POST: marcar dos veces el mismo favorito deja el mismo estado (idempotente).
    @Operation(summary = "Engadir un banco aos favoritos", description = "Idempotente. Responde 204 sen corpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "O banco está nos favoritos"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso favorites:create",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PutMapping(path = "{id}/favorite")
    @PreAuthorize("hasAuthority('favorites:create')")
    public ResponseEntity<Void> addFavorite(
            @Parameter(description = "Identificador do banco", example = "1") @PathVariable("id") Long id,
            @Parameter(hidden = true) Principal principal) throws BenchNotFoundException {
        userService.addFavoriteBench(principal.getName(), id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Quitar un banco dos favoritos", description = "Idempotente. Responde 204 sen corpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "O banco xa non está nos favoritos"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso favorites:delete",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping(path = "{id}/favorite")
    @PreAuthorize("hasAuthority('favorites:delete')")
    public ResponseEntity<Void> removeFavorite(
            @Parameter(description = "Identificador do banco", example = "1") @PathVariable("id") Long id,
            @Parameter(hidden = true) Principal principal) throws BenchNotFoundException {
        userService.removeFavoriteBench(principal.getName(), id);
        return ResponseEntity.noContent().build();
    }

    // Versión "1.0+": la 1.0 y cualquier posterior sin método propio. Está obsoleta y
    // APIConfiguration añade Deprecation, Sunset y Link (RFC 9745 / 8594). springdoc junta en una
    // sola operación los métodos de la misma ruta con distinta versión, así que esta documenta las
    // dos (la 2.0 está oculta en OpenAPI).
    @Operation(operationId = "getBench", summary = "Obter un banco (versións 1.0 e 2.0)",
            description = "Público. Elíxese a versión coa cabeceira API-Version (ou ?version=, ou Accept: application/json;v=). "
                    + "1.0 (por defecto, obsoleta): coordenadas como texto en cords (\"lat,lon\"); a resposta leva Deprecation, "
                    + "Sunset e Link (rel=\"sunset\") coa guía de migración. 2.0: as coordenadas van en location como números "
                    + "(latitude, longitude). As dúas levan os mesmos enlaces e ETag: con If-None-Match e o mesmo ETag responde 304 sen corpo.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "O banco (HAL) na versión pedida, co seu ETag",
                    headers = {
                            @Header(name = HttpHeaders.ETAG, description = "Versión do estado do banco (para If-None-Match e If-Match)"),
                            @Header(name = "Deprecation", description = "Só na 1.0: data desde a que está obsoleta (RFC 9745)"),
                            @Header(name = "Sunset", description = "Só na 1.0: data na que se retirará (RFC 8594)"),
                            @Header(name = HttpHeaders.LINK, description = "Só na 1.0: guía de migración (rel=\"sunset\")")
                    },
                    content = {
                            @Content(mediaType = MediaTypes.HAL_JSON_VALUE, schema = @Schema(oneOf = {Bench.class, BenchV2.class})),
                            @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(oneOf = {Bench.class, BenchV2.class}))
                    }),
            @ApiResponse(responseCode = "304", description = "Non cambiou desde o ETag de If-None-Match (sen corpo)", content = @Content),
            @ApiResponse(responseCode = "400", description = "Identificador non válido ou versión da API que non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "406", description = "O formato pedido en Accept non está dispoñible",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "{id}", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE}, version = "1.0+")
    @PreAuthorize("hasAuthority('benches:read')")
    public ResponseEntity<EntityModel<Bench>> get(
            @Parameter(description = "Identificador do banco", example = "1") @PathVariable("id") Long id) throws BenchNotFoundException {
        Bench bench = benches.getBench(id);
        return etags.ok(bench).body(assembler.toModel(bench));
    }

    // Versión 2.0: cambio incompatible (location numérica en lugar de cords), por eso es una versión mayor.
    @Operation(hidden = true)
    @GetMapping(path = "{id}", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE}, version = "2.0")
    @PreAuthorize("hasAuthority('benches:read')")
    public ResponseEntity<EntityModel<BenchV2>> getV2(@PathVariable("id") Long id) throws BenchNotFoundException {
        BenchV2 bench = BenchV2.from(benches.getBench(id));
        return etags.ok(bench).body(assembler.toModel(bench));
    }

    @Operation(summary = "Dar de alta un banco",
            description = "cords con formato \"latitude,lonxitude\". É obrigatorio enviar photo.photoID dunha foto subida antes con POST /photos. "
                    + "Só quen pode editar calquera banco (permiso benches:update, ADMIN) pode usar unha foto subida por outra persoa. "
                    + "O usuario autenticado queda como propietario. Responde 201 coa URI do banco en Location.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Banco creado (HAL)",
                    headers = @Header(name = HttpHeaders.LOCATION, description = "URI do banco creado", schema = @Schema(type = "string", format = "uri"))),
            @ApiResponse(responseCode = "400", description = "Datos non válidos (errors indica o problema de cada campo)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso benches:create ou a foto é doutra persoa",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A foto indicada non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('benches:create')")
    public ResponseEntity<EntityModel<Bench>> add(@RequestBody @Valid Bench bench, @Parameter(hidden = true) Authentication authentication)
            throws PhotoNotFoundException {
        Bench created = benches.addBench(bench, authentication.getName(), access.can(authentication, "benches:update"));
        return ResponseEntity.created(linkTo(HalModels.on(() -> methodOn(BenchController.class).get(created.benchID()))).toUri())
                .eTag(etags.of(created))
                .body(assembler.toModel(created));
    }

    // JSON Patch (RFC 6902): [{"op": "replace", "path": "/type", "value": "Metal"}].
    // El If-Match se comprueba dentro de la transacción del servicio, con la fila ya bloqueada: así
    // dos clientes con el mismo ETag no pueden pisarse. Vale el ETag de la v1 o de la v2.
    @Operation(summary = "Modificar un banco (JSON Patch)",
            description = "Só o propietario ou quen ten o permiso benches:update (ADMIN). Pódense cambiar type, cords e photo/photoID; "
                    + "calquera outra ruta (benchID, likes, owner, createdAt, photo/resolution...) responde 422. "
                    + "Control de concurrencia optimista: se se envía If-Match co ETag lido en GET e o banco cambiou desde entón, "
                    + "responde 412 e non modifica nada. If-Match é opcional. A resposta leva o ETag novo.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Banco modificado (HAL)",
                    headers = @Header(name = HttpHeaders.ETAG, description = "ETag do novo estado")),
            @ApiResponse(responseCode = "400", description = "O resultado non é válido ou o parche está mal formado",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es o propietario nin tes benches:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco ou a foto non existen",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "412", description = "If-Match non coincide: o banco cambiou (a resposta leva o ETag actual)",
                    headers = @Header(name = HttpHeaders.ETAG, description = "ETag actual do banco"),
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
    @PreAuthorize("hasAuthority('benches:update') or @access.ownsBench(#id, authentication.name)")
    public ResponseEntity<EntityModel<Bench>> update(
            @Parameter(description = "Identificador do banco", example = "1") @PathVariable("id") Long id,
            @RequestBody List<JsonPatchOperation> changes,
            @Parameter(description = "ETag lido antes (opcional). Se non coincide co actual: 412", example = "\"5d41402abc4b2a76b9719d911017c592\"")
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
            @Parameter(hidden = true) Authentication authentication) throws BenchNotFoundException, PhotoNotFoundException {
        Bench updated = benches.updateBench(id, changes, authentication.getName(), access.can(authentication, "benches:update"),
                current -> etags.checkIfMatch(ifMatch, etags.of(current), etags.of(BenchV2.from(current))));
        return ResponseEntity.ok().eTag(etags.of(updated)).body(assembler.toModel(updated));
    }

    // PUT y no POST: repetir el like deja el mismo estado (idempotente).
    @Operation(summary = "Dar like a un banco", description = "Idempotente: repetir o like non suma máis. Devolve o banco (HAL) co contador actualizado.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Banco co contador de likes actualizado"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso likes:create",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PutMapping(path = "{id}/like", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('likes:create')")
    public ResponseEntity<EntityModel<Bench>> like(
            @Parameter(description = "Identificador do banco", example = "1") @PathVariable("id") Long id,
            @Parameter(hidden = true) Principal principal) throws BenchNotFoundException {
        return ResponseEntity.ok(assembler.toModel(benches.likeBench(id, principal.getName())));
    }

    @Operation(summary = "Quitar o like dun banco", description = "Idempotente. Devolve o banco (HAL) co contador actualizado.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Banco co contador de likes actualizado"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso likes:delete",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping(path = "{id}/like", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('likes:delete')")
    public ResponseEntity<EntityModel<Bench>> unlike(
            @Parameter(description = "Identificador do banco", example = "1") @PathVariable("id") Long id,
            @Parameter(hidden = true) Principal principal) throws BenchNotFoundException {
        return ResponseEntity.ok(assembler.toModel(benches.unlikeBench(id, principal.getName())));
    }

    @Operation(summary = "Identificadores dos bancos aos que o usuario deu like", description = "Array JSON de benchID da conta activa.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "benchID cos likes da conta activa"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso likes:read",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping(path = "liked", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('likes:read')")
    public List<Long> liked(@Parameter(hidden = true) Principal principal) {
        return benches.getLikedBenchIds(principal.getName());
    }

    @Operation(summary = "Borrar un banco", description = "Só o propietario ou quen ten o permiso benches:delete (ADMIN). "
            + "Borra tamén as súas valoracións, likes e favoritos; a foto consérvase en /photos. "
            + "Con If-Match (opcional) só se borra se o banco non cambiou desde que se leu (se non, 412).")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Banco borrado"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es o propietario nin tes benches:delete",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "412", description = "If-Match non coincide: o banco cambiou",
                    headers = @Header(name = HttpHeaders.ETAG, description = "ETag actual do banco"),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping(path = "{id}")
    @PreAuthorize("hasAuthority('benches:delete') or @access.ownsBench(#id, authentication.name)")
    public ResponseEntity<Void> delete(
            @Parameter(description = "Identificador do banco", example = "1") @PathVariable("id") Long id,
            @Parameter(description = "ETag lido antes (opcional). Se non coincide co actual: 412", example = "\"5d41402abc4b2a76b9719d911017c592\"")
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
            @Parameter(hidden = true) Authentication authentication) throws BenchNotFoundException {
        benches.deleteBench(id, authentication.getName(), access.can(authentication, "benches:delete"),
                current -> etags.checkIfMatch(ifMatch, etags.of(current), etags.of(BenchV2.from(current))));
        return ResponseEntity.noContent().build();
    }
}
