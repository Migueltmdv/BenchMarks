package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * Valoración de un banco (tabla 'valoraciones').
 * - Todas las relaciones son LAZY; los listados que las necesitan las traen con @EntityGraph.
 * - La foto es opcional y es un recurso independiente de /photos: borrar la valoración no la borra.
 * - La restricción única (reviewer_id, bench_id) garantiza una valoración por usuario y banco
 *   aunque dos peticiones lleguen a la vez; el servicio la comprueba antes para responder 409.
 */
@Entity
@Table(name = "valoraciones", uniqueConstraints =
        @UniqueConstraint(name = "uk_valoraciones_reviewer_bench", columnNames = {"reviewer_id", "bench_id"}))
public class Valoracion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "review_id")
    private Long reviewId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewer_id")
    @NotNull
    private User reviewer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bench_id")
    @NotNull
    private Bench benchOfReview;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "photo_id")
    private Photo photo;

    @Column
    @NotNull
    private LocalDate date;

    @Column
    @NotNull
    @Min(0)
    @Max(10)
    private Integer mark;

    @Column(length = 2000)
    private String note;

    public Valoracion() {}

    public Valoracion(Long reviewId, User reviewer, Bench benchOfReview, Photo photo, LocalDate date, Integer mark, String note) {
        this.reviewId = reviewId;
        this.reviewer = reviewer;
        this.benchOfReview = benchOfReview;
        this.photo = photo;
        this.date = date;
        this.mark = mark;
        this.note = note;
    }

    public Long getReviewId() { return reviewId; }

    public User getReviewer() { return reviewer; }
    public Valoracion setReviewer(User reviewer) { this.reviewer = reviewer; return this; }

    public Bench getBenchOfReview() { return benchOfReview; }
    public Valoracion setBenchOfReview(Bench benchOfReview) { this.benchOfReview = benchOfReview; return this; }

    public Photo getPhoto() { return photo; }
    public Valoracion setPhoto(Photo photo) { this.photo = photo; return this; }

    public LocalDate getDate() { return date; }

    public Integer getMark() { return mark; }
    public Valoracion setMark(Integer mark) { this.mark = mark; return this; }

    public String getNote() { return note; }
    public Valoracion setNote(String note) { this.note = note; return this; }
}
