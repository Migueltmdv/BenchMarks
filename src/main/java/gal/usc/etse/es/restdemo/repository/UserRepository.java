package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import gal.usc.etse.es.restdemo.model.entity.User;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * Usuarios. La clave primaria es el nombre de usuario ({@code userID}). Los listados públicos de
 * perfiles devuelven directamente la proyección {@link UserSummary} con una expresión
 * {@code select new}, así que no cargan contraseñas, roles ni la imagen del avatar.
 */
@NullMarked
public interface UserRepository extends JpaRepository<User, String> {
    Optional<User> findByUserID(String userID);
    Optional<User> findByGoogleSubject(String googleSubject);

    /** Bloquea la fila del usuario ({@code SELECT ... FOR UPDATE}) para que dos vinculaciones con Google no se crucen. */
    @Query(value = "select user_id from users where user_id = :id for update", nativeQuery = true)
    Optional<String> lockByUserID(@Param("id") String userId);

    /** Proyección común a las consultas de perfiles; {@code hasAvatar} se calcula con un LEFT JOIN. */
    String SUMMARY = """
            select new gal.usc.etse.es.restdemo.model.dto.UserSummary(
                u.userID, u.name, u.lastName, u.nickname, u.location, u.description,
                case when avatar.userId is null then false else true end)
            from User u left join UserAvatar avatar on avatar.userId = u.userID
            """;

    @Query(SUMMARY + " where u.userID = :id")
    Optional<UserSummary> findSummary(@Param("id") String userId);

    @Query(value = SUMMARY, countQuery = "select count(u) from User u")
    Page<UserSummary> findSummaries(Pageable pageable);

    /** Búsqueda sin distinguir mayúsculas en el nombre de usuario, el apodo, el nombre y los apellidos. */
    @Query(value = SUMMARY + """
            where locate(lower(:text), lower(concat(
                u.userID, ' ', coalesce(u.nickname, ''), ' ', coalesce(u.name, ''), ' ', coalesce(u.lastName, '')
            ))) > 0 or :text = ''
            order by lower(u.userID), u.userID
            """, countQuery = """
            select count(u) from User u
            where locate(lower(:text), lower(concat(
                u.userID, ' ', coalesce(u.nickname, ''), ' ', coalesce(u.name, ''), ' ', coalesce(u.lastName, '')
            ))) > 0 or :text = ''
            """)
    Page<UserSummary> searchProfiles(@Param("text") String text, Pageable pageable);
}
