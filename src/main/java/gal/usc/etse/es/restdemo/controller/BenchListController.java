package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.BenchListView;
import gal.usc.etse.es.restdemo.service.BenchListService;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping(path = "/bench-lists", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("hasAnyRole('USER','ADMIN')")
@Tag(name = "Listas", description = "Listas de bancos propias, públicas e gardadas")
public class BenchListController {
    private final BenchListService lists;

    public BenchListController(BenchListService lists) {
        this.lists = lists;
    }

    @Operation(summary = "As miñas listas")
    @GetMapping("/mine")
    public List<BenchListView> own(Principal principal) {
        return lists.own(principal.getName());
    }

    @Operation(summary = "Listas públicas gardadas")
    @GetMapping("/saved")
    public List<BenchListView> saved(Principal principal) {
        return lists.saved(principal.getName());
    }

    @Operation(summary = "Listas públicas")
    @GetMapping("/public")
    public List<BenchListView> publicLists() {
        return lists.publicLists();
    }

    @Operation(summary = "Paxinar as listas propias e gardadas ou as listas públicas")
    @GetMapping("/page")
    public Page<BenchListService.ListEntry> page(
            @RequestParam(defaultValue = "public") @Pattern(regexp = "mine|public") String scope,
            @RequestParam(defaultValue = "recent") @Pattern(regexp = "recent|saved") String sort,
            @RequestParam(value = "q", defaultValue = "") @Size(max = 100) String text,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "6") @Min(1) @Max(50) int size,
            Principal principal) {
        return lists.page(principal.getName(), scope.equals("mine"), sort.equals("saved"), text, PageRequest.of(page, size));
    }

    @Operation(summary = "Obter unha lista", description = "Só se é pública ou propia.")
    @GetMapping("/{id}")
    public BenchListView get(@PathVariable("id") Long id, Principal principal) {
        return lists.get(id, principal.getName());
    }

    @Operation(summary = "Crear unha lista", description = "Opcionalmente cun primeiro banco (benchId).")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<BenchListView> create(@Valid @RequestBody CreateList body, Principal principal)
            throws BenchNotFoundException {
        BenchListView created = lists.create(principal.getName(), body.name(), Boolean.TRUE.equals(body.publicList()), body.benchId());
        var location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "Renomear ou cambiar a visibilidade (JSON Patch)", description = "Só /name e /publicList.")
    @PatchMapping(path = "/{id}", consumes = "application/json-patch+json")
    public BenchListView patch(@PathVariable("id") Long id, @RequestBody List<JsonPatchOperation> operations, Principal principal) {
        return lists.patch(id, principal.getName(), operations);
    }

    @Operation(summary = "Borrar unha lista propia")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id, Principal principal) {
        lists.delete(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Engadir un banco a unha lista propia", description = "Idempotente.")
    @PutMapping("/{id}/benches/{benchId}")
    public ResponseEntity<Void> addBench(@PathVariable("id") Long id, @PathVariable("benchId") Long benchId, Principal principal)
            throws BenchNotFoundException {
        lists.addBench(id, principal.getName(), benchId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Quitar un banco dunha lista propia")
    @DeleteMapping("/{id}/benches/{benchId}")
    public ResponseEntity<Void> removeBench(@PathVariable("id") Long id, @PathVariable("benchId") Long benchId, Principal principal) {
        lists.removeBench(id, principal.getName(), benchId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Gardar unha lista pública allea")
    @PutMapping("/{id}/saved")
    public ResponseEntity<Void> save(@PathVariable("id") Long id, Principal principal) {
        lists.savePublic(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Deixar de gardar unha lista")
    @DeleteMapping("/{id}/saved")
    public ResponseEntity<Void> unsave(@PathVariable("id") Long id, Principal principal) {
        lists.unsave(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    public record CreateList(@NotBlank(message = "Indica un nome para a lista") @Size(max = 100, message = "O nome admite ata 100 caracteres") String name,
                             Boolean publicList, Long benchId) { }
}
