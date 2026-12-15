package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.configuration.CacheConfiguration;
import gal.usc.etse.es.restdemo.event.ReviewChangedEvent;
import gal.usc.etse.es.restdemo.event.ReviewCreatedEvent;
import gal.usc.etse.es.restdemo.event.ReviewDeletedEvent;
import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.DuplicateReviewException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.exception.ValoracionNotFoundException;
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
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.ExampleMatcher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Casos de uso de las valoraciones: alta, listado filtrado, consulta, edición con JSON Patch y borrado.
 * <ul>
 *   <li>Cada usuario valora un banco una sola vez: la segunda vez, 409 con el id de la existente.</li>
 *   <li>Solo el autor o un administrador editan o borran una valoración.</li>
 *   <li>La media del banco no se toca aquí: se publica un ReviewEvent y RatingUpdater la recalcula tras el
 *       commit. Así la petición no espera al agregado y un rollback no deja medias a medio cambiar.</li>
 * </ul>
 */
@Service
@NullMarked
@Transactional(readOnly = true)
public class ValoracionService {
    /** Rutas que un JSON Patch puede modificar; autor, banco, fecha e id los fija el servidor. */
    public static final Set<String> PATCHABLE_PATHS = Set.of("/mark", "/note", "/photo", "/photo/photoID");

    private final ValoracionRepository reviews;
    private final UserRepository users;
    private final BenchRepository benches;
    private final PhotoRepository photos;
    private final JsonMapper mapper;
    private final Validator validator;
    private final ApplicationEventPublisher events;

    public ValoracionService(ValoracionRepository reviews, UserRepository users, BenchRepository benches,
                             PhotoRepository photos, JsonMapper mapper, Validator validator,
                             ApplicationEventPublisher events) {
        this.reviews = reviews;
        this.users = users;
        this.benches = benches;
        this.photos = photos;
        this.mapper = mapper;
        this.validator = validator;
        this.events = events;
    }

    /**
     * Crea la valoración de {@code userId}. La fecha la pone el servidor y la foto, opcional, tiene que
     * estar ya subida por el propio autor. El catálogo se invalida porque puede ordenarse por número de
     * valoraciones (sort=-reviews).
     */
    @Transactional
    @CacheEvict(cacheNames = CacheConfiguration.BENCH_CATALOG, allEntries = true)
    public Valoracion addValoracion(Valoracion dto, String userId)
            throws BenchNotFoundException, PhotoNotFoundException, DuplicateReviewException {
        User reviewer = users.findByUserID(userId).orElseThrow();
        Long benchId = dto.benchOfReview().benchID();
        Bench bench = benches.findById(benchId).orElseThrow(() -> new BenchNotFoundException(benchId));
        var existing = reviews.findIdByReviewerAndBench(userId, benchId);
        if (existing.isPresent()) {
            throw new DuplicateReviewException(existing.get());
        }
        var saved = reviews.save(new gal.usc.etse.es.restdemo.model.entity.Valoracion(
                null, reviewer, bench, resolvePhoto(dto, userId), LocalDate.now(), dto.mark(), normalizeNote(dto.note())));
        events.publishEvent(new ReviewCreatedEvent(benchId, saved.getReviewId(), saved.getMark(), userId));
        return Valoracion.from(saved);
    }

    /**
     * Listado con filtros combinables por banco y por autor mediante Query by Example: los campos del
     * ejemplo que quedan a null no filtran. Los tipos primitivos o con valor inicial de la entidad
     * (likes y reviewCount del banco) sí filtrarían, así que se ignoran expresamente.
     */
    public Page<Valoracion> getValoraciones(@Nullable Long benchId, @Nullable String userId, PageRequest page) {
        var probe = new gal.usc.etse.es.restdemo.model.entity.Valoracion();
        if (benchId != null) probe.setBenchOfReview(new Bench().setBenchID(benchId));
        if (userId != null && !userId.isBlank()) probe.setReviewer(new User().setUserID(userId.strip()));
        ExampleMatcher matcher = ExampleMatcher.matching()
                .withIgnorePaths("benchOfReview.likes", "benchOfReview.reviewCount");
        return reviews.findAll(Example.of(probe, matcher), page).map(Valoracion::from);
    }

    public Valoracion getValoracion(Long id) throws ValoracionNotFoundException {
        return reviews.findById(id).map(Valoracion::from).orElseThrow(() -> new ValoracionNotFoundException(id));
    }

    /**
     * PATCH sobre la nota, el comentario y la foto; el resultado se valida igual que en el alta y un
     * 'remove' de un campo opcional lo deja a null. {@code precondition} recibe el estado actual antes de
     * aplicar el parche (If-Match → 412).
     */
    @Transactional
    public Valoracion updateValoracion(Long id, List<JsonPatchOperation> changes, String userId, boolean admin,
                                       Consumer<Valoracion> precondition)
            throws ValoracionNotFoundException, PhotoNotFoundException {
        var entity = reviews.findById(id).orElseThrow(() -> new ValoracionNotFoundException(id));
        Ownership.require(entity.getReviewer(), userId, admin, "Só o autor ou un administrador poden editar esta valoración");
        Valoracion review = Valoracion.from(entity);
        precondition.accept(review);
        JsonNode patched = JsonPatch.apply(changes, mapper.convertValue(review, JsonNode.class), PATCHABLE_PATHS);
        Valoracion updated = mapper.convertValue(patched, Valoracion.class);
        var violations = validator.validate(updated);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        entity.setMark(updated.mark());
        entity.setNote(normalizeNote(updated.note()));
        Long currentPhotoId = entity.getPhoto() == null ? null : entity.getPhoto().getPhotoID();
        Long newPhotoId = updated.photo() == null ? null : updated.photo().photoID();
        if (newPhotoId == null) {
            entity.setPhoto(null);
        } else if (!newPhotoId.equals(currentPhotoId)) {
            // La foto tiene que ser del autor, aunque quien edite sea un administrador.
            entity.setPhoto(resolvePhoto(updated, entity.getReviewer().getUserID()));
        }
        events.publishEvent(new ReviewChangedEvent(entity.getBenchOfReview().getBenchID(), id, entity.getMark(), userId));
        return Valoracion.from(entity);
    }

    @Transactional
    @CacheEvict(cacheNames = CacheConfiguration.BENCH_CATALOG, allEntries = true)
    public void deleteValoracion(Long id, String userId, boolean admin) throws ValoracionNotFoundException {
        var entity = reviews.findById(id).orElseThrow(() -> new ValoracionNotFoundException(id));
        Ownership.require(entity.getReviewer(), userId, admin, "Só o autor ou un administrador poden borrar esta valoración");
        reviews.delete(entity);
        events.publishEvent(new ReviewDeletedEvent(entity.getBenchOfReview().getBenchID(), id, userId));
    }

    /** Foto opcional; si llega, tiene que existir y haberla subido {@code authorId}. */
    private @Nullable Photo resolvePhoto(Valoracion dto, String authorId) throws PhotoNotFoundException {
        if (dto.photo() == null) return null;
        Long photoId = dto.photo().photoID();
        Photo photo = photos.findById(photoId).orElseThrow(() -> new PhotoNotFoundException(photoId));
        Ownership.require(photo.getUploader(), authorId, false, "Só podes usar fotos que subiches ti");
        return photo;
    }

    private static @Nullable String normalizeNote(@Nullable String note) {
        return note == null || note.isBlank() ? null : note.strip();
    }
}
