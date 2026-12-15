package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.BenchCursorPage;
import gal.usc.etse.es.restdemo.service.BenchService;
import gal.usc.etse.es.restdemo.service.UserService;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.util.DigestUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.security.Principal;
import java.util.List;
import java.util.Set;

/**
 * CRUD de bancos y acciones sociales (like y favoritos).
 * - Listado paginado con filtros por tipo/texto y ordenación.
 * - Los favoritos y likes se resuelven con el usuario autenticado (Principal).
 * - Editar o borrar un banco: solo su propietario (quien lo creó) o un ADMIN.
 */
@NullMarked
@RestController
@RequestMapping("benches")
@Tag(name = "Bancos", description = "Alta, consulta, edición e borrado de bancos; likes e favoritos")
public class BenchController {
    private final BenchService benches;
    private final UserService userService;
    private final JsonMapper mapper;

    @Autowired
    public BenchController(BenchService benches, UserService userService, JsonMapper mapper) {
        this.benches = benches;
        this.userService = userService;
        this.mapper = mapper;
    }

    // Listado paginado. 'sort=campo' ordena ascendente y 'sort=-campo' descendente.
    @Operation(summary = "Listar bancos",
            description = "Paxinado. Filtros opcionais: type (tipo) e q (texto en tipo ou coordenadas). "
                    + "sort=campo ascendente, sort=-campo descendente; sort=-reviews ordena polos máis valorados.")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Page<Bench>> get(
            @RequestParam(value = "type", required = false) String type,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "page", required = false, defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", required = false, defaultValue = "10") @Min(1) @Max(200) int pagesize,
            @RequestParam(value = "sort", required = false, defaultValue = "") List<String> sort
    ) {
        return ResponseEntity.ok(benches.getBenches(type, q, PageRequest.of(page, pagesize,
                Sort.by(sort.stream().filter(key -> !key.isBlank())
                        .map(key -> key.startsWith("-") ? Sort.Order.desc(key.substring(1)) : Sort.Order.asc(key)).toList()))));
    }

    @Operation(summary = "Listar bancos por cursor", description = "Paxinación por cursor (benchID do último elemento recibido).")
    @GetMapping(path = "cursor", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public BenchCursorPage getWithCursor(
            @RequestParam(value = "cursor", required = false) @Nullable Long cursor,
            @RequestParam(value = "limit", defaultValue = "20") @Min(1) @Max(100) int limit
    ) {
        return benches.getBenchesAfter(cursor, limit);
    }

    // --- Favoritos del usuario autenticado (Principal = sub del JWT) ---

    @Operation(summary = "Bancos favoritos do usuario autenticado")
    @GetMapping(path = "favorites", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Set<Bench>> getFavorites(Principal principal) {
        return ResponseEntity.ok(userService.getFavoriteBenches(principal.getName()));
    }

    @Operation(summary = "Engadir un banco aos favoritos")
    @PostMapping(path = "{id}/favorite", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Void> addFavorite(@PathVariable("id") Long id, Principal principal) throws BenchNotFoundException {
        userService.addFavoriteBench(principal.getName(), id);
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "Quitar un banco dos favoritos")
    @DeleteMapping(path = "{id}/favorite")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Void> removeFavorite(@PathVariable("id") Long id, Principal principal) throws BenchNotFoundException {
        userService.removeFavoriteBench(principal.getName(), id);
        return ResponseEntity.noContent().build();
    }

    // --------------------------------------------

    @Operation(summary = "Obter un banco")
    @GetMapping(path = "{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Bench> get(@PathVariable("id") Long id) throws BenchNotFoundException {
        Bench bench = benches.getBench(id);
        String etag = DigestUtils.md5DigestAsHex(mapper.writeValueAsBytes(bench));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .varyBy(HttpHeaders.AUTHORIZATION)
                .eTag("W/\"" + etag + "\"")
                .body(bench);
    }

    @Operation(summary = "Dar de alta un banco",
            description = "cords con formato \"latitude,lonxitude\". É obrigatorio enviar photo.photoID dunha foto subida antes con POST /photos. "
                    + "Só un ADMIN pode usar unha foto subida por outra persoa. "
                    + "O usuario autenticado queda como propietario.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Bench> add(@RequestBody @Valid Bench bench, Authentication authentication) throws PhotoNotFoundException {
        Bench created = benches.addBench(bench, authentication.getName(), isAdmin(authentication));
        return ResponseEntity.created(MvcUriComponentsBuilder.fromMethodName(BenchController.class, "get", created.benchID()).build().toUri())
                .body(created);
    }

    // PATCH con JSON Patch (RFC 6902): [{ "op": "replace", "path": "/type", "value": "Metal" }]
    @Operation(summary = "Modificar un banco (JSON Patch)",
            description = "Só o propietario ou un ADMIN. Pódense cambiar type, cords e photo/photoID.")
    @PatchMapping(path = "{id}", consumes = "application/json-patch+json", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Bench> update(@PathVariable("id") Long id, @RequestBody List<JsonPatchOperation> changes,
                                        Authentication authentication) throws BenchNotFoundException, PhotoNotFoundException {
        return ResponseEntity.ok(benches.updateBench(id, changes, authentication.getName(), isAdmin(authentication)));
    }

    // Like idempotente. POST se mantiene como alias de PUT por compatibilidad.
    @Operation(summary = "Dar like a un banco", description = "Idempotente: repetir o like non suma máis. Devolve o banco co contador actualizado.")
    @RequestMapping(path = "{id}/like", method = {RequestMethod.PUT, RequestMethod.POST}, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Bench> like(@PathVariable("id") Long id, Principal principal) throws BenchNotFoundException {
        return ResponseEntity.ok(benches.likeBench(id, principal.getName()));
    }

    @Operation(summary = "Quitar o like dun banco", description = "Idempotente. Devolve o banco co contador actualizado.")
    @DeleteMapping(path = "{id}/like", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Bench> unlike(@PathVariable("id") Long id, Principal principal) throws BenchNotFoundException {
        return ResponseEntity.ok(benches.unlikeBench(id, principal.getName()));
    }

    @Operation(summary = "Identificadores dos bancos aos que o usuario deu like")
    @GetMapping(path = "liked", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public List<Long> liked(Principal principal) {
        return benches.getLikedBenchIds(principal.getName());
    }

    @Operation(summary = "Borrar un banco", description = "Só o propietario ou un ADMIN. Borra tamén as súas valoracións, likes e favoritos.")
    @DeleteMapping(path = "{id}")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id, Authentication authentication) throws BenchNotFoundException {
        benches.deleteBench(id, authentication.getName(), isAdmin(authentication));
        return ResponseEntity.noContent().build();
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream().anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()));
    }
}
