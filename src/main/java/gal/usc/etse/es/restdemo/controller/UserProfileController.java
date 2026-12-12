package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.model.dto.UserProfile;
import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import gal.usc.etse.es.restdemo.service.UserProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;

@RestController
@RequestMapping("/users")
@Tag(name = "Perfís", description = "Busca de persoas, perfís públicos e fotos de perfil")
public class UserProfileController {
    private final UserProfileService profiles;

    public UserProfileController(UserProfileService profiles) {
        this.profiles = profiles;
    }

    @Operation(summary = "Buscar usuarios", description = "Por usuario, alcume, nome ou apelidos.")
    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public Page<UserSummary> search(@RequestParam(value = "q", defaultValue = "") @Size(max = 100) String text,
                                    @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
                                    @RequestParam(value = "size", defaultValue = "12") @Min(1) @Max(50) int size) {
        return profiles.search(text, page, size);
    }

    @Operation(summary = "Perfil público dun usuario", description = "Valoracións, listas visibles e bancos aos que deu like.")
    @GetMapping("/{id}/profile")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public UserProfile profile(@PathVariable("id") String id,
                               @RequestParam(defaultValue = "true") boolean includeReviews, Principal principal) {
        return profiles.get(id, principal.getName(), includeReviews);
    }

    @Operation(summary = "Valoracións dun usuario", description = "De cinco en cinco, das máis recentes ás máis antigas.")
    @GetMapping("/{id}/reviews")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public Page<UserProfile.Review> reviews(@PathVariable("id") String id,
                                            @RequestParam(defaultValue = "0") @Min(0) int page) {
        return profiles.reviews(id, page);
    }

    @Operation(summary = "Resumo dun usuario")
    @GetMapping("/{id}/summary")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public UserSummary summary(@PathVariable("id") String id) {
        return profiles.summary(id);
    }

    @Operation(summary = "Foto de perfil", description = "Público: úsano as etiquetas <img> do cliente.")
    @SecurityRequirements
    @GetMapping("/{id}/avatar")
    public ResponseEntity<byte[]> avatar(@PathVariable("id") String id) {
        var avatar = profiles.getAvatar(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(avatar.getMediaType())).body(avatar.getImage());
    }

    @Operation(summary = "Subir a foto de perfil", description = "JPEG ou PNG de ata 2 MB e 2048 × 2048 px (campo multipart 'photo').")
    @PutMapping(path = "/{id}/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #p0 == authentication.name)")
    public ResponseEntity<Void> upload(@PathVariable("id") String id, @RequestParam("photo") MultipartFile photo) {
        profiles.uploadAvatar(id, photo);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Borrar a foto de perfil")
    @DeleteMapping("/{id}/avatar")
    @PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #p0 == authentication.name)")
    public ResponseEntity<Void> remove(@PathVariable("id") String id) {
        profiles.deleteAvatar(id);
        return ResponseEntity.noContent().build();
    }
}
