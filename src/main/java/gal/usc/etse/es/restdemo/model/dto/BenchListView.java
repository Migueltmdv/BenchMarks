package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.hateoas.server.core.Relation;

import java.util.List;

/** Lista de bancos tal como se muestra: datos, bancos y colaboradores, sin datos privados de nadie. */
@Schema(description = "Lista de bancos")
@Relation(itemRelation = "list", collectionRelation = "lists")
public record BenchListView(
        @Schema(description = "Identificador da lista", example = "1") Long id,
        @Schema(description = "Nome da lista", example = "Bancos con vistas") String name,
        @Schema(description = "Se é pública, calquera (tamén sen conta) pode vela") boolean publicList,
        @Schema(description = "Usuario propietario", example = "alba.souto") String ownerId,
        @Schema(description = "Bancos da lista, por benchID") List<Bench> benches,
        @Schema(description = "Colaboradores: poden engadir e quitar bancos") List<ListMember> members) { }
