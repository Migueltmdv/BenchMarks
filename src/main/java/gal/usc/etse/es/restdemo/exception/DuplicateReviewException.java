package gal.usc.etse.es.restdemo.exception;

/**
 * El usuario ya ha valorado ese banco: solo se admite una valoración por usuario y banco (409).
 * Guarda el id de la valoración existente para que ErrorController devuelva su URI en la cabecera
 * {@code Location} y el cliente pueda editarla en lugar de crear otra.
 */
public class DuplicateReviewException extends Exception {
    private final Long existingId;

    public DuplicateReviewException(Long existingId) {
        this.existingId = existingId;
    }

    public Long getExistingId() {
        return existingId;
    }
}
