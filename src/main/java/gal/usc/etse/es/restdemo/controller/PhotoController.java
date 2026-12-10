package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Photo;
import gal.usc.etse.es.restdemo.model.dto.PhotoUpload;
import gal.usc.etse.es.restdemo.service.PhotoService;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder;

import java.time.Duration;
import java.util.List;

/**
 * Gestión de fotos.
 * - Los metadatos (resolución, tamaño) se exponen como JSON.
 * - La imagen binaria se sirve aparte en /photos/{id}/image, con su
 *   Content-Type y caché, para no cargar los bytes en los listados.
 * - /image es público; el resto de operaciones requiere autenticación.
 * - Modificar o borrar una foto: solo quien la subió o un ADMIN.
 */
@NullMarked
@RestController
@RequestMapping("photos")
@Tag(name = "Fotos", description = "Subida e consulta das fotos dos bancos")
public class PhotoController {
    private final PhotoService photos;

    @Autowired
    public PhotoController(PhotoService photos) { this.photos = photos; }

    @Operation(summary = "Listar fotos (só metadatos)")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Page<Photo>> get(
            @RequestParam(value = "page", required = false, defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", required = false, defaultValue = "10") @Min(1) @Max(200) int pagesize
    ) {
        return ResponseEntity.ok(photos.getPhotos(PageRequest.of(page, pagesize)));
    }

    @Operation(summary = "Obter os metadatos dunha foto")
    @GetMapping(path = "{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Photo> get(@PathVariable("id") Long id) throws PhotoNotFoundException {
        return ResponseEntity.ok(photos.getPhoto(id));
    }

    @Operation(summary = "Subir unha foto",
            description = "Imaxe JPEG ou PNG en Base64 (ou data URL) no campo data. Máximo 2 MB e 4096 × 4096 píxeles. "
                    + "A resolución, o tamaño e o tipo calcúlanse a partir da imaxe.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Photo> add(@RequestBody @Valid PhotoUpload photo, Authentication authentication) {
        Photo created = photos.addPhoto(photo, authentication.getName());
        return ResponseEntity.created(MvcUriComponentsBuilder.fromMethodName(PhotoController.class, "get", created.photoID()).build().toUri())
                .body(created);
    }

    // Imagen binaria. Es pública (no exige JWT) porque la usan los <img> del frontend.
    // Solo se sirve como imagen JPEG/PNG; cualquier otro tipo guardado se descarga como binario.
    @Operation(summary = "Descargar a imaxe dunha foto", description = "Público: úsano as etiquetas <img> do cliente.")
    @SecurityRequirements
    @GetMapping(path = "{id}/image", produces = {MediaType.IMAGE_JPEG_VALUE, MediaType.IMAGE_PNG_VALUE, MediaType.APPLICATION_OCTET_STREAM_VALUE})
    public ResponseEntity<byte[]> getImage(@PathVariable("id") Long id) throws PhotoNotFoundException {
        gal.usc.etse.es.restdemo.model.entity.Photo photo = photos.getPhotoEntity(id);
        byte[] data = photo.getImageData();
        if (data == null || data.length == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "A foto " + id + " non ten imaxe");
        }
        MediaType contentType = MediaType.IMAGE_JPEG_VALUE.equals(photo.getContentType()) || MediaType.IMAGE_PNG_VALUE.equals(photo.getContentType())
                ? MediaType.parseMediaType(photo.getContentType())
                : MediaType.APPLICATION_OCTET_STREAM;
        return ResponseEntity.ok()
                .contentType(contentType)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePublic())
                .body(data);
    }

    @Operation(summary = "Modificar os metadatos dunha foto (JSON Patch)", description = "Só quen a subiu ou un ADMIN.")
    @PatchMapping(path = "{id}", consumes = "application/json-patch+json", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Photo> update(@PathVariable("id") Long id, @RequestBody List<JsonPatchOperation> changes,
                                        Authentication authentication) throws PhotoNotFoundException {
        return ResponseEntity.ok(photos.updatePhoto(id, changes, authentication.getName(), isAdmin(authentication)));
    }

    @Operation(summary = "Borrar unha foto", description = "Só quen a subiu ou un ADMIN. 409 se a foto aínda se usa nun banco ou nunha valoración.")
    @DeleteMapping(path = "{id}")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id, Authentication authentication) throws PhotoNotFoundException {
        photos.deletePhoto(id, authentication.getName(), isAdmin(authentication));
        return ResponseEntity.noContent().build();
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream().anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()));
    }
}
