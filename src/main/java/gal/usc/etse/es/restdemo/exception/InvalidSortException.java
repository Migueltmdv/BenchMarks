package gal.usc.etse.es.restdemo.exception;

import java.util.Set;

/**
 * El parámetro {@code sort} pide ordenar por un campo que no está en la lista blanca del listado.
 * Sin esa lista, Spring Data pasaría cualquier propiedad de la entidad a la consulta. ErrorController
 * la traduce a un 400 que enumera los campos permitidos.
 */
public class InvalidSortException extends RuntimeException {
    private final String property;
    private final Set<String> allowed;

    public InvalidSortException(String property, Set<String> allowed) {
        super("Non se pode ordenar polo campo '" + property + "'");
        this.property = property;
        this.allowed = allowed;
    }

    public String getProperty() {
        return property;
    }

    public Set<String> getAllowed() {
        return allowed;
    }
}
