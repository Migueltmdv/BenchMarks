package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.BenchCursorPage;
import gal.usc.etse.es.restdemo.repository.BenchLikeRepository;
import gal.usc.etse.es.restdemo.repository.BenchListRepository;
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
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static gal.usc.etse.es.restdemo.configuration.CacheConfiguration.BENCH_CATALOG;
import static gal.usc.etse.es.restdemo.configuration.CacheConfiguration.BENCH_DETAILS;

/**
 * Lógica de negocio de bancos: alta, consulta con filtros, edición con
 * JSON Patch, likes y borrado. El borrado es transaccional y elimina antes
 * las filas relacionadas (valoraciones, favoritos y likes) para no violar FKs.
 * Solo el propietario del banco (quien lo creó) o un ADMIN pueden editarlo o borrarlo.
 */
@Service
@NullMarked
public class BenchService {
    private final BenchRepository benches;
    private final BenchListRepository lists;
    private final BenchLikeRepository likes;
    private final PhotoRepository photos;
    private final ValoracionRepository reviews;
    private final UserRepository users;
    private final JsonMapper mapper;
    private final Validator validator;

    @Autowired
    public BenchService(BenchRepository benches, BenchListRepository lists, BenchLikeRepository likes,
                        PhotoRepository photos, ValoracionRepository reviews, UserRepository users,
                        JsonMapper mapper, Validator validator) {
        this.benches = benches;
        this.lists = lists;
        this.likes = likes;
        this.photos = photos;
        this.reviews = reviews;
        this.users = users;
        this.mapper = mapper;
        this.validator = validator;
    }

    // Alta: el cliente envía el id de una foto ya subida.
    // El usuario autenticado queda como propietario del banco.
    @Transactional
    @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    public Bench addBench(Bench bench, String userId, boolean admin) throws PhotoNotFoundException {
        gal.usc.etse.es.restdemo.model.entity.Photo photo = resolvePhoto(bench, userId, admin);
        if (photo == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Engade unha foto para dar de alta o banco");
        }
        var entity = gal.usc.etse.es.restdemo.model.entity.Bench.from(bench, photo);
        entity.setBenchID(null);
        entity.setLikes(0);
        entity.setCords(normalizeCords(bench.cords()));
        entity.setType(bench.type().strip());
        entity.setOwner(users.getReferenceById(userId));
        var saved = benches.save(entity);
        return Bench.from(saved);
    }

    // Convierte el photoID del DTO en la entidad Photo persistida. La foto tiene
    // que existir y haberla subido el propio usuario (salvo ADMIN).
    private gal.usc.etse.es.restdemo.model.entity.@Nullable Photo resolvePhoto(Bench bench, String userId, boolean admin)
            throws PhotoNotFoundException {
        if (bench.photo() == null || bench.photo().photoID() == null) return null;
        Long photoId = bench.photo().photoID();
        var photo = photos.findById(photoId).orElseThrow(() -> new PhotoNotFoundException(photoId));
        if (!admin && (photo.getUploader() == null || !userId.equals(photo.getUploader().getUserID()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Só podes usar fotos que subiches ti");
        }
        return photo;
    }

    // "42.88, -8.54" -> "42.88,-8.54"
    private static String normalizeCords(String cords) {
        return cords.replaceAll("\\s+", "");
    }

    // Listado con búsqueda libre (q), filtro por tipo o sin filtros.
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = BENCH_CATALOG, sync = true,
            condition = "#p2.pageNumber < 3 && (#p0 == null || #p0.isBlank()) && (#p1 == null || #p1.isBlank())")
    public Page<Bench> getBenches(@Nullable String type, @Nullable String q, PageRequest page) {
        if (page.getSort().equals(Sort.by(Sort.Order.desc("reviews")))) {
            return benches.findByMostReviews(
                    type == null || type.isBlank() ? "" : type,
                    q == null || q.isBlank() ? "" : q,
                    page.withSort(Sort.unsorted())
            ).map(Bench::from);
        }
        if (q != null && !q.isBlank()) {
            return benches.findByTypeContainingIgnoreCaseOrCordsContainingIgnoreCase(q, q, page).map(Bench::from);
        }
        if (type != null && !type.isBlank()) {
            return benches.findByTypeContainingIgnoreCase(type, page).map(Bench::from);
        }
        return benches.findAll(page).map(Bench::from);
    }

    @Transactional(readOnly = true)
    public BenchCursorPage getBenchesAfter(@Nullable Long cursor, int limit) {
        PageRequest request = PageRequest.of(0, limit, Sort.by("benchID"));
        var result = cursor == null ? benches.findAllBy(request) : benches.findByBenchIDGreaterThan(cursor, request);
        Slice<Bench> page = result.map(Bench::from);
        List<Bench> data = page.getContent();
        Long nextCursor = page.hasNext() ? data.getLast().benchID() : null;
        return new BenchCursorPage(data, nextCursor);
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = BENCH_DETAILS, sync = true)
    public Bench getBench(Long id) throws BenchNotFoundException {
        return benches.findById(id).map(Bench::from).orElseThrow(() -> new BenchNotFoundException(id));
    }

    // Edición parcial: entidad -> DTO -> JSON -> aplicar parche -> DTO -> validar -> entidad.
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = BENCH_DETAILS, key = "#p0"),
            @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    })
    public Bench updateBench(Long id, List<JsonPatchOperation> changes, String userId, boolean admin)
            throws BenchNotFoundException, PhotoNotFoundException {
        var current = lockBench(id);
        checkOwner(current, userId, admin, "Só quen creou o banco ou un administrador poden editalo");
        Bench bench = Bench.from(current);
        JsonNode patched = JsonPatch.apply(changes, mapper.convertValue(bench, JsonNode.class));
        Bench updated = mapper.convertValue(patched, Bench.class);
        var violations = validator.validate(updated);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        current.setType(updated.type().strip());
        current.setCords(normalizeCords(updated.cords()));
        Long currentPhotoId = current.getPhoto() == null ? null : current.getPhoto().getPhotoID();
        if (updated.photo() != null && updated.photo().photoID() != null && !updated.photo().photoID().equals(currentPhotoId)) {
            current.setPhoto(resolvePhoto(updated, userId, admin));
        }
        return Bench.from(current);
    }

    // Like idempotente: la restricción única (bench_id, user_id) evita duplicados
    // y el contador solo sube si se insertó la fila.
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = BENCH_DETAILS, key = "#p0"),
            @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    })
    public Bench likeBench(Long id, String userId) throws BenchNotFoundException {
        var entity = lockBench(id);
        if (likes.register(id, userId) == 1) {
            entity.setLikes((entity.getLikes() == null ? 0 : entity.getLikes()) + 1);
        }
        return Bench.from(entity);
    }

    // Quitar el like también es idempotente: solo baja el contador si existía.
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = BENCH_DETAILS, key = "#p0"),
            @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    })
    public Bench unlikeBench(Long id, String userId) throws BenchNotFoundException {
        var entity = lockBench(id);
        if (likes.unregister(id, userId) == 1) {
            entity.setLikes(Math.max(0, (entity.getLikes() == null ? 0 : entity.getLikes()) - 1));
        }
        return Bench.from(entity);
    }

    @Transactional(readOnly = true)
    public List<Long> getLikedBenchIds(String userId) {
        return likes.findBenchIdsByUser(userId);
    }

    private gal.usc.etse.es.restdemo.model.entity.Bench lockBench(Long id) throws BenchNotFoundException {
        benches.lockById(id).orElseThrow(() -> new BenchNotFoundException(id));
        return benches.findById(id).orElseThrow(() -> new BenchNotFoundException(id));
    }

    private static void checkOwner(gal.usc.etse.es.restdemo.model.entity.Bench bench, String userId, boolean admin, String message) {
        if (!admin && (bench.getOwner() == null || !userId.equals(bench.getOwner().getUserID()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }

    // El modelo no tiene lados inversos con cascade, así que el borrado
    // se hace a mano y dentro de una transacción para no dejar FKs huérfanas.
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = BENCH_DETAILS, key = "#p0"),
            @CacheEvict(cacheNames = BENCH_CATALOG, allEntries = true)
    })
    public void deleteBench(Long id, String userId, boolean admin) throws BenchNotFoundException {
        var bench = lockBench(id);
        checkOwner(bench, userId, admin, "Só quen creou o banco ou un administrador poden borralo");

        // Borra primero las filas que referencian al banco para no violar las claves foráneas.
        reviews.deleteByBenchOfReview_BenchID(id);
        lists.removeBenchReferences(id);
        benches.deleteFavoritesByBenchId(id);
        benches.deleteLikesByBenchId(id);
        benches.delete(bench);
    }
}
