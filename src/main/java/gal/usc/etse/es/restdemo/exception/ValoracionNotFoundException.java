package gal.usc.etse.es.restdemo.exception;

/**
 * La valoración pedida no existe (404). Como {@link BenchNotFoundException}, solo guarda el id y
 * el mensaje lo redacta ErrorController.
 */
public class ValoracionNotFoundException extends Exception {
    private final Long id;

    public ValoracionNotFoundException(Long id) {
        this.id = id;
    }

    public Long getId() {
        return id;
    }
}
