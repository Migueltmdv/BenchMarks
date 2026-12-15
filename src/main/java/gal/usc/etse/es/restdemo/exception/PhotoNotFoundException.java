package gal.usc.etse.es.restdemo.exception;

/**
 * La foto pedida no existe (404). Como {@link BenchNotFoundException}, solo guarda el id y el
 * mensaje lo redacta ErrorController.
 */
public class PhotoNotFoundException extends Exception {
    private final Long id;

    public PhotoNotFoundException(Long id) {
        this.id = id;
    }

    public Long getId() {
        return id;
    }
}
