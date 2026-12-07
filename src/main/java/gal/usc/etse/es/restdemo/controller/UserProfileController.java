package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.model.dto.UserProfile;
import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import gal.usc.etse.es.restdemo.service.UserProfileService;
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
public class UserProfileController {
    private final UserProfileService profiles;

    public UserProfileController(UserProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public Page<UserSummary> search(@RequestParam(value = "q", defaultValue = "") @Size(max = 100) String text,
                                    @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
                                    @RequestParam(value = "size", defaultValue = "12") @Min(1) @Max(50) int size) {
        return profiles.search(text, page, size);
    }

    @GetMapping("/{id}/profile")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public UserProfile profile(@PathVariable("id") String id, Principal principal) {
        return profiles.get(id, principal.getName());
    }

    @GetMapping("/{id}/summary")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public UserSummary summary(@PathVariable("id") String id) {
        return profiles.summary(id);
    }

    @GetMapping("/{id}/avatar")
    public ResponseEntity<byte[]> avatar(@PathVariable("id") String id) {
        var avatar = profiles.getAvatar(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(avatar.getMediaType())).body(avatar.getImage());
    }

    @PutMapping(path = "/{id}/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #p0 == authentication.name)")
    public ResponseEntity<Void> upload(@PathVariable("id") String id, @RequestParam("photo") MultipartFile photo) {
        profiles.uploadAvatar(id, photo);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/avatar")
    @PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #p0 == authentication.name)")
    public ResponseEntity<Void> remove(@PathVariable("id") String id) {
        profiles.deleteAvatar(id);
        return ResponseEntity.noContent().build();
    }
}
