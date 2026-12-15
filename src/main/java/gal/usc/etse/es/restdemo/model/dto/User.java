package gal.usc.etse.es.restdemo.model.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonView;
import gal.usc.etse.es.restdemo.model.entity.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.hateoas.server.core.Relation;

import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Usuario en peticiones y respuestas.
 * - @JsonAlias acepta "username" en el login.
 * - Las dos contraseñas son WRITE_ONLY: se reciben, pero nunca se serializan. En la respuesta del login
 *   el campo password transporta el JWT hasta el controlador, que lo pasa a la cabecera Authorization.
 * - birthday es privado: solo lo ven el propio usuario y los ADMIN. withoutPrivateData lo pone a null
 *   y @JsonInclude(NON_NULL) hace que desaparezca del JSON.
 * - El grupo Create (registro) exige usuario y contraseña. La política de contraseña (8+ caracteres,
 *   una mayúscula y un número) es la misma que aplica el cliente web y vale también al cambiarla.
 */
@Schema(description = "Conta de usuario. A data de nacemento só a ven o propio usuario e os ADMIN")
@Relation(itemRelation = "user", collectionRelation = "users")
public record User (
        @JsonView(Views.Public.class)
        @JsonAlias("username")
        @NotBlank(message = "O nome de usuario é obrigatorio", groups = Views.Create.class)
        @Pattern(regexp = USER_ID_PATTERN, message = "O nome de usuario debe ter entre 3 e 30 letras, números, '.', '_' ou '-'",
                groups = Views.Create.class)
        @Schema(example = "alba.souto")
        String userID,

        @JsonView(Views.Public.class)
        @Size(max = 60, message = "O nome admite ata 60 caracteres")
        String name,

        @JsonView(Views.Public.class)
        @Size(max = 100, message = "Os apelidos admiten ata 100 caracteres")
        String lastName,

        @JsonView(Views.Public.class)
        @Size(max = 60, message = "O alcume admite ata 60 caracteres")
        String nickname,

        @JsonView(Views.Public.class)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Past(message = "A data de nacemento debe ser anterior a hoxe")
        LocalDate birthday,

        @JsonView(Views.Public.class)
        @Size(max = 100, message = "A localidade admite ata 100 caracteres")
        String location,

        @JsonView(Views.Public.class)
        @Size(max = 500, message = "A descrición admite ata 500 caracteres")
        String description,

        @NotBlank(message = "O contrasinal é obrigatorio", groups = Views.Create.class)
        @Size(min = 8, max = 100, message = "O contrasinal debe ter entre 8 e 100 caracteres")
        @Pattern(regexp = "(?=.*[A-Z])(?=.*[0-9]).*", message = "O contrasinal debe ter polo menos unha maiúscula e un número")
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY, example = "Contrasinal1")
        String password,

        @Size(max = 100, message = "O contrasinal actual admite ata 100 caracteres")
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY,
                description = "Contrasinal actual, obrigatorio cando se cambia o contrasinal")
        String currentPassword,

        @JsonIgnore
        @Schema(accessMode = Schema.AccessMode.READ_ONLY)
        Set<String> roles
) {
    public static final String USER_ID_PATTERN = "[a-zA-Z0-9._-]{3,30}";

    /** El hash de la contraseña no se copia: el DTO nunca lo necesita. */
    public static User from(gal.usc.etse.es.restdemo.model.entity.User user) {
        return new User(
                user.getUserID(),
                user.getName(),
                user.getLastName(),
                user.getNickname(),
                user.getBirthday(),
                user.getLocation(),
                user.getDescription(),
                null,
                null,
                user.getRoles() == null ? Set.of() : user.getRoles().stream().map(Role::getRolename).collect(Collectors.toSet())
        );
    }

    /** Copia sin datos privados, para mostrar el usuario a otras personas. */
    public User withoutPrivateData() {
        return new User(userID, name, lastName, nickname, null, location, description, null, null, roles);
    }

    public interface Views {
        interface Public {}
        /** Grupo de validación del registro (POST /auth/register). */
        interface Create {}
    }
}
