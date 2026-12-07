package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.BenchList;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BenchListRepository extends JpaRepository<BenchList, Long> {
    @EntityGraph(attributePaths = "benches")
    List<BenchList> findByOwner_UserIDOrderByIdDesc(String ownerId);

    @EntityGraph(attributePaths = "benches")
    List<BenchList> findByOwner_UserIDAndPublicListTrueOrderByIdDesc(String ownerId);

    @EntityGraph(attributePaths = "benches")
    List<BenchList> findByPublicListTrueOrderByIdDesc();

    void deleteByOwner_UserID(String ownerId);

    @EntityGraph(attributePaths = "benches")
    @Query("""
            select lists from BenchList lists
            where lists.publicList = true and lists.id in (
                select saved.id from BenchList saved join saved.savedBy subscriber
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
    @Query(value = "delete from bench_list_saves where user_id = :id", nativeQuery = true)
    void removeUserSaves(@Param("id") String id);
}
