package gal.usc.etse.es.restdemo.exception;

/**
 * Excepción de negocio: se superaron os intentos de inicio de sesión permitidos
 * para un usuario ou unha IP, así que hai un bloqueo temporal activo.
 */
public class TooManyLoginAttemptsException extends RuntimeException {
    private final long retryAfterSeconds;

    public TooManyLoginAttemptsException(long retryAfterSeconds) {
        super("Demasiados intentos de inicio de sesión");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
