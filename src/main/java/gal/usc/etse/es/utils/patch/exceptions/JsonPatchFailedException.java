package gal.usc.etse.es.utils.patch.exceptions;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Un JSON Patch bien formado que no se puede aplicar: ruta inexistente o no modificable, falta
 * {@code value}, falla un {@code test}... Corresponde a 422 Unprocessable Content; ErrorController
 * añade el mensaje, en gallego, al detalle del Problem Details.
 */
@ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
public class JsonPatchFailedException extends RuntimeException {
    public JsonPatchFailedException(String message) {
        super(message);
    }
}
