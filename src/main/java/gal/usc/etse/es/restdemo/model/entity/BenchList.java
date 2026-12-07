package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;

import java.util.HashSet;
import java.util.Set;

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

    @ManyToMany
    @JoinTable(name = "bench_list_saves",
            joinColumns = @JoinColumn(name = "list_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"))
    private Set<User> savedBy = new HashSet<>();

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
    public Set<User> getSavedBy() { return savedBy; }

    public void update(String name, boolean publicList) {
        this.name = name;
        if (this.publicList && !publicList) {
            savedBy.clear();
        }
        this.publicList = publicList;
    }
}
