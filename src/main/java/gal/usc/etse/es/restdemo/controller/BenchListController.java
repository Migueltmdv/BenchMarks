package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.BenchListView;
import gal.usc.etse.es.restdemo.service.BenchListService;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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
public class BenchListController {
    private final BenchListService lists;

    public BenchListController(BenchListService lists) {
        this.lists = lists;
    }

    @GetMapping("/mine")
    public List<BenchListView> own(Principal principal) {
        return lists.own(principal.getName());
    }

    @GetMapping("/saved")
    public List<BenchListView> saved(Principal principal) {
        return lists.saved(principal.getName());
    }

    @GetMapping("/public")
    public List<BenchListView> publicLists() {
        return lists.publicLists();
    }

    @GetMapping("/{id}")
    public BenchListView get(@PathVariable("id") Long id, Principal principal) {
        return lists.get(id, principal.getName());
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<BenchListView> create(@Valid @RequestBody CreateList body, Principal principal)
            throws BenchNotFoundException {
        BenchListView created = lists.create(principal.getName(), body.name(), Boolean.TRUE.equals(body.publicList()), body.benchId());
        var location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PatchMapping(path = "/{id}", consumes = "application/json-patch+json")
    public BenchListView patch(@PathVariable("id") Long id, @RequestBody List<JsonPatchOperation> operations, Principal principal) {
        return lists.patch(id, principal.getName(), operations);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id, Principal principal) {
        lists.delete(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/benches/{benchId}")
    public ResponseEntity<Void> addBench(@PathVariable("id") Long id, @PathVariable("benchId") Long benchId, Principal principal)
            throws BenchNotFoundException {
        lists.addBench(id, principal.getName(), benchId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/benches/{benchId}")
    public ResponseEntity<Void> removeBench(@PathVariable("id") Long id, @PathVariable("benchId") Long benchId, Principal principal) {
        lists.removeBench(id, principal.getName(), benchId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/saved")
    public ResponseEntity<Void> save(@PathVariable("id") Long id, Principal principal) {
        lists.savePublic(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/saved")
    public ResponseEntity<Void> unsave(@PathVariable("id") Long id, Principal principal) {
        lists.unsave(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    public record CreateList(@NotBlank(message = "Indica un nome para a lista") @Size(max = 100, message = "O nome admite ata 100 caracteres") String name,
                             Boolean publicList, Long benchId) { }
}
