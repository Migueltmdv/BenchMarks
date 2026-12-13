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
 * Acceso a usuarios por userID (clave primaria String) y listados paginados.
 */
@NullMarked
public interface UserRepository extends JpaRepository<User, String> {
    Optional<User> findByUserID(String userID);
    Optional<User> findByGoogleSubject(String googleSubject);

    @Query(value = "select user_id from users where user_id = :id for update", nativeQuery = true)
    Optional<String> lockByUserID(@Param("id") String userId);
    Page<User> findAll(Pageable pageRequest);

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
