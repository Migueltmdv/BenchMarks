package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.event.BenchCreatedEvent;
import gal.usc.etse.es.restdemo.event.BenchLikedEvent;
import gal.usc.etse.es.restdemo.event.BenchUnlikedEvent;
import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.GeoPoint;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.BenchCursorPage;
import gal.usc.etse.es.restdemo.model.dto.BenchFilter;
import gal.usc.etse.es.restdemo.model.entity.Photo;
import gal.usc.etse.es.restdemo.repository.BenchLikeRepository;
import gal.usc.etse.es.restdemo.repository.BenchListRepository;
import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.restdemo.repository.BenchSpecifications;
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
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static gal.usc.etse.es.restdemo.configuration.CacheConfiguration.BENCH_CATALOG;
import static gal.usc.etse.es.restdemo.configuration.CacheConfiguration.BENCH_DETAILS;

/**
 * Casos de uso de los bancos: alta, catálogo con filtros, edición con JSON Patch, «me gusta» y borrado.
 * <ul>
 *   <li>Transacciones: la clase es {@code readOnly} y cada escritura declara su {@code @Transactional}.</li>
 *   <li>Cachés: el detalle (benchDetails) y las primeras páginas del catálogo sin filtros (benchCatalog).
 *       El CacheManager es transaccional, así que los {@code @CacheEvict} se aplican tras el commit: otra
 *       petición no puede volver a cachear el estado antiguo mientras la transacción sigue abierta.</li>
 *   <li>Concurrencia: las escrituras bloquean la fila del banco antes de leerla ({@link #lockBench}), de modo
 *       que dos «me gusta» o dos PATCH simultáneos no se pisan y el If-Match se comprueba sobre el estado real.</li>
 *   <li>Eventos: el servicio publica lo que ha pasado (BenchCreatedEvent, BenchLikedEvent...) y no sabe quién
 *       escucha; los listeners solo reciben el evento si la transacción hace commit.</li>
 * </ul>
 */
@Service
@NullMarked
@Transactional(readOnly = true)
public class BenchService {
    /** Rutas que un JSON Patch puede modificar; el resto (benchID, likes, owner...) las pone el servidor. */
    public static final Set<String> PATCHABLE_PATHS = Set.of("/type", "/cords", "/photo", "/photo/photoID");

    private final BenchRepository benches;
    private final BenchListRepository lists;
    private final BenchLikeRepository likes;
    private final PhotoRepository photos;
    private final ValoracionRepository reviews;
    private final UserRepository users;
    private final JsonMapper mapper;
    private final Validator validator;
    private final ApplicationEventPublisher events;

    public BenchService(BenchRepository benches, BenchListRepository lists, BenchLikeRepository likes,
                        PhotoRepository photos, ValoracionRepository reviews, UserRepository users,
                        JsonMapper mapper, Validator validator, ApplicationEventPublisher events) {
        this.benches = benches;
        this.lists = lists;
        this.likes = likes;
        this.photos = photos;
        this.reviews = reviews;
        this.users = users;
        this.mapper = mapper;
        this.validator = validator;
        this.events = events;
    }

    /**
     * Da de alta un banco con una foto ya subida; quien lo crea queda como propietario.
     * {@code admin} indica si puede usar fotos que subió otra persona.
     */
    @Transactional
    @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    public Bench addBench(Bench bench, String userId, boolean admin) throws PhotoNotFoundException {
        var entity = new gal.usc.etse.es.restdemo.model.entity.Bench(GeoPoint.normalize(bench.cords()),
                bench.type().strip(), resolvePhoto(bench, userId, admin), users.getReferenceById(userId));
        var saved = benches.save(entity);
        events.publishEvent(new BenchCreatedEvent(saved.getBenchID(), saved.getType(), userId));
        return Bench.from(saved);
    }

    /**
     * Catálogo con filtros combinables (Specifications). La ordenación va también en la Specification
     * porque admite "reviews" (número de valoraciones), que no es una columna. Solo se cachean las tres
     * primeras páginas sin filtros, que son las que pide la portada.
     */
    @Cacheable(cacheNames = BENCH_CATALOG, sync = true, condition = "#p1.pageNumber < 3 && #p0.isEmpty()")
    public Page<Bench> getBenches(BenchFilter filter, PageRequest page) {
        var spec = BenchSpecifications.matching(filter).and(BenchSpecifications.orderedBy(page.getSort()));
        return benches.findAll(spec, page.withSort(Sort.unsorted())).map(Bench::from);
    }

    /**
     * Paginación por cursor: los bancos con benchID mayor que {@code cursor}. Con un Slice no se hace la
     * consulta de recuento, y el siguiente cursor es el id del último elemento si hay más.
     */
    public BenchCursorPage getBenchesAfter(@Nullable Long cursor, int limit) {
        PageRequest request = PageRequest.of(0, limit, Sort.by("benchID"));
        var result = cursor == null ? benches.findAllBy(request) : benches.findByBenchIDGreaterThan(cursor, request);
        Slice<Bench> page = result.map(Bench::from);
        List<Bench> data = page.getContent();
        Long nextCursor = page.hasNext() ? data.getLast().benchID() : null;
        return new BenchCursorPage(data, nextCursor);
    }

    @Cacheable(cacheNames = BENCH_DETAILS, sync = true)
    public Bench getBench(Long id) throws BenchNotFoundException {
        return benches.findById(id).map(Bench::from).orElseThrow(() -> new BenchNotFoundException(id));
    }

    /**
     * Edición parcial: entidad → DTO → JSON → parche → DTO → validación → entidad.
     * {@code precondition} recibe el estado actual con la fila ya bloqueada; el controlador comprueba ahí
     * el If-Match (412 si otro cliente lo cambió) sin carreras entre la comprobación y la escritura.
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = BENCH_DETAILS, key = "#p0"),
            @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    })
    public Bench updateBench(Long id, List<JsonPatchOperation> changes, String userId, boolean admin,
                             Consumer<Bench> precondition)
            throws BenchNotFoundException, PhotoNotFoundException {
        var current = lockBench(id);
        Ownership.require(current.getOwner(), userId, admin, "Só quen creou o banco ou un administrador poden editalo");
        Bench bench = Bench.from(current);
        precondition.accept(bench);
        JsonNode patched = JsonPatch.apply(changes, mapper.convertValue(bench, JsonNode.class), PATCHABLE_PATHS);
        Bench updated = mapper.convertValue(patched, Bench.class);
        // Mismas restricciones que en el alta: la foto sigue siendo obligatoria.
        var violations = validator.validate(updated);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        current.setType(updated.type().strip());
        current.setCords(GeoPoint.normalize(updated.cords()));
        Long currentPhotoId = current.getPhoto() == null ? null : current.getPhoto().getPhotoID();
        if (!updated.photo().photoID().equals(currentPhotoId)) {
            current.setPhoto(resolvePhoto(updated, userId, admin));
        }
        return Bench.from(current);
    }

    /**
     * «Me gusta» idempotente: la restricción única (bench_id, user_id) evita el duplicado y el contador
     * solo sube, y el evento solo se publica, si de verdad se insertó la fila.
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = BENCH_DETAILS, key = "#p0"),
            @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    })
    public Bench likeBench(Long id, String userId) throws BenchNotFoundException {
        var bench = lockBench(id);
        if (likes.register(id, userId) == 1) {
            events.publishEvent(new BenchLikedEvent(id, bench.addLike(), userId));
        }
        return Bench.from(bench);
    }

    /** Quitar el «me gusta» también es idempotente: el contador solo baja si el voto existía. */
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = BENCH_DETAILS, key = "#p0"),
            @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    })
    public Bench unlikeBench(Long id, String userId) throws BenchNotFoundException {
        var bench = lockBench(id);
        if (likes.unregister(id, userId) == 1) {
            events.publishEvent(new BenchUnlikedEvent(id, bench.removeLike(), userId));
        }
        return Bench.from(bench);
    }

    public List<Long> getLikedBenchIds(String userId) {
        return likes.findBenchIdsByUser(userId);
    }

    /**
     * Borra el banco. El modelo no tiene lados inversos con cascade, así que primero se borran a mano,
     * en la misma transacción, las filas que lo referencian. La foto se conserva: es un recurso de
     * /photos y puede seguir en uso.
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = BENCH_DETAILS, key = "#p0"),
            @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    })
    public void deleteBench(Long id, String userId, boolean admin, Consumer<Bench> precondition) throws BenchNotFoundException {
        var bench = lockBench(id);
        Ownership.require(bench.getOwner(), userId, admin, "Só quen creou o banco ou un administrador poden borralo");
        precondition.accept(Bench.from(bench));

        reviews.deleteByBenchOfReview_BenchID(id);
        lists.removeBenchReferences(id);
        benches.deleteFavoritesByBenchId(id);
        benches.deleteLikesByBenchId(id);
        benches.delete(bench);
    }

    /**
     * SELECT ... FOR UPDATE sobre la fila y después la carga normal con su @EntityGraph. Se hace en dos
     * pasos porque el bloqueo no puede ir en la misma consulta que el LEFT JOIN de la foto.
     */
    private gal.usc.etse.es.restdemo.model.entity.Bench lockBench(Long id) throws BenchNotFoundException {
        benches.lockById(id).orElseThrow(() -> new BenchNotFoundException(id));
        return benches.findById(id).orElseThrow(() -> new BenchNotFoundException(id));
    }

    /** La foto tiene que existir y haberla subido el propio usuario, salvo para un administrador. */
    private Photo resolvePhoto(Bench bench, String userId, boolean admin) throws PhotoNotFoundException {
        Long photoId = bench.photo().photoID();
        Photo photo = photos.findById(photoId).orElseThrow(() -> new PhotoNotFoundException(photoId));
        Ownership.require(photo.getUploader(), userId, admin, "Só podes usar fotos que subiches ti");
        return photo;
    }
}
