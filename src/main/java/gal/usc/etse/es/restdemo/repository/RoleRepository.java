package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.Role;
import org.jspecify.annotations.NullMarked;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Roles. Se usa para asignar el rol USER en el registro y para leer los permisos de cada rol al
 * construir la jerarquía de roles de Spring Security.
 */
@Repository
@NullMarked
public interface RoleRepository extends JpaRepository<Role, String> {
    Role findByRolename(String rolename);
}
