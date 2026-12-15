package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;
import java.util.Objects;

/**
 * Banco público (tabla 'benches').
 * - La foto es un recurso independiente (/photos): el banco solo la referencia y borrarlo no la borra.
 * - averageMark y reviewCount están desnormalizados para ordenar y filtrar sin agregar en cada listado;
 *   la API no los escribe, los recalcula RatingUpdater.
 * - equals/hashCode por id porque los bancos se guardan en Sets (favoritos, listas).
 */
@Entity
@Table(name = "benches")
public class Bench {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "bench_id")
    private Long benchID;

    @Column
    @NotBlank(message = "Las coordenadas no pueden estar vacías")
    private String cords;

    @Column
    @NotBlank
    private String type;

    // Contador de «me gusta». Quién votó está en bench_likes; el contador evita contar en cada lectura.
    @Column
    private Integer likes = 0;

    // NULL mientras el banco no tenga valoraciones.
    @Column(name = "average_mark")
    private Double averageMark;

    // DEFAULT 0 para que ALTER TABLE ... ADD COLUMN funcione con filas ya existentes.
    @Column(name = "review_count", nullable = false, columnDefinition = "integer not null default 0")
    private int reviewCount = 0;

    // Sin cascade: la foto se sube y se borra por su cuenta en /photos (409 si aún la usa un banco).
    // LAZY: los listados la traen con @EntityGraph en la misma consulta.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "photo_id")
    private Photo photo;

    // Quien dio de alta el banco: solo él (o un ADMIN) puede editarlo o borrarlo.
    // Queda a null si se borra su cuenta.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private User owner;

    // Lo pone Hibernate al insertar; el DEFAULT now() cubre las filas que insertan los scripts SQL.
    @CreationTimestamp
    @Column(name = "created_at", updatable = false, columnDefinition = "timestamp(6) with time zone default now()")
    private Instant createdAt;

    public Bench() {}

    /** Banco nuevo: el id, los «me gusta» y las estadísticas los pone el servidor. */
    public Bench(String cords, String type, Photo photo, User owner) {
        this.cords = cords;
        this.type = type;
        this.photo = photo;
        this.owner = owner;
    }

    public Long getBenchID() { return benchID; }
    public Bench setBenchID(Long benchID) { this.benchID = benchID; return this; }

    public String getCords() { return cords; }
    public Bench setCords(String cords) { this.cords = cords; return this; }

    public String getType() { return type; }
    public Bench setType(String type) { this.type = type; return this; }

    public Integer getLikes() { return likes; }

    /** Suma un «me gusta» y devuelve el contador nuevo. Las filas antiguas pueden tener likes a NULL. */
    public int addLike() {
        likes = (likes == null ? 0 : likes) + 1;
        return likes;
    }

    /** Resta un «me gusta» sin bajar de cero y devuelve el contador nuevo. */
    public int removeLike() {
        likes = Math.max(0, (likes == null ? 0 : likes) - 1);
        return likes;
    }

    public Double getAverageMark() { return averageMark; }
    public int getReviewCount() { return reviewCount; }

    public Photo getPhoto() { return photo; }
    public Bench setPhoto(Photo photo) { this.photo = photo; return this; }

    public Instant getCreatedAt() { return createdAt; }

    public User getOwner() { return owner; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Bench bench = (Bench) o;
        return Objects.equals(benchID, bench.benchID);
    }

    @Override
    public int hashCode() {
        return Objects.hash(benchID);
    }
}
