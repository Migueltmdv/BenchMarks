package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.UserProfile;
import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import gal.usc.etse.es.restdemo.model.entity.UserAvatar;
import gal.usc.etse.es.restdemo.repository.BenchLikeRepository;
import gal.usc.etse.es.restdemo.repository.UserAvatarRepository;
import gal.usc.etse.es.restdemo.repository.UserRepository;
import gal.usc.etse.es.restdemo.repository.ValoracionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Perfiles públicos, búsqueda de personas y fotos de perfil. Todo lo que devuelve es público: los
 * resúmenes salen de una proyección (UserSummary) que no incluye la fecha de nacimiento.
 * <p>
 * La foto de perfil se valida leyéndola con ImageIO (formato real y dimensiones), no por la extensión
 * ni por el Content-Type que declara el cliente.
 */
@Service
@Transactional(readOnly = true)
public class UserProfileService {
    private static final long MAX_AVATAR_BYTES = 2L * 1024 * 1024;
    private static final int MAX_AVATAR_DIMENSION = 2048;

    private final UserRepository users;
    private final UserAvatarRepository avatars;
    private final ValoracionRepository reviews;
    private final BenchListService lists;
    private final BenchLikeRepository likes;

    public UserProfileService(UserRepository users, UserAvatarRepository avatars, ValoracionRepository reviews,
                              BenchListService lists, BenchLikeRepository likes) {
        this.users = users;
        this.avatars = avatars;
        this.reviews = reviews;
        this.lists = lists;
        this.likes = likes;
    }

    public Page<UserSummary> search(String text, int page, int size) {
        return users.searchProfiles(text.strip(), PageRequest.of(page, size));
    }

    public UserSummary summary(String userId) {
        return users.findSummary(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario non atopado"));
    }

    /** Con includeReviews=false la web carga las valoraciones aparte, paginadas con {@link #reviews}. */
    public UserProfile get(String userId, String viewerId, boolean includeReviews) {
        UserSummary summary = summary(userId);
        List<UserProfile.Review> userReviews = includeReviews
                ? reviews.findByReviewer_UserIDOrderByDateDescReviewIdDesc(userId).stream().map(UserProfile.Review::from).toList()
                : List.of();
        return new UserProfile(summary, userReviews, lists.forProfile(userId, viewerId),
                likes.findBenchesByUser(userId).stream().map(Bench::from).toList());
    }

    public Page<UserProfile.Review> reviews(String userId, int page) {
        if (!users.existsById(userId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario non atopado");
        return reviews.findByReviewer_UserIDOrderByDateDescReviewIdDesc(userId, PageRequest.of(page, 5))
                .map(UserProfile.Review::from);
    }

    public UserAvatar getAvatar(String userId) {
        return avatars.findById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Foto non atopada"));
    }

    @Transactional
    public void uploadAvatar(String userId, MultipartFile file) {
        summary(userId); // 404 si la cuenta no existe

        if (file.isEmpty() || file.getSize() > MAX_AVATAR_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Escolle unha foto de ata 2 MB");
        }
        try {
            byte[] image = file.getBytes();
            avatars.store(userId, imageMediaType(image), image);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A foto non é válida", e);
        }
    }

    @Transactional
    public void deleteAvatar(String userId) {
        avatars.deleteById(userId);
    }

    private String imageMediaType(byte[] image) throws IOException {
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(image))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw invalidFormat();
            }
            var reader = readers.next();
            try {
                String mediaType = switch (reader.getFormatName().toLowerCase(Locale.ROOT)) {
                    case "jpeg" -> MediaType.IMAGE_JPEG_VALUE;
                    case "png" -> MediaType.IMAGE_PNG_VALUE;
                    default -> throw invalidFormat();
                };
                reader.setInput(stream);
                if (reader.getWidth(0) > MAX_AVATAR_DIMENSION || reader.getHeight(0) > MAX_AVATAR_DIMENSION) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tamaño máximo da foto: 2048 × 2048 píxeles");
                }
                // Decodifica la imagen entera (ya acotada en tamaño) para rechazar ficheros truncados o corruptos.
                reader.read(0);
                return mediaType;
            } finally {
                reader.dispose();
            }
        }
    }

    private ResponseStatusException invalidFormat() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Usa unha foto JPG ou PNG");
    }
}
