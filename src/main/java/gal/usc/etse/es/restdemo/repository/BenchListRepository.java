package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.BenchList;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Repositorio de listas de bancos. Las colecciones de listas cargan sus bancos con {@code @EntityGraph}
 * para evitar una consulta por lista (N+1). Los guardados y los colaboradores son tablas de unión sin
 * entidad propia, así que se modifican con consultas nativas {@code @Modifying}; el alta de un
 * guardado usa {@code ON CONFLICT DO NOTHING} y por eso es idempotente.
 */
public interface BenchListRepository extends JpaRepository<BenchList, Long> {

    /**
     * Listas visibles para el usuario. Con {@code mine=false}, todas las públicas; con
     * {@code mine=true}, las suyas, las públicas que ha guardado y aquellas en las que colabora.
     * Se comparte entre la consulta de la página y la de recuento.
     */
    String VISIBLE_LISTS = """
            from bench_lists b
            left join bench_list_saves own_save on own_save.list_id = b.id and own_save.user_id = :userId
            where ((:mine = false and b.is_public)
                or (:mine = true and (b.owner_id = :userId or (b.is_public and own_save.list_id is not null)
                    or exists (select 1 from bench_list_members m where m.list_id = b.id and m.user_id = :userId))))
              and (:text = '' or strpos(lower(b.name), lower(:text)) > 0)
            """;

    /**
     * Página de ids de listas visibles con su número de guardados. Es nativa para ordenar por ese
     * recuento; las entidades de la página se cargan después con {@link #findByIdIn}.
     */
    @Query(value = """
            select b.id, own_save.list_id is not null as saved,
                   (select count(*) from bench_list_saves s where s.list_id = b.id) as "saveCount"
            """ + VISIBLE_LISTS + """
            order by case when :mostSaved then
                (select count(*) from bench_list_saves s where s.list_id = b.id)
            end desc, b.id desc
            """, countQuery = "select count(*) " + VISIBLE_LISTS, nativeQuery = true)
    Page<ListPageRow> findVisiblePage(@Param("userId") String userId, @Param("mine") boolean mine,
                                      @Param("mostSaved") boolean mostSaved, @Param("text") String text, Pageable pageable);

    @EntityGraph(attributePaths = "benches")
    List<BenchList> findByIdIn(List<Long> ids);

    /** Proyección de una fila de {@link #findVisiblePage}. */
    interface ListPageRow {
        Long getId();
        boolean getSaved();
        long getSaveCount();
    }

    @EntityGraph(attributePaths = "benches")
    List<BenchList> findByOwner_UserIDOrderByIdDesc(String ownerId);

    @EntityGraph(attributePaths = "benches")
    List<BenchList> findByOwner_UserIDAndPublicListTrueOrderByIdDesc(String ownerId);

    @EntityGraph(attributePaths = "benches")
    List<BenchList> findByPublicListTrueOrderByIdDesc();

    /** Listas del usuario bloqueadas ({@code SELECT ... FOR UPDATE}) para borrarlas junto con su cuenta. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select lists from BenchList lists where lists.owner.userID = :ownerId order by lists.id")
    List<BenchList> findOwnedForUpdate(@Param("ownerId") String ownerId);

    @EntityGraph(attributePaths = "benches")
    @Query("""
            select lists from BenchList lists
            where lists.publicList = true and lists.id in (
                select saved.id from User subscriber join subscriber.savedLists saved
                where subscriber.userID = :userId
            )
            order by lists.id desc
            """)
    List<BenchList> findSavedBy(@Param("userId") String userId);

    /**
     * Carga la lista con bloqueo pesimista ({@code SELECT ... FOR UPDATE}): las ediciones de una misma
     * lista se serializan y, por ejemplo, nadie puede guardarla mientras su dueño la hace privada.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select lists from BenchList lists where lists.id = :id")
    Optional<BenchList> findForUpdate(@Param("id") Long id);

    @Modifying
    @Query(value = "delete from bench_list_items where bench_id = :id", nativeQuery = true)
    void removeBenchReferences(@Param("id") Long id);

    @Modifying
    @Query(value = """
            insert into bench_list_saves(user_id, list_id) values (:userId, :listId)
            on conflict (user_id, list_id) do nothing
            """, nativeQuery = true)
    void addSave(@Param("userId") String userId, @Param("listId") Long listId);

    @Modifying
    @Query(value = "delete from bench_list_saves where user_id = :userId and list_id = :listId", nativeQuery = true)
    void removeSave(@Param("userId") String userId, @Param("listId") Long listId);

    @Modifying
    @Query(value = "delete from bench_list_saves where list_id = :listId", nativeQuery = true)
    void removeListSaves(@Param("listId") Long listId);

    @EntityGraph(attributePaths = "benches")
    @Query("""
            select lists from BenchList lists join lists.members member
            where member.userID = :userId
            order by lists.id desc
            """)
    List<BenchList> findSharedWith(@Param("userId") String userId);

    /** Al borrar una cuenta, el usuario deja de colaborar en todas las listas. */
    @Modifying
    @Query(value = "delete from bench_list_members where user_id = :userId", nativeQuery = true)
    void removeMemberships(@Param("userId") String userId);
}
