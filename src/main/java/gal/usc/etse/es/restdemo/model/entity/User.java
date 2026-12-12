package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;
import org.jspecify.annotations.NonNull;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Entidad de usuario (tabla 'users') que además implementa UserDetails.
 * - userID es la PK y también el nombre de usuario para Spring Security.
 * - roles: N:M con 'roles' (tabla user_roles); se cargan EAGER para construir
 *   las autoridades en cada autenticación.
 * - favoriteBenches: N:M con 'benches' (tabla user_favorite_benches).
 * - La contraseña nunca se guarda en claro: se codifica al crear o actualizar.
 */
@SuppressWarnings("unused")
@Entity
@Table(name="users")
public class User implements UserDetails {

    @Id
    @Column(name = "user_id")
    private String userID;

    private String name;
    private String lastName;
    private String nickname;
    private LocalDate birthday;
    private String location;

    private String password;

    @Column(name = "google_subject", unique = true)
    private String googleSubject;

    // Roles del usuario (N:M con la tabla 'roles').
    // Se cargan EAGER porque Spring Security los necesita al autenticar.
    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role"))
    private Set<Role> roles;

    // Bancos favoritos (N:M con 'benches' mediante 'user_favorite_benches').
    // Es LAZY: solo se carga al consultar los favoritos del usuario.
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "user_favorite_benches",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "bench_id"))
    private Set<Bench> favoriteBenches = new HashSet<>();

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "bench_list_saves",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "list_id"),
            indexes = {
                    @Index(name = "idx_bench_list_saves_user_id", columnList = "user_id"),
                    @Index(name = "idx_bench_list_saves_list_id", columnList = "list_id")
            })
    private Set<BenchList> savedLists = new HashSet<>();

    @Column(length = 500)
    private String description;

    public static User from(gal.usc.etse.es.restdemo.model.dto.User user, org.springframework.security.crypto.password.PasswordEncoder passwordEncoder) {
        if (user == null) return null;
        return new User(
                user.userID(),
                user.name(),
                user.lastName(),
                user.nickname(),
                user.birthday(),
                user.location(),
                user.password() == null || user.password().isBlank() ? null : passwordEncoder.encode(user.password()),
                user.roles() == null ? new java.util.HashSet<>() : new java.util.HashSet<>()
        );
    }

    public User() {}

    public User(String userID, String name, String lastName, String nickname, LocalDate birthday, String location, String password, Set<Role> roles) {
        this.userID = userID;
        this.name = name;
        this.lastName = lastName;
        this.nickname = nickname;
        this.birthday = birthday;
        this.location = location;
        this.password = password;
        this.roles = roles;
        this.favoriteBenches = new HashSet<>();
    }

    @Override
    @NonNull
    public Collection<? extends GrantedAuthority> getAuthorities() {
        if (roles == null) return new HashSet<>();
        return roles.stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.getRolename()))
                .toList();
    }

    @Override
    @NonNull
    public String getPassword() {
        return password;
    }

    @Override
    @NonNull
    public String getUsername() {
        return userID;
    }

    @NonNull
    public Set<Role> getRoles() {
        return roles;
    }

    public User setRoles(Set<Role> roles) {
        this.roles = roles;
        return this;
    }

    public User addRole(Role role) {
        if (this.roles == null) {
            this.roles = new HashSet<>();
        }
        this.roles.add(role);
        return this;
    }

    // Gettery i Settery dla ulubionych
    public Set<Bench> getFavoriteBenches() {
        if (favoriteBenches == null) {
            favoriteBenches = new HashSet<>();
        }
        return favoriteBenches;
    }

    public User setFavoriteBenches(Set<Bench> favoriteBenches) {
        this.favoriteBenches = favoriteBenches;
        return this;
    }

    public String getUserID() { return userID; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public User setUserID(String userID) { this.userID = userID; return this; }

    public String getName() { return name; }
    public User setName(String name) { this.name = name; return this; }

    public String getLastName() { return lastName; }
    public User setLastName(String lastName) { this.lastName = lastName; return this; }

    public String getNickname() { return nickname; }
    public User setNickname(String nickname) { this.nickname = nickname; return this; }

    public LocalDate getBirthday() { return birthday; }
    public User setBirthday(LocalDate birthday) { this.birthday = birthday; return this; }

    public String getLocation() { return location; }
    public User setLocation(String location) { this.location = location; return this; }

    public User setPassword(String password) { this.password = password; return this; }

    public String getGoogleSubject() { return googleSubject; }
    public void setGoogleSubject(String googleSubject) { this.googleSubject = googleSubject; }
}
