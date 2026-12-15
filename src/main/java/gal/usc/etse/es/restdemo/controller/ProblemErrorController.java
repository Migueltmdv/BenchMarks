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
 * Sustituye a la página /error de Spring Boot (Whitelabel) para los errores que no pasan por
 * ErrorController: excepciones en filtros, sendError del contenedor, etc. Responde con el
 * mismo formato ProblemDetail (ver ProblemDetails) y sin trazas ni mensajes internos.
 * No se puede fusionar con ErrorController: aquel es un @RestControllerAdvice que solo ve
 * excepciones de los controladores, y este es el controlador al que el contenedor redirige.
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

        ProblemDetail problem = ProblemDetails.of(status, ProblemDetails.typeFor(status), ProblemDetails.genericDetail(status));
        if (request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String uri) {
            problem.setInstance(URI.create(uri));
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
