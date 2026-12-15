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

/**
 * Usuario (tabla 'users'); también es el UserDetails que usa Spring Security en el login.
 * - userID es a la vez la clave primaria y el nombre de usuario.
 * - Los roles se cargan EAGER porque hacen falta en cada autenticación para construir las autoridades.
 * - La contraseña siempre se guarda codificada con el PasswordEncoder (prefijo {bcrypt}, {noop}...).
 *   Las cuentas creadas con Google tienen una contraseña aleatoria que nadie conoce.
 * - googleSubject es el identificador estable de Google ("sub") de la cuenta vinculada.
 */
@Entity
@Table(name = "users")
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

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role"))
    private Set<Role> roles = new HashSet<>();

    // LAZY: solo se recorre al consultar los favoritos de la cuenta activa.
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "user_favorite_benches",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "bench_id"))
    private Set<Bench> favoriteBenches = new HashSet<>();

    // Solo define la tabla bench_list_saves (listas públicas de otros guardadas por el usuario);
    // se lee y se escribe con consultas de BenchListRepository.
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

    /** Cuenta nueva a partir del registro; la contraseña llega en claro y se codifica aquí. */
    public static User from(gal.usc.etse.es.restdemo.model.dto.User user, PasswordEncoder passwordEncoder) {
        User entity = new User();
        entity.userID = user.userID();
        entity.name = user.name();
        entity.lastName = user.lastName();
        entity.nickname = user.nickname();
        entity.birthday = user.birthday();
        entity.location = user.location();
        entity.password = user.password() == null || user.password().isBlank() ? null : passwordEncoder.encode(user.password());
        return entity;
    }

    public User() {}

    @Override
    @NonNull
    public Collection<? extends GrantedAuthority> getAuthorities() {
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

    public Set<Role> getRoles() {
        return roles;
    }

    public User addRole(Role role) {
        roles.add(role);
        return this;
    }

    public Set<Bench> getFavoriteBenches() {
        return favoriteBenches;
    }

    public String getUserID() { return userID; }
    public User setUserID(String userID) { this.userID = userID; return this; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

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
