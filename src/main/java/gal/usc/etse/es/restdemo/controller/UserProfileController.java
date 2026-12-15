package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.controller.hal.HalModels;
import gal.usc.etse.es.restdemo.controller.hal.UserAssembler;
import gal.usc.etse.es.restdemo.model.dto.UserProfile;
import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import gal.usc.etse.es.restdemo.service.UserProfileService;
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
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.MediaTypes;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Perfiles públicos, búsqueda de personas y fotos de perfil.
 * Está separado de UserController porque aquí nunca se devuelven datos privados (ni la fecha
 * de nacimiento): son las vistas que usa la web para mostrar a otras personas. Perfil, resumen,
 * valoraciones y foto se pueden consultar sin cuenta; la búsqueda requiere JWT. Cambiar la foto
 * de perfil: el propio usuario o quien tiene users:update (ADMIN).
 */
@RestController
@RequestMapping("/users")
@Tag(name = "Perfís", description = "Busca de persoas, perfís públicos e fotos de perfil")
public class UserProfileController {
    private final UserProfileService profiles;
    private final UserAssembler assembler;

    public UserProfileController(UserProfileService profiles, UserAssembler assembler) {
        this.profiles = profiles;
        this.assembler = assembler;
    }

    @Operation(summary = "Buscar usuarios",
            description = "Por usuario, alcume, nome ou apelidos. Paxinado en HAL: resumos públicos en _embedded.users. Require JWT.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Páxina de usuarios (HAL)"),
            @ApiResponse(responseCode = "400", description = "Parámetros non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso users:read",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping(path = "/search", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('users:read')")
    public PagedModel<EntityModel<UserSummary>> search(
            @Parameter(description = "Texto que buscar (baleiro: todos)", example = "alba")
            @RequestParam(value = "q", defaultValue = "") @Size(max = 100) String text,
            @Parameter(description = "Número de páxina (desde 0)", example = "0")
            @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Tamaño da páxina (1-50)", example = "12")
            @RequestParam(value = "size", defaultValue = "12") @Min(1) @Max(50) int size) {
        return HalModels.page(profiles.search(text, page, size), assembler::toModel, UserSummary.class);
    }

    @Operation(summary = "Perfil público dun usuario",
            description = "Público. Valoracións, listas visibles e bancos aos que deu like. As listas privadas só aparecen no perfil propio.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Perfil público"),
            @ApiResponse(responseCode = "404", description = "O usuario non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "/{id}/profile", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('users:read')")
    public UserProfile profile(@Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("id") String id,
                               @Parameter(description = "Incluír as valoracións (false para cargalas con /users/{id}/reviews)", example = "true")
                               @RequestParam(defaultValue = "true") boolean includeReviews,
                               @Parameter(hidden = true) @Nullable Principal principal) {
        return profiles.get(id, principal == null ? null : principal.getName(), includeReviews);
    }

    @Operation(summary = "Valoracións dun usuario",
            description = "Público. De cinco en cinco, das máis recentes ás máis antigas. Paxinado en HAL: _embedded.reviews.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Páxina de valoracións (HAL)"),
            @ApiResponse(responseCode = "400", description = "Parámetros non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O usuario non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "/{id}/reviews", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('users:read')")
    public PagedModel<EntityModel<UserProfile.Review>> reviews(
            @Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("id") String id,
            @Parameter(description = "Número de páxina (desde 0)", example = "0") @RequestParam(defaultValue = "0") @Min(0) int page) {
        return HalModels.page(profiles.reviews(id, page), UserProfileController::toModel, UserProfile.Review.class);
    }

    // Resumen de una valoración dentro de un perfil: solo enlaza al banco valorado.
    private static EntityModel<UserProfile.Review> toModel(UserProfile.Review review) {
        EntityModel<UserProfile.Review> model = EntityModel.of(review);
        if (review.bench() != null) {
            model.add(linkTo(HalModels.on(() -> methodOn(BenchController.class).get(review.bench().benchID()))).withRel("bench"));
        }
        return model;
    }

    @Operation(summary = "Resumo dun usuario", description = "Público. Datos públicos e se ten foto de perfil.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Resumo público"),
            @ApiResponse(responseCode = "404", description = "O usuario non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "/{id}/summary", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('users:read')")
    public UserSummary summary(@Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("id") String id) {
        return profiles.summary(id);
    }

    @Operation(summary = "Foto de perfil", description = "Público. Imaxe JPEG ou PNG; 404 se o usuario non ten foto.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "A foto de perfil",
                    content = {@Content(mediaType = MediaType.IMAGE_JPEG_VALUE, schema = @Schema(type = "string", format = "binary")),
                            @Content(mediaType = MediaType.IMAGE_PNG_VALUE, schema = @Schema(type = "string", format = "binary"))}),
            @ApiResponse(responseCode = "404", description = "O usuario non ten foto de perfil",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping("/{id}/avatar")
    @PreAuthorize("hasAuthority('users:read')")
    public ResponseEntity<byte[]> avatar(@Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("id") String id) {
        var avatar = profiles.getAvatar(id);
        // no-store: la URL de la foto no cambia al sustituirla, así que no se puede cachear.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(avatar.getMediaType())).body(avatar.getImage());
    }

    @Operation(summary = "Subir a foto de perfil", description = "JPEG ou PNG de ata 2 MB e 2048 × 2048 px (campo multipart 'photo').")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Foto gardada"),
            @ApiResponse(responseCode = "400", description = "Non é un JPEG/PNG válido ou supera o tamaño ou a resolución",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es ese usuario nin tes users:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "O usuario non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é multipart/form-data",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PutMapping(path = "/{id}/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('users:update') or #id == authentication.name")
    public ResponseEntity<Void> upload(@Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("id") String id,
                                       @Parameter(description = "Imaxe JPEG ou PNG") @RequestParam("photo") MultipartFile photo) {
        profiles.uploadAvatar(id, photo);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Borrar a foto de perfil", description = "Idempotente: responde 204 aínda que non houbese foto.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Foto borrada"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non es ese usuario nin tes users:update",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping("/{id}/avatar")
    @PreAuthorize("hasAuthority('users:update') or #id == authentication.name")
    public ResponseEntity<Void> remove(@Parameter(description = "Nome de usuario", example = "alba.souto") @PathVariable("id") String id) {
        profiles.deleteAvatar(id);
        return ResponseEntity.noContent().build();
    }
}
