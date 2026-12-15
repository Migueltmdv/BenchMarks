package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Photo;
import gal.usc.etse.es.restdemo.model.dto.PhotoUpload;
import gal.usc.etse.es.restdemo.model.entity.PhotoImage;
import gal.usc.etse.es.restdemo.model.entity.User;
import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.restdemo.repository.PhotoImageRepository;
import gal.usc.etse.es.restdemo.repository.PhotoRepository;
import gal.usc.etse.es.restdemo.repository.UserRepository;
import gal.usc.etse.es.restdemo.repository.ValoracionRepository;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Iterator;

/**
 * Casos de uso de las fotos. Las fotos son recursos independientes: se suben una vez y los bancos y las
 * valoraciones las referencian por su id.
 * <ul>
 *   <li>El tipo, la resolución y el tamaño se calculan de los bytes, no de lo que diga el cliente. Por eso
 *       no hay PATCH: para cambiar una foto se sube otra.</li>
 *   <li>Solo se aceptan JPEG y PNG reales de hasta 2 MB y 4096 px por lado. Una imagen con otro formato
 *       responde 422 y no 415: el Content-Type de la petición (application/json) sí es válido; lo que no
 *       se puede procesar es el contenido del campo data.</li>
 *   <li>Los metadatos y los bytes están en la misma fila, pero en entidades distintas (Photo y PhotoImage)
 *       para que los listados nunca carguen las imágenes.</li>
 * </ul>
 */
@Service
@NullMarked
@Transactional(readOnly = true)
public class PhotoService {
    public static final int MAX_PHOTO_BYTES = 2 * 1024 * 1024;
    public static final int MAX_PHOTO_DIMENSION = 4096;

    private final PhotoRepository photos;
    private final BenchRepository benches;
    private final ValoracionRepository reviews;
    private final PhotoImageRepository images;
    private final UserRepository users;

    public PhotoService(PhotoRepository photos, BenchRepository benches, ValoracionRepository reviews,
                        PhotoImageRepository images, UserRepository users) {
        this.photos = photos;
        this.benches = benches;
        this.reviews = reviews;
        this.images = images;
        this.users = users;
    }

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

        User uploader = users.getReferenceById(userId);
        var saved = photos.save(new gal.usc.etse.es.restdemo.model.entity.Photo(
                dimensions[0] + "x" + dimensions[1], imageData.length, type.toString(), uploader));
        images.storeImage(saved.getPhotoID(), imageData);
        return Photo.from(saved);
    }

    public Page<Photo> getPhotos(PageRequest page) {
        return photos.findAll(page).map(Photo::from);
    }

    /** Solo metadatos; los bytes se piden aparte con {@link #getImage}. */
    public Photo getPhoto(Long id) throws PhotoNotFoundException {
        return Photo.from(photos.findById(id).orElseThrow(() -> new PhotoNotFoundException(id)));
    }

    public PhotoImage getImage(Long id) throws PhotoNotFoundException {
        return images.findById(id).orElseThrow(() -> new PhotoNotFoundException(id));
    }

    /** Solo quien la subió o un administrador. Una foto que todavía usa un banco o una valoración no se borra (409). */
    @Transactional
    public void deletePhoto(Long id, String userId, boolean admin) throws PhotoNotFoundException {
        var photo = photos.findById(id).orElseThrow(() -> new PhotoNotFoundException(id));
        Ownership.require(photo.getUploader(), userId, admin, "Só quen subiu a foto ou un administrador poden borrala");
        if (benches.existsByPhoto_PhotoID(id) || reviews.existsByPhoto_PhotoID(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A foto está en uso nun banco ou nunha valoración");
        }
        photos.delete(photo);
    }

    /** Acepta Base64 puro o una data URL ("data:image/jpeg;base64,..."). */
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

    /** Tipo real según la firma del fichero: JPEG (FF D8 FF) o PNG (89 50 4E 47 0D 0A 1A 0A). */
    static MediaType detectType(byte[] bytes) {
        if (bytes.length > 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return MediaType.IMAGE_JPEG;
        }
        if (bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return MediaType.IMAGE_PNG;
        }
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Só se admiten fotos JPEG ou PNG");
    }

    /** Lee solo la cabecera de la imagen, sin decodificar los píxeles, para obtener ancho y alto. */
    private static int[] dimensions(byte[] bytes) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw invalidImage();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw invalidImage();
                }
                if (width > MAX_PHOTO_DIMENSION || height > MAX_PHOTO_DIMENSION) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A foto non pode superar os 4096 × 4096 píxeles");
                }
                return new int[]{width, height};
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw invalidImage();
        }
    }

    private static ResponseStatusException invalidImage() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "O ficheiro non é unha imaxe válida");
    }
}
