package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Permiso granular con la forma recurso:acción (p. ej. 'benches:update'), que es exactamente la
 * autoridad que comprueban los {@code @PreAuthorize("hasAuthority(...)")}. Se asigna a roles en role_permissions.
 */
@Entity
@Table(name = "permissions")
public class Permission {
    @Id
    private String id;
    private String resource;
    private String action;

    protected Permission() {}

    public String getId() { return id; }
    public String getResource() { return resource; }
    public String getAction() { return action; }
}
