package gal.usc.etse.es.restdemo.exception;

/**
 * El refresh token falta, no existe, ha caducado o ya se ha rotado. En todos los casos la respuesta
 * es la misma: 401 y el cliente debe volver a iniciar sesión.
 */
public class InvalidRefreshTokenException extends Exception {
    public InvalidRefreshTokenException() {
        super("Invalid refresh token");
    }
}
