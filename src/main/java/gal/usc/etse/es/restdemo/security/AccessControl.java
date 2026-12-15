package gal.usc.etse.es.restdemo.security;

import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.restdemo.repository.PhotoRepository;
import gal.usc.etse.es.restdemo.repository.ValoracionRepository;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Comprobaciones de propiedad para las expresiones SpEL de @PreAuthorize (bean "access"):
 * <pre>@PreAuthorize("hasAuthority('benches:update') or @access.ownsBench(#id, authentication.name)")</pre>
 * Un permiso "recurso:acción" da acceso a cualquier recurso de ese tipo (p. ej. un ADMIN edita
 * cualquier banco); sin él, solo el propietario puede modificarlo o borrarlo.
 * Si el recurso no existe se deja pasar para que el servicio responda 404: un 403 haría pensar
 * al cliente que el recurso existe pero no es suyo.
 */
@Component("access")
@Transactional(readOnly = true)
public class AccessControl {
    private final BenchRepository benches;
    private final ValoracionRepository reviews;
    private final PhotoRepository photos;
    private final RoleHierarchy roleHierarchy;

    public AccessControl(BenchRepository benches, ValoracionRepository reviews, PhotoRepository photos,
                         RoleHierarchy roleHierarchy) {
        this.benches = benches;
        this.reviews = reviews;
        this.photos = photos;
        this.roleHierarchy = roleHierarchy;
    }

    public boolean ownsBench(Long benchId, String userId) {
        return !benches.existsById(benchId) || benches.existsByBenchIDAndOwner_UserID(benchId, userId);
    }

    public boolean ownsReview(Long reviewId, String userId) {
        return !reviews.existsById(reviewId) || reviews.existsByReviewIdAndReviewer_UserID(reviewId, userId);
    }

    public boolean ownsPhoto(Long photoId, String userId) {
        return !photos.existsById(photoId) || photos.existsByPhotoIDAndUploader_UserID(photoId, userId);
    }

    /**
     * Indica si el usuario tiene el permiso, directamente o heredado por la jerarquía de roles.
     * Los controladores lo pasan a los servicios para que sepan si pueden actuar sobre recursos ajenos.
     */
    public boolean can(Authentication authentication, String permission) {
        return roleHierarchy.getReachableGrantedAuthorities(authentication.getAuthorities()).stream()
                .anyMatch(authority -> permission.equals(authority.getAuthority()));
    }
}
