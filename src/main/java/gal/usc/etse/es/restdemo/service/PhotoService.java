package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.configuration.CacheConfiguration;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Photo;
import gal.usc.etse.es.restdemo.model.dto.PhotoUpload;
import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.restdemo.repository.PhotoRepository;
import gal.usc.etse.es.restdemo.repository.UserRepository;
import gal.usc.etse.es.restdemo.repository.ValoracionRepository;
import gal.usc.etse.es.utils.patch.JsonPatch;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;

/**
 * Lógica de negocio de fotos.
 * - addPhoto decodifica el Base64, comprueba que sea un JPEG o PNG real (por sus
 *   bytes, no por lo que diga el cliente), de hasta 2 MB y 4096 px por lado, y
 *   guarda los bytes en la BD con el usuario que la sube.
 * - getPhoto devuelve solo metadatos; getPhotoEntity se usa para el binario.
 * - updatePhoto aplica JSON Patch sobre resolución y tamaño.
 * - Solo quien subió la foto (o un ADMIN) puede modificarla o borrarla.
 */
@Service
@NullMarked
public class PhotoService {
    public static final int MAX_PHOTO_BYTES = 2 * 1024 * 1024;
    public static final int MAX_PHOTO_DIMENSION = 4096;

    private final PhotoRepository photos;
    private final BenchRepository benches;
    private final ValoracionRepository reviews;
    private final UserRepository users;
    private final JsonMapper mapper;
    private final Validator validator;

    @Autowired
    public PhotoService(PhotoRepository photos, BenchRepository benches, ValoracionRepository reviews, UserRepository users,
                        JsonMapper mapper, Validator validator) {
        this.photos = photos;
        this.benches = benches;
        this.reviews = reviews;
        this.users = users;
        this.mapper = mapper;
        this.validator = validator;
    }

    // Alta: valida la imagen y calcula sus metadatos a partir de los bytes.
    @Transactional
    public Photo addPhoto(PhotoUpload upload, String userId) {
        byte[] imageData = decode(upload.data());
        if (imageData.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A imaxe está baleira");
        }
        if (imageData.length > MAX_PHOTO_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "A foto non pode superar os 2 MB");
        }
        MediaType type = detectType(imageData);
        int[] dimensions = dimensions(imageData);

        gal.usc.etse.es.restdemo.model.entity.Photo entity = new gal.usc.etse.es.restdemo.model.entity.Photo();
        entity.setResolution(dimensions[0] + "x" + dimensions[1]);
        entity.setSize((long) imageData.length);
        entity.setContentType(type.toString());
        entity.setImageData(imageData);
        entity.setUploader(users.getReferenceById(userId));
        return Photo.from(photos.save(entity));
    }

    // Acepta tanto Base64 puro como una data URL ("data:image/jpeg;base64,...").
    private static byte[] decode(String data) {
        String base64 = data.strip();
        int comma = base64.indexOf(',');
        if (base64.startsWith("data:") && comma >= 0) base64 = base64.substring(comma + 1);
        try {
            return Base64.getDecoder().decode(base64.replaceAll("\\s", ""));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A imaxe non está codificada en Base64 válido");
        }
    }

    // Tipo real según los "magic bytes": solo JPEG (FF D8 FF) y PNG (89 50 4E 47 0D 0A 1A 0A).
    static MediaType detectType(byte[] bytes) {
        if (bytes.length > 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return MediaType.IMAGE_JPEG;
        }
        if (bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return MediaType.IMAGE_PNG;
        }
        throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Só se admiten fotos JPEG ou PNG");
    }

    // Lee solo la cabecera de la imagen (sin decodificar los píxeles) para obtener ancho y alto.
    private static int[] dimensions(byte[] bytes) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O ficheiro non é unha imaxe válida");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O ficheiro non é unha imaxe válida");
                }
                if (width > MAX_PHOTO_DIMENSION || height > MAX_PHOTO_DIMENSION) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A foto non pode superar os 4096 × 4096 píxeles");
                }
                return new int[]{width, height};
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O ficheiro non é unha imaxe válida");
        }
    }

    @Transactional(readOnly = true)
    public Page<Photo> getPhotos(PageRequest page) {
        return photos.findAll(page).map(Photo::from);
    }

    @Transactional(readOnly = true)
    public Photo getPhoto(Long id) throws PhotoNotFoundException {
        return Photo.from(getPhotoEntity(id));
    }

    // Devuelve la entidad completa (incluidos los bytes) para /photos/{id}/image.
    @Transactional(readOnly = true)
    public gal.usc.etse.es.restdemo.model.entity.Photo getPhotoEntity(Long id) throws PhotoNotFoundException {
        return photos.findById(id).orElseThrow(() -> new PhotoNotFoundException(id));
    }

    @Transactional
    @CacheEvict(cacheNames = {CacheConfiguration.BENCH_DETAILS, CacheConfiguration.BENCH_CATALOG}, allEntries = true)
    public Photo updatePhoto(Long id, List<JsonPatchOperation> changes, String userId, boolean admin) throws PhotoNotFoundException {
        gal.usc.etse.es.restdemo.model.entity.Photo entity = photos.findById(id).orElseThrow(() -> new PhotoNotFoundException(id));
        checkUploader(entity, userId, admin, "Só quen subiu a foto ou un administrador poden editala");
        JsonNode patched = JsonPatch.apply(changes, mapper.convertValue(Photo.from(entity), JsonNode.class));
        Photo updated = mapper.convertValue(patched, Photo.class);
        var violations = validator.validate(updated);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        entity.setResolution(updated.resolution()).setSize(updated.size());
        return Photo.from(entity);
    }

    // No se borra una foto que sigue usando un banco o una valoración (409).
    @Transactional
    public void deletePhoto(Long id, String userId, boolean admin) throws PhotoNotFoundException {
        gal.usc.etse.es.restdemo.model.entity.Photo entity = photos.findById(id).orElseThrow(() -> new PhotoNotFoundException(id));
        checkUploader(entity, userId, admin, "Só quen subiu a foto ou un administrador poden borrala");
        if (benches.existsByPhoto_PhotoID(id) || reviews.existsByPhoto_PhotoID(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A foto está en uso nun banco ou nunha valoración");
        }
        photos.delete(entity);
    }

    private static void checkUploader(gal.usc.etse.es.restdemo.model.entity.Photo photo, String userId, boolean admin, String message) {
        if (!admin && (photo.getUploader() == null || !userId.equals(photo.getUploader().getUserID()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }
}
