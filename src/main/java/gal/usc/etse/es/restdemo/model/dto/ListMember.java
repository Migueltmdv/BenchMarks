package gal.usc.etse.es.restdemo.model.dto;

import gal.usc.etse.es.restdemo.model.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.hateoas.server.core.Relation;

/** Colaborador de una lista: solo el identificador y el nombre visible (alcume, nombre completo o usuario). */
@Schema(description = "Colaborador dunha lista")
@Relation(itemRelation = "member", collectionRelation = "members")
public record ListMember(
        @Schema(description = "Usuario colaborador", example = "xoel.varela") String userId,
        @Schema(description = "Nome visible (alcume, nome completo ou usuario)", example = "Xoel") String displayName) {
    public static ListMember from(User user) {
        String nickname = user.getNickname() == null ? "" : user.getNickname().strip();
        String fullName = ((user.getName() == null ? "" : user.getName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).strip();
        return new ListMember(user.getUserID(),
                !nickname.isEmpty() ? nickname : !fullName.isEmpty() ? fullName : user.getUserID());
    }
}
