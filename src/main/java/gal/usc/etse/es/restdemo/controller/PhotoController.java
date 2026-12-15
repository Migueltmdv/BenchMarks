package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.annotation.RateLimited;
import gal.usc.etse.es.restdemo.controller.hal.HalModels;
import gal.usc.etse.es.restdemo.controller.hal.PhotoAssembler;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Photo;
import gal.usc.etse.es.restdemo.model.dto.PhotoUpload;
import gal.usc.etse.es.restdemo.model.entity.PhotoImage;
import gal.usc.etse.es.restdemo.security.AccessControl;
import gal.usc.etse.es.restdemo.service.PhotoService;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.MediaTypes;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Fotos de bancos y valoraciones.
 * <ul>
 *   <li>Los metadatos (resolución, tamaño, quien la subió) se sirven como HAL con un enlace "image"
 *       al binario, que va aparte en /photos/{id}/image para no cargar los bytes en los listados.</li>
 *   <li>Metadatos e imagen son públicos, como el catálogo; el listado, la subida y el borrado
 *       requieren JWT.</li>
 *   <li>Los metadatos se calculan de la imagen, así que no hay PATCH. Borrar: quien la subió o
 *       quien tiene photos:delete (ADMIN).</li>
 * </ul>
 */
@NullMarked
@RestController
@RequestMapping("photos")
@Tag(name = "Fotos", description = "Subida e consulta das fotos dos bancos")
public class PhotoController {
    private final PhotoService photos;
    private final AccessControl access;
    private final PhotoAssembler assembler;
    private final ETags etags;

    public PhotoController(PhotoService photos, AccessControl access, PhotoAssembler assembler, ETags etags) {
        this.photos = photos;
        this.access = access;
        this.assembler = assembler;
        this.etags = etags;
    }

    @Operation(summary = "Listar fotos (só metadatos)",
            description = "Paxinado en HAL (_embedded.photos), ordenado por photoID. Require JWT.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Páxina de fotos (HAL)"),
            @ApiResponse(responseCode = "400", description = "Parámetros non válidos",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso photos:read",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping(produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('photos:read')")
    public ResponseEntity<PagedModel<EntityModel<Photo>>> get(
            @Parameter(description = "Número de páxina (desde 0)", example = "0")
            @RequestParam(value = "page", required = false, defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Tamaño da páxina (1-200)", example = "10")
            @RequestParam(value = "size", required = false, defaultValue = "10") @Min(1) @Max(200) int size
    ) {
        var result = photos.getPhotos(PageRequest.of(page, size, Sort.by("photoID")));
        return ResponseEntity.ok(HalModels.page(result, assembler::toModel, Photo.class));
    }

    @Operation(summary = "Obter os metadatos dunha foto",
            description = "Público. Resolución, tamaño e quen a subiu; o enlace image apunta ao binario. "
                    + "Devolve ETag (as fotos non se modifican: 304 con If-None-Match).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Metadatos da foto (HAL)",
                    headers = @Header(name = HttpHeaders.ETAG, description = "Versión dos metadatos")),
            @ApiResponse(responseCode = "304", description = "Non cambiou desde o ETag de If-None-Match (sen corpo)", content = @Content),
            @ApiResponse(responseCode = "404", description = "A foto non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "{id}", produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('photos:read')")
    public ResponseEntity<EntityModel<Photo>> get(
            @Parameter(description = "Identificador da foto", example = "1") @PathVariable("id") Long id) throws PhotoNotFoundException {
        Photo photo = photos.getPhoto(id);
        return etags.ok(photo).body(assembler.toModel(photo));
    }

    @Operation(summary = "Subir unha foto",
            description = "Imaxe JPEG ou PNG en Base64 (ou data URL) no campo data. Máximo 2 MB e 4096 × 4096 píxeles. "
                    + "A resolución, o tamaño e o tipo calcúlanse a partir da imaxe. Límite propio: 10 subidas por minuto.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Foto subida (HAL)",
                    headers = @Header(name = HttpHeaders.LOCATION, description = "URI dos metadatos da foto", schema = @Schema(type = "string", format = "uri"))),
            @ApiResponse(responseCode = "400", description = "A imaxe está baleira, non é Base64 válido, non se pode ler ou supera 4096 × 4096 píxeles",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Sen o permiso photos:create",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "413", description = "A petición supera o tamaño máximo (4 MB)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "415", description = "O corpo non é application/json",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "422", description = "A imaxe non é JPEG nin PNG",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de subidas ou de peticións (Retry-After)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = {MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE})
    @PreAuthorize("hasAuthority('photos:create')")
    // Subida pesada (imagen en Base64): límite propio, más estricto que el global.
    @RateLimited(capacity = 10, duration = 1, unit = ChronoUnit.MINUTES)
    public ResponseEntity<EntityModel<Photo>> add(@RequestBody @Valid PhotoUpload photo, @Parameter(hidden = true) Authentication authentication) {
        Photo created = photos.addPhoto(photo, authentication.getName());
        return ResponseEntity.created(linkTo(HalModels.on(() -> methodOn(PhotoController.class).get(created.photoID()))).toUri())
                .body(assembler.toModel(created));
    }

    // El cliente puede usar la URL directamente en <img>. Solo se declara image/jpeg o image/png:
    // cualquier otro tipo guardado se sirve como binario genérico para que el navegador no lo
    // interprete (p. ej. un SVG con scripts). Las fotos no cambian, así que se cachean 7 días.
    @Operation(summary = "Descargar a imaxe dunha foto",
            description = "Público. Binario JPEG ou PNG cacheable 7 días (as fotos non cambian).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "A imaxe",
                    content = {@Content(mediaType = MediaType.IMAGE_JPEG_VALUE, schema = @Schema(type = "string", format = "binary")),
                            @Content(mediaType = MediaType.IMAGE_PNG_VALUE, schema = @Schema(type = "string", format = "binary"))}),
            @ApiResponse(responseCode = "404", description = "A foto non existe ou non ten imaxe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "406", description = "Accept non admite imaxes",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @SecurityRequirements
    @GetMapping(path = "{id}/image", produces = {MediaType.IMAGE_JPEG_VALUE, MediaType.IMAGE_PNG_VALUE, MediaType.APPLICATION_OCTET_STREAM_VALUE})
    @PreAuthorize("hasAuthority('photos:read')")
    public ResponseEntity<byte[]> getImage(
            @Parameter(description = "Identificador da foto", example = "1") @PathVariable("id") Long id) throws PhotoNotFoundException {
        PhotoImage photo = photos.getImage(id);
        byte[] data = photo.getData();
        if (data == null || data.length == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "A foto " + id + " non ten imaxe");
        }
        MediaType contentType = MediaType.IMAGE_JPEG_VALUE.equals(photo.getContentType()) || MediaType.IMAGE_PNG_VALUE.equals(photo.getContentType())
                ? MediaType.parseMediaType(photo.getContentType())
                : MediaType.APPLICATION_OCTET_STREAM;
        return ResponseEntity.ok()
                .contentType(contentType)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate())
                .body(data);
    }

    @Operation(summary = "Borrar unha foto",
            description = "Só quen a subiu ou quen ten o permiso photos:delete (ADMIN). 409 se a foto aínda se usa nun banco ou nunha valoración.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Foto borrada"),
            @ApiResponse(responseCode = "401", description = "Falta o JWT, caducou ou non é válido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "403", description = "Non a subiches nin tes photos:delete",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "A foto non existe",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "A foto aínda se usa nun banco ou nunha valoración",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Superouse o límite de peticións",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Segundos que hai que agardar", schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping(path = "{id}")
    @PreAuthorize("hasAuthority('photos:delete') or @access.ownsPhoto(#id, authentication.name)")
    public ResponseEntity<Void> delete(
            @Parameter(description = "Identificador da foto", example = "1") @PathVariable("id") Long id,
            @Parameter(hidden = true) Authentication authentication) throws PhotoNotFoundException {
        photos.deletePhoto(id, authentication.getName(), access.can(authentication, "photos:delete"));
        return ResponseEntity.noContent().build();
    }
}
