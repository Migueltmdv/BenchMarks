package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.configuration.CacheConfiguration;
import gal.usc.etse.es.restdemo.exception.ValoracionNotFoundException;
import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Valoracion;
import gal.usc.etse.es.restdemo.model.entity.Bench;
import gal.usc.etse.es.restdemo.model.entity.Photo;
import gal.usc.etse.es.restdemo.model.entity.User;
import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.restdemo.repository.PhotoRepository;
import gal.usc.etse.es.restdemo.repository.UserRepository;
import gal.usc.etse.es.restdemo.repository.ValoracionRepository;
import gal.usc.etse.es.utils.patch.JsonPatch;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;

/**
 * Lógica de negocio de valoraciones: alta (resolviendo usuario, banco y foto),
 * listados filtrados, consulta, edición con JSON Patch y borrado.
 * Solo el autor de la valoración o un ADMIN pueden editarla o borrarla.
 */
@Service
@NullMarked
public class ValoracionService {
    private final ValoracionRepository reviews;
    private final UserRepository users;
    private final BenchRepository benches;
    private final PhotoRepository photos;
    private final JsonMapper mapper;
    private final Validator validator;

    @Autowired
    public ValoracionService(ValoracionRepository reviews, UserRepository users, BenchRepository benches, PhotoRepository photos,
                             JsonMapper mapper, Validator validator) {
        this.reviews = reviews;
        this.users = users;
        this.benches = benches;
        this.photos = photos;
        this.mapper = mapper;
        this.validator = validator;
    }

    // Alta: resuelve el autor, el banco (404 si no existe) y la foto opcional,
    // que tiene que estar ya subida con POST /photos por el propio usuario.
    @Transactional
    @CacheEvict(cacheNames = CacheConfiguration.BENCH_CATALOG, allEntries = true)
    public Valoracion addValoracion(Valoracion dto, String userId) throws BenchNotFoundException, PhotoNotFoundException {
        User reviewer = users.findByUserID(userId).orElseThrow();
        Long benchId = dto.benchOfReview().benchID();
        Bench bench = benches.findById(benchId).orElseThrow(() -> new BenchNotFoundException(benchId));
        Photo photo = null;
        if (dto.photo() != null) {
            Long photoId = dto.photo().photoID();
            if (photoId == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sube antes a foto con POST /photos e envía o seu photoID");
            }
            photo = photos.findById(photoId).orElseThrow(() -> new PhotoNotFoundException(photoId));
            if (photo.getUploader() == null || !userId.equals(photo.getUploader().getUserID())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Só podes usar fotos que subiches ti");
            }
        }
        gal.usc.etse.es.restdemo.model.entity.Valoracion entity = new gal.usc.etse.es.restdemo.model.entity.Valoracion(
                null,
                reviewer,
                bench,
                photo,
                dto.date() == null ? LocalDate.now() : dto.date(),
                dto.mark(),
                dto.note() == null || dto.note().isBlank() ? null : dto.note().strip()
        );
        return Valoracion.from(reviews.save(entity));
    }

    // Listado filtrable por banco o por autor; si no hay filtro, devuelve todo.
    @Transactional(readOnly = true)
    public Page<Valoracion> getValoraciones(@Nullable Long benchId, @Nullable String userId, PageRequest page) {
        if (benchId != null) return reviews.findByBenchOfReview_BenchID(benchId, page).map(Valoracion::from);
        if (userId != null && !userId.isBlank()) return reviews.findByReviewer_UserID(userId, page).map(Valoracion::from);
        return reviews.findAll(page).map(Valoracion::from);
    }

    @Transactional(readOnly = true)
    public Valoracion getValoracion(Long id) throws ValoracionNotFoundException {
        return reviews.findById(id).map(Valoracion::from).orElseThrow(() -> new ValoracionNotFoundException(id));
    }

    // PATCH: solo se permite modificar nota, comentario y fecha; el resultado se valida.
    @Transactional
    public Valoracion updateValoracion(Long id, List<JsonPatchOperation> changes, String userId, boolean admin) throws ValoracionNotFoundException {
        var entity = reviews.findById(id).orElseThrow(() -> new ValoracionNotFoundException(id));
        checkAuthor(entity, userId, admin, "Só o autor ou un administrador poden editar esta valoración");
        Valoracion review = Valoracion.from(entity);
        JsonNode patched = JsonPatch.apply(changes, mapper.convertValue(review, JsonNode.class));
        Valoracion updated = mapper.convertValue(patched, Valoracion.class);
        var violations = validator.validate(updated);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        if (updated.mark() != null) entity.setMark(updated.mark());
        entity.setNote(updated.note() == null || updated.note().isBlank() ? null : updated.note().strip());
        if (updated.date() != null) entity.setDate(updated.date());
        return Valoracion.from(entity);
    }

    @Transactional
    @CacheEvict(cacheNames = CacheConfiguration.BENCH_CATALOG, allEntries = true)
    public void deleteValoracion(Long id, String userId, boolean admin) throws ValoracionNotFoundException {
        var entity = reviews.findById(id).orElseThrow(() -> new ValoracionNotFoundException(id));
        checkAuthor(entity, userId, admin, "Só o autor ou un administrador poden borrar esta valoración");
        reviews.delete(entity);
    }

    private static void checkAuthor(gal.usc.etse.es.restdemo.model.entity.Valoracion review, String userId, boolean admin, String message) {
        if (!admin && !userId.equals(review.getReviewer().getUserID())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }
}
