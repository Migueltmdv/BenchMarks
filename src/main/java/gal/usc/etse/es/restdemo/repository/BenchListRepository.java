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

public interface BenchListRepository extends JpaRepository<BenchList, Long> {
    String VISIBLE_LISTS = """
            from bench_lists b
            left join bench_list_saves own_save on own_save.list_id = b.id and own_save.user_id = :userId
            where ((:mine = false and b.is_public)
                or (:mine = true and (b.owner_id = :userId or (b.is_public and own_save.list_id is not null))))
              and (:text = '' or strpos(lower(b.name), lower(:text)) > 0)
            """;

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
}
