package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.exception.ValoracionNotFoundException;
import com.fasterxml.jackson.annotation.JsonView;
import gal.usc.etse.es.restdemo.model.dto.Valoracion;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.service.ValoracionService;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder;

import java.security.Principal;
import java.util.List;

/**
 * CRUD de valoraciones (reseñas de bancos).
 * - Listado paginado filtrable por banco y por usuario.
 * - @JsonView(Public) limita los datos del autor en las respuestas.
 * - Editar o borrar una valoración: solo su autor o un ADMIN.
 */
@NullMarked
@RestController
@RequestMapping("valoraciones")
@JsonView(User.Views.Public.class)
@Tag(name = "Valoracións", description = "Notas (0-10) e comentarios sobre os bancos")
public class ValoracionController {
    private final ValoracionService reviews;

    @Autowired
    public ValoracionController(ValoracionService reviews) { this.reviews = reviews; }

    // Listado paginado; benchId y userId son filtros opcionales.
    @Operation(summary = "Listar valoracións", description = "Paxinado; filtros opcionais por banco (benchId) ou autor (userId).")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<Page<Valoracion>> get(
            @RequestParam(value = "benchId", required = false) Long benchId,
            @RequestParam(value = "userId", required = false) String userId,
            @RequestParam(value = "page", required = false, defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", required = false, defaultValue = "10") @Min(1) @Max(200) int pagesize
    ) {
        return ResponseEntity.ok(reviews.getValoraciones(benchId, userId, PageRequest.of(page, pagesize)));
    }

    @Operation(summary = "Obter unha valoración")
    @GetMapping(path = "{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<Valoracion> get(@PathVariable("id") Long id) throws ValoracionNotFoundException {
        return ResponseEntity.ok(reviews.getValoracion(id));
    }

    @Operation(summary = "Valorar un banco",
            description = "Corpo mínimo: {\"benchOfReview\": {\"benchID\": 1}, \"mark\": 8, \"note\": \"...\"}. A nota é un enteiro de 0 a 10.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<Valoracion> add(@RequestBody @Valid Valoracion review, Principal principal)
            throws BenchNotFoundException, PhotoNotFoundException {
        Valoracion created = reviews.addValoracion(review, principal.getName());
        return ResponseEntity.created(MvcUriComponentsBuilder.fromMethodName(ValoracionController.class, "get", created.reviewId()).build().toUri())
                .body(created);
    }

    @Operation(summary = "Modificar unha valoración (JSON Patch)", description = "Só o autor ou un ADMIN. Pódense cambiar mark, note e date.")
    @PatchMapping(path = "{id}", consumes = "application/json-patch+json", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<Valoracion> update(@PathVariable("id") Long id, @RequestBody List<JsonPatchOperation> changes,
                                              Authentication authentication) throws ValoracionNotFoundException {
        boolean admin = authentication.getAuthorities().stream().anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()));
        return ResponseEntity.ok(reviews.updateValoracion(id, changes, authentication.getName(), admin));
    }

    // Solo el autor o un ADMIN pueden borrar una valoración.
    @Operation(summary = "Borrar unha valoración", description = "Só o autor ou un ADMIN.")
    @DeleteMapping(path = "{id}")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id, Authentication authentication) throws ValoracionNotFoundException {
        boolean admin = authentication.getAuthorities().stream().anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()));
        reviews.deleteValoracion(id, authentication.getName(), admin);
        return ResponseEntity.noContent().build();
    }
}
