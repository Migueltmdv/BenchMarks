package gal.usc.etse.es.restdemo.exception;

/**
 * Excepción de negocio: el refresh token no existe en Redis o ya caducó.
 */
public class InvalidRefreshTokenException extends Exception {
    public InvalidRefreshTokenException() {
        super("Invalid refresh token");
    }
}
