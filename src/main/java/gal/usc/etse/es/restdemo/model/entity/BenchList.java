package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.BatchSize;

import java.util.HashSet;
import java.util.Set;

/**
 * Lista de bancos (tabla 'bench_lists'), pública o privada, con una persona propietaria y colaboradores.
 * Las reglas de quién ve y quién edita están en BenchListService; aquí solo está el modelo.
 */
@Entity
@Table(name = "bench_lists")
public class BenchList {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "is_public", nullable = false)
    private boolean publicList;

    @ManyToMany
    @JoinTable(name = "bench_list_items",
            joinColumns = @JoinColumn(name = "list_id"),
            inverseJoinColumns = @JoinColumn(name = "bench_id"))
    private Set<Bench> benches = new HashSet<>();

    // Colaboradores: añaden y quitan bancos. @BatchSize carga los de varias listas en una sola
    // consulta al montar un listado, en lugar de una consulta por lista.
    @ManyToMany
    @BatchSize(size = 50)
    @JoinTable(name = "bench_list_members",
            joinColumns = @JoinColumn(name = "list_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"),
            indexes = @Index(name = "idx_bench_list_members_user_id", columnList = "user_id"))
    private Set<User> members = new HashSet<>();

    protected BenchList() { }

    public BenchList(User owner, String name, boolean publicList) {
        this.owner = owner;
        this.name = name;
        this.publicList = publicList;
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public String getName() { return name; }
    public boolean isPublicList() { return publicList; }
    public Set<Bench> getBenches() { return benches; }
    public Set<User> getMembers() { return members; }

    public void update(String name, boolean publicList) {
        this.name = name;
        this.publicList = publicList;
    }
}
