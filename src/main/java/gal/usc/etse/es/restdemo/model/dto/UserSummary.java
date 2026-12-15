package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.hateoas.server.core.Relation;

/** Resumen público de un usuario, sin datos privados. Lo construye directamente la consulta de UserRepository. */
@Schema(description = "Resumo público dun usuario")
@Relation(itemRelation = "user", collectionRelation = "users")
public record UserSummary(
        @Schema(description = "Usuario", example = "alba.souto") String userID,
        @Schema(description = "Nome", example = "Alba") String name,
        @Schema(description = "Apelidos", example = "Souto") String lastName,
        @Schema(description = "Alcume", example = "albas") String nickname,
        @Schema(description = "Localidade", example = "Santiago de Compostela") String location,
        @Schema(description = "Descrición do perfil") String description,
        @Schema(description = "Se ten foto de perfil (/users/{id}/avatar)") boolean hasAvatar) { }
