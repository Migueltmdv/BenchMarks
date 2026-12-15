package gal.usc.etse.es.restdemo.exception;

/**
 * Demasiados inicios de sesión fallidos para un usuario o una IP: hay un bloqueo temporal activo
 * (429). Guarda los segundos que faltan para devolverlos en la cabecera {@code Retry-After}.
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
