package gal.usc.etse.es.restdemo.controller;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Sustituye a la página /error de Spring Boot para los errores que no pasan por
 * ErrorController (excepciones en filtros, sendError del contenedor...): también
 * responden con ProblemDetail en gallego y sin trazas ni mensajes internos.
 */
@Hidden
@RestController
public class ProblemErrorController implements org.springframework.boot.webmvc.error.ErrorController {
    private static final Logger log = LoggerFactory.getLogger(ProblemErrorController.class);

    @RequestMapping("${server.error.path:/error}")
    public ResponseEntity<ProblemDetail> error(HttpServletRequest request) {
        Object code = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = code instanceof Integer value && HttpStatus.resolve(value) != null
                ? HttpStatus.valueOf(value) : HttpStatus.INTERNAL_SERVER_ERROR;
        if (status.is5xxServerError() && request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) instanceof Throwable error) {
            log.error("Erro non controlado fóra dos controladores", error);
        }

        String type = switch (status) {
            case BAD_REQUEST -> "bad-request";
            case UNAUTHORIZED -> "unauthorized";
            case FORBIDDEN -> "forbidden";
            case NOT_FOUND -> "not-found";
            case METHOD_NOT_ALLOWED -> "method-not-allowed";
            case CONTENT_TOO_LARGE -> "too-large";
            default -> status.is5xxServerError() ? "internal" : "error";
        };
        String detail = switch (status) {
            case BAD_REQUEST -> "A petición non é válida";
            case UNAUTHORIZED -> "Precisas iniciar sesión";
            case FORBIDDEN -> "Non tes permiso para realizar esta operación";
            case NOT_FOUND -> "O recurso solicitado non existe";
            case METHOD_NOT_ALLOWED -> "Método HTTP non permitido neste recurso";
            case CONTENT_TOO_LARGE -> "A petición é demasiado grande";
            default -> status.is5xxServerError() ? "Produciuse un erro interno. Téntao de novo máis tarde" : "Non se puido completar a petición";
        };

        ProblemDetail problem = ErrorController.problem(status, type, detail);
        if (request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String uri) {
            problem.setInstance(URI.create(uri));
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
