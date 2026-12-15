package gal.usc.etse.es.restdemo.exception;

/**
 * El banco pedido no existe (404). Solo guarda el id: ErrorController redacta el mensaje para el
 * cliente, así que las capas inferiores no deciden el texto de la respuesta.
 */
public class BenchNotFoundException extends Exception {
    private final Long id;

    public BenchNotFoundException(Long id) {
        this.id = id;
    }

    public Long getId() {
        return id;
    }
}
