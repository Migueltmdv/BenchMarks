package gal.usc.etse.es.restdemo.exception;

/**
 * Excepción de negocio: el refresh token no existe o ya caducó.
 */
public class InvalidRefreshTokenException extends Exception {
    public InvalidRefreshTokenException() {
        super("Invalid refresh token");
    }
}
