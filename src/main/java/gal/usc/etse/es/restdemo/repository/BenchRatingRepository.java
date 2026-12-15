package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.event.BenchRatingUpdatedEvent;
import gal.usc.etse.es.restdemo.model.entity.Bench;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Estadísticas desnormalizadas de los bancos ({@code benches.average_mark} y {@code review_count}).
 * Las consultas son idempotentes: no suman ni restan, sino que recalculan desde la tabla
 * {@code valoraciones}, así que procesar dos veces un evento, o perderlo y reconciliar después, deja
 * el mismo resultado. La media se redondea a dos decimales. Es un repositorio aparte de
 * BenchRepository porque solo lo usan los listeners de eventos y la tarea nocturna.
 * {@code clearAutomatically} vacía el contexto de persistencia tras el UPDATE para que una lectura
 * posterior en la misma transacción no devuelva el banco con los valores antiguos.
 */
@org.springframework.stereotype.Repository
@NullMarked
public interface BenchRatingRepository extends Repository<Bench, Long> {
    /** Recalcula un banco. Devuelve 0 si el banco ya no existe. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE benches SET
                average_mark = (SELECT CAST(ROUND(AVG(v.mark), 2) AS double precision)
                                FROM valoraciones v WHERE v.bench_id = :benchId),
                review_count = (SELECT COUNT(*) FROM valoraciones v WHERE v.bench_id = :benchId)
            WHERE bench_id = :benchId
            """, nativeQuery = true)
    int refreshRating(@Param("benchId") Long benchId);

    /**
     * Reconciliación de todos los bancos en un solo {@code UPDATE ... FROM (SELECT ... GROUP BY)}. Solo
     * escribe las filas cuyo valor guardado no coincide, así que devuelve cuántas ha corregido.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE benches b SET
                average_mark = s.average_mark,
                review_count = s.review_count
            FROM (SELECT b2.bench_id,
                         CAST(ROUND(AVG(v.mark), 2) AS double precision) AS average_mark,
                         COUNT(v.review_id) AS review_count
                  FROM benches b2 LEFT JOIN valoraciones v ON v.bench_id = b2.bench_id
                  GROUP BY b2.bench_id) s
            WHERE b.bench_id = s.bench_id
              AND (b.average_mark IS DISTINCT FROM s.average_mark
                   OR b.review_count IS DISTINCT FROM s.review_count)
            """, nativeQuery = true)
    int refreshAllRatings();

    /** Valores actuales del banco, ya en forma de evento, para publicarlos tras el recálculo. */
    @Transactional(readOnly = true)
    @Query("""
            SELECT new gal.usc.etse.es.restdemo.event.BenchRatingUpdatedEvent(b.benchID, b.averageMark, b.reviewCount)
            FROM Bench b WHERE b.benchID = :benchId
            """)
    Optional<BenchRatingUpdatedEvent> findRating(@Param("benchId") Long benchId);
}
