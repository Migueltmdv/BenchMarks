package gal.usc.etse.es.restdemo.controller;

import com.fasterxml.jackson.annotation.JsonView;
import gal.usc.etse.es.restdemo.annotation.OptionalAuthentication;
import gal.usc.etse.es.restdemo.controller.hal.HalModels;
import gal.usc.etse.es.restdemo.controller.hal.UserAssembler;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import gal.usc.etse.es.restdemo.security.AccessControl;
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

import java.util.List;
import java.util.Set;

/**
 * Cuentas de usuario (el alta está en AuthenticationController).
 * <ul>
 *   <li>Respuestas HAL: cada usuario enlaza a su perfil y a sus valoraciones; el listado va en
 *       _embedded.users con resúmenes públicos.</li>
 *   <li>GET /users/{id} es público; el listado y las escrituras requieren JWT.</li>
 *   <li>@JsonView(Public) nunca serializa la contraseña ni los roles, y la fecha de nacimiento solo
 *       la ven el propio usuario o quien tiene users:update (ADMIN).</li>
 *   <li>PUT reemplaza todos los datos editables; PATCH (JSON Patch) cambia solo los indicados.</li>
 * </ul>
 */
@NullMarked
@RestController
@RequestMapping("users")
@Tag(name = "Usuarios", description = "Consulta, edición e borrado de contas")
public class UserController {
    // Lista blanca de 'sort'.
    public static final Set<String> SORTABLE = Set.of("userID", "name", "lastName", "nickname");

    private final UserService users;
    private final AccessControl access;
    private final UserAssembler assembler;
    private final ETags etags;

    public UserController(UserService users, AccessControl access, UserAssembler assembler, ETags etags) {
        this.users = users;
        this.access = access;
        this.assembler = assembler;
        this.etags = etags;
    }

    @Operation(summary = "Listar usuarios",
            description = "Paxinado en HAL: resumos públicos en _embedded.users (sen data de nacemento). Require JWT. "
                    + "sort=campo ou -campo con userID, name, lastName ou nickname; por defecto, por userID. "
                    + "Dispoñible desde a versión 1.0 da API (version = 1.0+).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Páxina de usuarios (HAL)"),
            @ApiResponse(responseCode = "400", description = "Parámetros ou versión da API non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso users:read",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping(produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE}, version = "1.0+")
    @PreAuthorize("hasAuthority('users:read')")
    public ResponseEntity<PagedModel<EntityModel<UserSummary>>> get(
            @Parameter(description = "Número de páxina (desde 0)", example = "0")
            @RequestParam(value = "page", required = false, defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Tamaño da páxina (1-200)", example = "10")
            @RequestParam(value = "size", required = false, defaultValue = "10") @Min(1) @Max(200) int size,
            @Parameter(description = "Ordenación: campo ascendente, -campo descendente", example = "-userID")
            @RequestParam(value = "sort", required = false, defaultValue = "") List<String> sort
    ) {
        var result = users.get(PageRequest.of(page, size, SortParameters.parse(sort, SORTABLE, Sort.by("userID"), "userID")));
        return ResponseEntity.ok(HalModels.page(result, assembler::toModel, UserSummary.class));
    }

    @Operation(summary = "Obter un usuario",
            description = "Público. A data de nacemento só a ven o propio usuario e os ADMIN; o resto (tamén sen conta) ve só os datos públicos. "
                    + "Devolve ETag (304 con If-None-Match).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "O usuario (HAL)",
                    headers = @Header(name = HttpHeaders.ETAG, description = "Versión da representación")),
            @ApiResponse(responseCode = "304", description = "Non cambiou desde o ETag de If-None-Match (sen corpo)", content = @Content),
            @ApiResponse(responseCode = "404", description = "O usuario non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @OptionalAuthentication
    @GetMapping(path = "{userID}", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('users:read')")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<EntityModel<User>> get(
            @Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("userID") String userID,
            @Parameter(hidden = true) @Nullable Authentication authentication) {
        User user = users.get(userID);
        // La fecha de nacimiento solo la ven el propio usuario y quien puede editar cualquier cuenta.
        boolean privateData = authentication != null
                && (userID.equals(authentication.getName()) || access.can(authentication, "users:update"));
        User visible = privateData ? user : user.withoutPrivateData();
        return etags.ok(visible).body(assembler.toModel(visible));
    }

    @Operation(summary = "Substituír os datos dun usuario",
            description = "Só o propio usuario ou quen ten o permiso users:update (ADMIN). Reemplazo completo: os campos que non se envían "
                    + "(name, lastName, nickname, birthday, location, description) quedan baleiros. "
                    + "O contrasinal só cambia se se envía password xunto con currentPassword.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Usuario actualizado (HAL)"),
            @ApiResponse(responseCode = "400", description = "Datos non válidos ou contrasinal actual incorrecto",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es ese usuario nin tes users:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O usuario non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PutMapping(path = "{userID}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('users:update') or #userID == authentication.name")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<EntityModel<User>> replace(
            @Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("userID") String userID,
            @RequestBody @Valid User user) {
        return ResponseEntity.ok(assembler.toModel(users.replace(userID, user)));
    }

    @Operation(summary = "Editar un usuario (JSON Patch)",
            description = "Só o propio usuario ou quen ten o permiso users:update (ADMIN). Rutas editables: /name, /lastName, /nickname, "
                    + "/birthday, /location, /description, /password e /currentPassword (remove deixa o campo baleiro); o resto responde 422.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Usuario actualizado (HAL)"),
            @ApiResponse(responseCode = "400", description = "Datos non válidos ou contrasinal actual incorrecto",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es ese usuario nin tes users:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O usuario non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json-patch+json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "422", description = "O parche toca unha ruta non editable ou non se pode aplicar",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PatchMapping(path = "{userID}", consumes = "application/json-patch+json", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('users:update') or #userID == authentication.name")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<EntityModel<User>> update(
            @Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("userID") String userID,
            @RequestBody List<JsonPatchOperation> changes) {
        return ResponseEntity.ok(assembler.toModel(users.update(userID, changes)));
    }

    @Operation(summary = "Borrar unha conta", description = "Só o propio usuario ou quen ten o permiso users:delete (ADMIN).")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Conta borrada"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es ese usuario nin tes users:delete",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O usuario non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping(path = "{userID}")
    @PreAuthorize("hasAuthority('users:delete') or #userID == authentication.name")
    public ResponseEntity<Void> delete(
            @Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("userID") String userID) {
        users.delete(userID);
        return ResponseEntity.noContent().build();
    }
}
