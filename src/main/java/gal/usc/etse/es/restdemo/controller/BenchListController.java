package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.annotation.OptionalAuthentication;
import gal.usc.etse.es.restdemo.controller.hal.BenchListAssembler;
import gal.usc.etse.es.restdemo.controller.hal.HalModels;
import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.BenchListMap;
import gal.usc.etse.es.restdemo.model.dto.BenchListView;
import gal.usc.etse.es.restdemo.model.dto.ListMember;
import gal.usc.etse.es.restdemo.service.BenchListService;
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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.MediaTypes;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;

/**
 * Listas de bancos: propias, guardadas, compartidas con colaboradores y públicas.
 * <ul>
 *   <li>Las reglas de propiedad y visibilidad están en BenchListService; aquí solo se exige el
 *       permiso lists:* y se pasa el usuario del JWT (null para un visitante).</li>
 *   <li>Una lista privada ajena responde 404 y no 403, para no revelar que existe.</li>
 *   <li>Las listas públicas (detalle, mapa, colaboradores y la página scope=public) se pueden
 *       consultar sin cuenta.</li>
 *   <li>El detalle y la página son HAL (enlaces self, map, members y owner; la página va en
 *       _embedded.lists). Las vistas que usa la web tal cual (mine, saved, shared...) son JSON plano.</li>
 *   <li>El mapa se negocia por Accept: GeoJSON o KML (ver KmlHttpMessageConverter).</li>
 * </ul>
 */
@RestController
@RequestMapping(path = "/bench-lists", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Listas", description = "Listas de bancos propias, públicas e gardadas")
public class BenchListController {
    private final BenchListService lists;
    private final BenchListAssembler assembler;

    public BenchListController(BenchListService lists, BenchListAssembler assembler) {
        this.lists = lists;
        this.assembler = assembler;
    }

    @Operation(summary = "As miñas listas", description = "Array JSON coas listas propias (públicas e privadas).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Listas propias"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso lists:read",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/mine")
    @PreAuthorize("hasAuthority('lists:read')")
    public List<BenchListView> own(@Parameter(hidden = true) Principal principal) {
        return lists.own(principal.getName());
    }

    @Operation(summary = "Listas públicas gardadas", description = "Array JSON coas listas doutras persoas que gardou a conta activa.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Listas gardadas"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso lists:read",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/saved")
    @PreAuthorize("hasAuthority('lists:read')")
    public List<BenchListView> saved(@Parameter(hidden = true) Principal principal) {
        return lists.saved(principal.getName());
    }

    @Operation(summary = "Listas públicas", description = "Público. Array JSON con todas as listas públicas, das máis novas ás máis antigas.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Listas públicas"),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping("/public")
    @PreAuthorize("hasAuthority('lists:read')")
    public List<BenchListView> publicLists() {
        return lists.publicLists();
    }

    @Operation(summary = "Paxinar as listas propias e gardadas ou as listas públicas",
            description = "Paxinado en HAL: as listas van en _embedded.lists (cada entrada con list, saved, saveCount e role) e a "
                    + "paxinación en page. scope=public é público (tamén sen conta); scope=mine require JWT.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Páxina de listas (HAL)"),
            @ApiResponse(responseCode = "400", description = "Parámetros non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "scope=mine sen sesión ou cun JWT non válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @OptionalAuthentication
    @GetMapping(path = "/page", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('lists:read')")
    public PagedModel<EntityModel<BenchListService.ListEntry>> page(
            @Parameter(description = "public (listas públicas) ou mine (propias, gardadas e compartidas; require JWT)", example = "public")
            @RequestParam(defaultValue = "public") @Pattern(regexp = "mine|public") String scope,
            @Parameter(description = "recent (máis novas primeiro) ou saved (máis gardadas primeiro)", example = "recent")
            @RequestParam(defaultValue = "recent") @Pattern(regexp = "recent|saved") String sort,
            @Parameter(description = "Texto que debe conter o nome da lista", example = "vistas")
            @RequestParam(value = "q", defaultValue = "") @Size(max = 100) String text,
            @Parameter(description = "Número de páxina (desde 0)", example = "0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Tamaño da páxina (1-50)", example = "6")
            @RequestParam(defaultValue = "6") @Min(1) @Max(50) int size,
            @Parameter(hidden = true) @Nullable Principal principal) {
        boolean mine = scope.equals("mine");
        if (mine && principal == null) {
            throw new AccessDeniedException("scope=mine require sesión");
        }
        var result = lists.page(userIdOrNull(principal), mine, sort.equals("saved"), text, PageRequest.of(page, size));
        return HalModels.page(result, assembler::toModel, BenchListService.ListEntry.class);
    }

    @Operation(summary = "Obter unha lista",
            description = "As públicas pódeas ver calquera (tamén sen conta); as privadas só a propietaria e os colaboradores "
                    + "(para o resto, 404 coma se non existise). Inclúe os enlaces map, members e owner.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "A lista (HAL)"),
            @ApiResponse(responseCode = "404", description = "A lista non existe ou é privada e allea",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @OptionalAuthentication
    @GetMapping(path = "/{id}", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('lists:read')")
    public ResponseEntity<EntityModel<BenchListView>> get(
            @Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
            @Parameter(hidden = true) @Nullable Principal principal) {
        return ResponseEntity.ok(assembler.toModel(lists.get(id, userIdOrNull(principal))));
    }

    @Operation(summary = "Crear unha lista", description = "Opcionalmente cun primeiro banco (benchId). Responde 201 coa URI da lista en Location.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Lista creada (HAL)",
                    headers = @Header(name = HttpHeaders.LOCATION, description = "URI da lista creada", schema = @Schema(type = "string", format = "uri"))),
            @ApiResponse(responseCode = "400", description = "Datos non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso lists:create",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O banco inicial non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('lists:create')")
    public ResponseEntity<EntityModel<BenchListView>> create(@Valid @RequestBody CreateList body, @Parameter(hidden = true) Principal principal)
            throws BenchNotFoundException {
        BenchListView created = lists.create(principal.getName(), body.name(), Boolean.TRUE.equals(body.publicList()), body.benchId());
        return ResponseEntity.created(linkTo(BenchListController.class).slash(created.id()).toUri()).body(assembler.toModel(created));
    }

    @Operation(summary = "Renomear ou cambiar a visibilidade (JSON Patch)",
            description = "Só a propietaria. Só /name e /publicList (outra ruta: 422; valores non válidos: 400 con errors).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Lista modificada (HAL)"),
            @ApiResponse(responseCode = "400", description = "Valores non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Es colaborador, non propietaria, ou sen lists:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A lista non existe ou é allea",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json-patch+json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "422", description = "O parche toca unha ruta non editable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PatchMapping(path = "/{id}", consumes = "application/json-patch+json", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('lists:update')")
    public EntityModel<BenchListView> patch(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                            @RequestBody List<JsonPatchOperation> operations, @Parameter(hidden = true) Principal principal) {
        return assembler.toModel(lists.patch(id, principal.getName(), operations));
    }

    @Operation(summary = "Borrar unha lista propia", description = "Só a propietaria. Quita tamén as referencias gardadas por outras persoas e as colaboracións.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Lista borrada"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Es colaborador, non propietaria, ou sen lists:delete",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A lista non existe ou é allea",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('lists:delete')")
    public ResponseEntity<Void> delete(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                       @Parameter(hidden = true) Principal principal) {
        lists.delete(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Engadir un banco a unha lista", description = "Propietaria ou colaboradores. Idempotente.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "O banco está na lista"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso lists:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A lista non existe, é allea ou o banco non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PutMapping("/{id}/benches/{benchId}")
    @PreAuthorize("hasAuthority('lists:update')")
    public ResponseEntity<Void> addBench(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                         @Parameter(description = "Identificador do banco", example = "3") @PathVariable("benchId") Long benchId,
                                         @Parameter(hidden = true) Principal principal)
            throws BenchNotFoundException {
        lists.addBench(id, principal.getName(), benchId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Quitar un banco dunha lista", description = "Propietaria ou colaboradores. Idempotente.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "O banco xa non está na lista"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso lists:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A lista non existe ou é allea",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping("/{id}/benches/{benchId}")
    @PreAuthorize("hasAuthority('lists:update')")
    public ResponseEntity<Void> removeBench(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                            @Parameter(description = "Identificador do banco", example = "3") @PathVariable("benchId") Long benchId,
                                            @Parameter(hidden = true) Principal principal) {
        lists.removeBench(id, principal.getName(), benchId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Gardar unha lista pública allea", description = "Idempotente. 409 se a lista é túa.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Lista gardada"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso lists:save",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A lista non existe ou non é pública",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "A lista xa é túa",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PutMapping("/{id}/saved")
    @PreAuthorize("hasAuthority('lists:save')")
    public ResponseEntity<Void> save(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                     @Parameter(hidden = true) Principal principal) {
        lists.savePublic(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Deixar de gardar unha lista", description = "Idempotente.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "A lista xa non está gardada"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso lists:save",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping("/{id}/saved")
    @PreAuthorize("hasAuthority('lists:save')")
    public ResponseEntity<Void> unsave(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                       @Parameter(hidden = true) Principal principal) {
        lists.unsave(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Listas nas que colaboro", description = "Array JSON coas listas doutras persoas nas que podo engadir e quitar bancos.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Listas compartidas comigo"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/shared")
    @PreAuthorize("hasAuthority('lists:read')")
    public List<BenchListView> shared(@Parameter(hidden = true) Principal principal) {
        return lists.shared(principal.getName());
    }

    @Operation(summary = "Colaboradores dunha lista",
            description = "Mesma visibilidade ca GET /bench-lists/{id}: os dunha lista pública vense sen conta. Só userId e nome visible.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Colaboradores"),
            @ApiResponse(responseCode = "404", description = "A lista non existe ou é privada e allea",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @OptionalAuthentication
    @GetMapping("/{id}/members")
    @PreAuthorize("hasAuthority('lists:read')")
    public List<ListMember> members(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                    @Parameter(hidden = true) @Nullable Principal principal) {
        return lists.members(id, userIdOrNull(principal));
    }

    @Operation(summary = "Engadir un colaborador", description = "Só a persoa propietaria. Idempotente. 404 se o usuario non existe; 409 se é a propietaria.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "O usuario colabora na lista"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Es colaborador, non propietaria",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A lista ou o usuario non existen",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "O usuario é a propietaria",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PutMapping("/{id}/members/{userId}")
    @PreAuthorize("hasAuthority('lists:update')")
    public ResponseEntity<Void> addMember(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                          @Parameter(description = "Usuario que se engade", example = "xoel.varela") @PathVariable("userId") String userId,
                                          @Parameter(hidden = true) Principal principal) {
        lists.addMember(id, principal.getName(), userId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Quitar un colaborador ou saír da lista",
            description = "A persoa propietaria quita a calquera; un colaborador só a si mesmo.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "O usuario xa non colabora"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Un colaborador intenta quitar a outra persoa",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A lista non existe ou é allea",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "A propietaria non pode saír da súa lista",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping("/{id}/members/{userId}")
    @PreAuthorize("hasAuthority('lists:update')")
    public ResponseEntity<Void> removeMember(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                             @Parameter(description = "Usuario que se quita", example = "xoel.varela") @PathVariable("userId") String userId,
                                             @Parameter(hidden = true) Principal principal) {
        lists.removeMember(id, principal.getName(), userId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Mapa dunha lista (GeoJSON ou KML)",
            description = "Mesma visibilidade ca a lista (as públicas, tamén sen conta). Accept: application/geo+json (por defecto) "
                    + "ou application/vnd.google-earth.kml+xml. ?format=kml|geojson ten prioridade sobre Accept. "
                    + "O KML descárgase como adxunto para Google My Maps ou Google Earth.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Mapa da lista",
                    content = {@Content(mediaType = BenchListMap.GEO_JSON_VALUE), @Content(mediaType = BenchListMap.KML_VALUE)}),
            @ApiResponse(responseCode = "400", description = "format non válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A lista non existe ou é privada e allea",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "406", description = "Accept pide un formato que non é GeoJSON nin KML",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @OptionalAuthentication
    @GetMapping(path = "/{id}/map", produces = {BenchListMap.GEO_JSON_VALUE, BenchListMap.KML_VALUE})
    @PreAuthorize("hasAuthority('lists:read')")
    public ResponseEntity<BenchListMap> map(@Parameter(description = "Identificador da lista", example = "1") @PathVariable("id") Long id,
                                           @Parameter(description = "Formato (prioritario sobre Accept)", example = "kml")
                                           @RequestParam(value = "format", required = false) @Pattern(regexp = "geojson|kml") @Nullable String format,
                                           @Parameter(hidden = true) @Nullable Principal principal) {
        BenchListMap map = lists.map(id, userIdOrNull(principal));
        // Sin ?format decide la negociación de contenido por Accept; con él se fuerza el tipo, para
        // poder descargar el KML desde un enlace del navegador (que envía Accept: text/html,...).
        if (format == null) return ResponseEntity.ok(map);
        return ResponseEntity.ok().contentType(format.equals("kml") ? BenchListMap.KML : BenchListMap.GEO_JSON).body(map);
    }

    // El visitante sin cuenta llega con Principal null: los servicios lo tratan como alguien que no
    // es propietario ni colaborador de nada.
    private static @Nullable String userIdOrNull(@Nullable Principal principal) {
        return principal == null ? null : principal.getName();
    }

    @Schema(description = "Datos para crear unha lista")
    public record CreateList(
            @Schema(description = "Nome da lista", example = "Bancos con vistas")
            @NotBlank(message = "Indica un nome para a lista") @Size(max = 100, message = "O nome admite ata 100 caracteres") String name,
            @Schema(description = "Se é pública (por defecto, privada)", example = "true") Boolean publicList,
            @Schema(description = "Primeiro banco da lista (opcional)", example = "3") Long benchId) { }
}
