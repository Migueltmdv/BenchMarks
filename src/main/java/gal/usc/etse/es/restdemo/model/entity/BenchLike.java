package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;

/**
 * «Me gusta» de un usuario a un banco (tabla 'bench_likes').
 * La restricción única (bench_id, user_id) hace que votar sea idempotente: BenchLikeRepository.register
 * inserta con ON CONFLICT DO NOTHING y el contador del banco solo sube si se insertó la fila.
 * Las filas se escriben con SQL nativo; la entidad sirve para las consultas JPQL y de Criteria.
 */
@Entity
@Table(name = "bench_likes", uniqueConstraints = @UniqueConstraint(name = "uk_bench_likes_bench_user", columnNames = {"bench_id", "user_id"}))
public class BenchLike {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "bench_like_id")
    private Long benchLikeID;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bench_id", nullable = false)
    private Bench bench;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    protected BenchLike() {}

    public Bench getBench() { return bench; }
    public User getUser() { return user; }
}
