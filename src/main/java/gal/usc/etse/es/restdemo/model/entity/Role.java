package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;

import java.util.Set;

/**
 * Rol de seguridad ('USER', 'ADMIN'), de solo lectura para la aplicación: los datos están en sql/auth.sql.
 * AuthenticationService.loadRoleHierarchy convierte 'includes' (ADMIN incluye USER) y 'permissions'
 * en la RoleHierarchy de Spring Security, de modo que ROLE_ADMIN implica todas las autoridades de USER.
 */
@Entity
@Table(name = "roles")
public class Role {
    @Id
    private String rolename;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
            name = "role_hierarchy",
            joinColumns = @JoinColumn(name = "role"),
            inverseJoinColumns = @JoinColumn(name = "includes"))
    private Set<Role> includes;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
            name = "role_permissions",
            joinColumns = @JoinColumn(name = "role"),
            inverseJoinColumns = @JoinColumn(name = "permission"))
    private Set<Permission> permissions;

    protected Role() { }

    public String getRolename() { return rolename; }
    public Set<Role> getIncludes() { return includes; }
    public Set<Permission> getPermissions() { return permissions; }
}
