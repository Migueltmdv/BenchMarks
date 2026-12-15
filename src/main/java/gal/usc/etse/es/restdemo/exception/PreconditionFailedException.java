package gal.usc.etse.es.restdemo.exception;

/**
 * Petición condicional fallida (412 Precondition Failed): el {@code If-Match} del cliente ya no
 * coincide con el ETag actual porque otra persona modificó el recurso después de que lo leyera.
 * Evita la actualización perdida. Guarda el ETag actual para devolverlo en la respuesta.
 */
public class PreconditionFailedException extends RuntimeException {
    private final String currentETag;

    public PreconditionFailedException(String currentETag) {
        super("If-Match non coincide co ETag actual");
        this.currentETag = currentETag;
    }

    public String getCurrentETag() {
        return currentETag;
    }
}
