package gal.usc.etse.es.utils.patch.exceptions;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Error al aplicar una operación JSON Patch (ruta inválida, tipo incorrecto...).
 */
@ResponseStatus(HttpStatus.BAD_REQUEST)
public class JsonPatchFailedException extends RuntimeException {
    public JsonPatchFailedException(String message) {
        super(message);
    }
}
