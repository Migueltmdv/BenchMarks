package gal.usc.etse.es.restdemo.controller;

import com.fasterxml.jackson.annotation.JsonView;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.service.UserService;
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
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * CRUD de usuarios.
 * - El listado tiene dos versiones: v0 devuelve una lista y v1 una página.
 * - @JsonView(Public) evita devolver la contraseña y los roles.
 * - La edición acepta PUT (reemplazo parcial de campos) y PATCH (JSON Patch).
 */
@NullMarked
@RestController
@RequestMapping("users")
@Tag(name = "Usuarios", description = "Consulta, edición e borrado de contas")
public class UserController {
    private final UserService users;

    @Autowired
    public UserController(UserService users) {
        this.users = users;
    }

    // Versión 0 del listado: lista simple (sin paginación).
    @Operation(summary = "Listar usuarios (versión 0, sen paxinar)", description = "Seleccionar con ?version=0 ou a cabeceira API-Version: 0.")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE, version = "0")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<List<User>> get() {
        return ResponseEntity.ok(users.get());
    }

    // Versión 1 del listado: página con page/size/sort.
    @Operation(summary = "Listar usuarios (versión 1, paxinado)")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE, version = "1")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<Page<User>> get(
            @RequestParam(value = "page", required = false, defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", required = false, defaultValue = "10") @Min(1) @Max(200) int pagesize,
            @RequestParam(value = "sort", required = false, defaultValue = "") List<String> sort
    ) {
        return ResponseEntity.ok(
                users.get(
                        PageRequest.of(
                                page,
                                pagesize,
                                Sort.by(sort.stream().map(key -> key.startsWith("-") ? Sort.Order.desc(key.substring(1)) : Sort.Order.asc(key)).toList())
                        )
                )
        );
    }

    @Operation(summary = "Obter un usuario")
    @GetMapping(path = "{userID}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<User> get(@PathVariable("userID") String userID){
        return ResponseEntity.ok(users.get(userID));
    }

    @Operation(summary = "Editar un usuario", description = "Só o propio usuario ou un ADMIN. Só se cambian os campos enviados.")
    @PutMapping(path = "{userID}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #p0 == authentication.name)")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<User> update(@PathVariable("userID") String userID, @RequestBody @Valid User user) {
        return ResponseEntity.ok(users.update(userID, user));
    }

    @Operation(summary = "Editar un usuario (JSON Patch)", description = "Só o propio usuario ou un ADMIN.")
    @PatchMapping(path = "{userID}", consumes = "application/json-patch+json", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #p0 == authentication.name)")
    @JsonView(User.Views.Public.class)
    public ResponseEntity<User> update(@PathVariable("userID") String userID, @RequestBody List<JsonPatchOperation> changes) {
        return ResponseEntity.ok(users.update(userID, changes));
    }

    @Operation(summary = "Borrar unha conta", description = "Só o propio usuario ou un ADMIN.")
    @DeleteMapping(path = "{userID}")
    @PreAuthorize("hasRole('ADMIN') or (hasRole('USER') and #p0 == authentication.name)")
    public ResponseEntity<Void> delete(@PathVariable("userID") String userID) {
        users.delete(userID);
        return ResponseEntity.noContent().build();
    }
}
