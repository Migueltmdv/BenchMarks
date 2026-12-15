package gal.usc.etse.es.restdemo.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;

/**
 * Formato común de los errores Problem Details (RFC 9457).
 * Lo comparten ErrorController (excepciones de Spring MVC), ProblemErrorController (página
 * /error del contenedor) y los componentes que responden antes de llegar a Spring MVC: la
 * cadena de seguridad (401/403) y RequestSizeLimitFilter (413). Así un mismo error tiene el
 * mismo 'type' (/error/...) y el mismo mensaje en gallego venga de donde venga.
 */
public final class ProblemDetails {
    static final String INTERNAL_ERROR = "Produciuse un erro interno. Téntao de novo máis tarde";

    private ProblemDetails() { }

    public static ProblemDetail of(HttpStatusCode status, String type, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("/error/" + type));
        return problem;
    }

    /**
     * Escribe el error directamente en la respuesta del servlet. Solo hace falta fuera de
     * Spring MVC (filtros y manejadores de Spring Security), donde no actúa ErrorController.
     */
    public static void write(HttpServletRequest request, HttpServletResponse response, JsonMapper mapper,
                             ProblemDetail problem) throws IOException {
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), problem);
    }

    /** 'type' por defecto de un código HTTP, para los errores que no tienen uno propio. */
    static String typeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "bad-request";
            case 401 -> "unauthorized";
            case 403 -> "forbidden";
            case 404 -> "not-found";
            case 405 -> "method-not-allowed";
            case 406 -> "not-acceptable";
            case 409 -> "conflict";
            case 412 -> "precondition-failed";
            case 413 -> "too-large";
            case 415 -> "unsupported-media-type";
            case 422 -> "unprocessable-content";
            case 429 -> "too-many-requests";
            default -> status.is5xxServerError() ? "internal" : "error";
        };
    }

    /** Mensaje genérico de un código HTTP; los 5xx nunca exponen el mensaje interno. */
    static String genericDetail(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "A petición non é válida";
            case 401 -> "Precisas iniciar sesión";
            case 403 -> "Non tes permiso para realizar esta operación";
            case 404 -> "O recurso solicitado non existe";
            case 405 -> "Método HTTP non permitido neste recurso";
            case 409 -> "A operación entra en conflito co estado actual dos datos";
            case 413 -> "A petición é demasiado grande";
            case 415 -> "Tipo de contido non soportado";
            case 422 -> "Os datos son correctos pero non se poden procesar";
            case 429 -> "Demasiados intentos. Téntao de novo máis tarde";
            default -> status.is5xxServerError() ? INTERNAL_ERROR : "Non se puido completar a petición";
        };
    }
}
