package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.DuplicateReviewException;
import gal.usc.etse.es.restdemo.exception.DuplicateUserException;
import gal.usc.etse.es.restdemo.exception.InvalidRefreshTokenException;
import gal.usc.etse.es.restdemo.exception.InvalidSortException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.exception.PreconditionFailedException;
import gal.usc.etse.es.restdemo.exception.RateLimitExceededException;
import gal.usc.etse.es.restdemo.exception.TooManyLoginAttemptsException;
import gal.usc.etse.es.restdemo.exception.ValoracionNotFoundException;
import gal.usc.etse.es.utils.patch.exceptions.JsonPatchFailedException;
import io.jsonwebtoken.JwtException;
import jakarta.validation.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.accept.InvalidApiVersionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestCookieException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tools.jackson.core.JacksonException;

import java.net.URI;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Traduce todas las excepciones de Spring MVC a respuestas Problem Details (RFC 9457):
 * {type, title, status, detail, instance} y, en los errores de validación, un objeto
 * 'errors' con campo -> mensaje. El 'detail' es un mensaje corto en gallego pensado para
 * mostrarlo en la interfaz; nunca se incluyen trazas ni datos internos (los errores
 * inesperados solo se registran en el log).
 * <p>
 * Extiende ResponseEntityExceptionHandler para reutilizar el mapeo de Spring de sus
 * excepciones estándar (405, 406, 415...) y solo traducir el mensaje. Los errores que se
 * producen fuera de Spring MVC los resuelve ProblemErrorController con el mismo formato.
 * Las respuestas de error de cada operación se documentan en los propios controladores
 * (@ApiResponse con application/problem+json), así los endpoints públicos no anuncian 401/403.
 */
@RestControllerAdvice
public class ErrorController extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ErrorController.class);
    private static final String INVALID_DATA = "Os datos enviados non son válidos";

    // 404: recursos inexistentes

    @ExceptionHandler(BenchNotFoundException.class)
    public ErrorResponse handle(BenchNotFoundException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "O banco " + ex.getId() + " non existe");
    }

    @ExceptionHandler(PhotoNotFoundException.class)
    public ErrorResponse handle(PhotoNotFoundException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "A foto " + ex.getId() + " non existe");
    }

    @ExceptionHandler(ValoracionNotFoundException.class)
    public ErrorResponse handle(ValoracionNotFoundException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "A valoración " + ex.getId() + " non existe");
    }

    @ExceptionHandler(UsernameNotFoundException.class)
    public ErrorResponse handle(UsernameNotFoundException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "O usuario non existe");
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ErrorResponse handle(NoSuchElementException ex) {
        return response(ex, HttpStatus.NOT_FOUND, "not-found", "O recurso solicitado non existe");
    }

    // 401 / 403 / 429: autenticación, permisos y límites

    @ExceptionHandler(BadCredentialsException.class)
    public ErrorResponse handle(BadCredentialsException ex) {
        return unauthorized(ex, "bad-credentials", "Usuario ou contrasinal incorrectos");
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ErrorResponse handle(InvalidRefreshTokenException ex) {
        return unauthorized(ex, "invalid-refresh-token", "A sesión caducou. Inicia sesión de novo");
    }

    @ExceptionHandler({JwtException.class, AuthenticationException.class})
    public ErrorResponse handleUnauthorized(RuntimeException ex) {
        return unauthorized(ex, "unauthorized", "Precisas iniciar sesión");
    }

    // @PreAuthorize lanza AccessDeniedException también al usuario anónimo: para él es un
    // 401 (debe iniciar sesión) y no un 403 (no tiene permiso).
    @ExceptionHandler(AccessDeniedException.class)
    public ErrorResponse handle(AccessDeniedException ex) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken || !authentication.isAuthenticated()) {
            return handleUnauthorized(ex);
        }
        return response(ex, HttpStatus.FORBIDDEN, "forbidden", "Non tes permiso para realizar esta operación");
    }

    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ErrorResponse handle(TooManyLoginAttemptsException ex) {
        return builder(ex, HttpStatus.TOO_MANY_REQUESTS, "too-many-requests",
                "Demasiados intentos de inicio de sesión. Téntao de novo máis tarde")
                .header(HttpHeaders.RETRY_AFTER, Long.toString(ex.getRetryAfterSeconds()))
                .build();
    }

    // Rate limiting y cuotas (RateLimitingFilter y @RateLimited). La cuota agotada también es
    // un 429, como indica la nota de la asignatura (las diapositivas citan 403 como alternativa).
    @ExceptionHandler(RateLimitExceededException.class)
    public ErrorResponse handle(RateLimitExceededException ex) {
        String wait = waitText(ex.getRetryAfterSeconds());
        String type = ex.getLimit() == RateLimitExceededException.Limit.QUOTA ? "quota-exceeded" : "too-many-requests";
        String detail = switch (ex.getLimit()) {
            case RATE -> "Demasiadas peticións. Agarda " + wait + " e téntao de novo";
            case QUOTA -> "Esgotaches a cota de peticións. Poderás facer máis dentro de " + wait;
            case ENDPOINT -> "Demasiadas peticións a este recurso. Agarda " + wait + " e téntao de novo";
        };
        return builder(ex, HttpStatus.TOO_MANY_REQUESTS, type, detail)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(ex.getRetryAfterSeconds()))
                .build();
    }

    // 412: If-Match no coincide con el estado actual. Se devuelve el ETag vigente para que el
    // cliente pueda volver a leer y reintentar.

    @ExceptionHandler(PreconditionFailedException.class)
    public ErrorResponse handle(PreconditionFailedException ex) {
        return builder(ex, HttpStatus.PRECONDITION_FAILED, "precondition-failed",
                "O recurso cambiou desde que o liches. Descarga a versión actual e téntao de novo")
                .header(HttpHeaders.ETAG, ex.getCurrentETag())
                .build();
    }

    // 409: conflictos

    @ExceptionHandler(DuplicateUserException.class)
    public ErrorResponse handle(DuplicateUserException ex) {
        return response(ex, HttpStatus.CONFLICT, "duplicated-user", "O usuario " + ex.getUser().getUsername() + " xa existe");
    }

    // Una valoración por usuario y banco: Location apunta a la que ya existe
    // para que el cliente pueda editarla con PATCH.
    @ExceptionHandler(DuplicateReviewException.class)
    public ErrorResponse handle(DuplicateReviewException ex) {
        URI existing = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/valoraciones/{id}").buildAndExpand(ex.getExistingId()).toUri();
        ProblemDetail error = ProblemDetails.of(HttpStatus.CONFLICT, "duplicated-review", "Xa valoraches este banco. Edita a túa valoración");
        error.setProperty("existingReview", existing);
        return ErrorResponse.builder(ex, error).header(HttpHeaders.LOCATION, existing.toString()).build();
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ErrorResponse handle(DataIntegrityViolationException ex) {
        log.debug("Conflito de integridade", ex);
        return response(ex, HttpStatus.CONFLICT, "conflict", "A operación entra en conflito co estado actual dos datos");
    }

    // 400 / 422: datos no válidos

    @ExceptionHandler(ConstraintViolationException.class)
    public ErrorResponse handle(ConstraintViolationException ex) {
        Map<String, String> errors = new TreeMap<>();
        ex.getConstraintViolations().forEach(v -> errors.merge(v.getPropertyPath().toString(), v.getMessage(), ErrorController::join));
        return ErrorResponse.builder(ex, validationProblem(HttpStatus.BAD_REQUEST, INVALID_DATA, errors)).build();
    }

    // La validación de la entidad al hacer flush llega envuelta en la excepción de la transacción.
    @ExceptionHandler(TransactionSystemException.class)
    public ErrorResponse handle(TransactionSystemException ex) {
        if (ex.getRootCause() instanceof ConstraintViolationException violation) {
            return handle(violation);
        }
        return handleUnexpected(ex);
    }

    @ExceptionHandler(JsonPatchFailedException.class)
    public ErrorResponse handle(JsonPatchFailedException ex) {
        return response(ex, HttpStatus.UNPROCESSABLE_CONTENT, "patch-failed", "Non se puido aplicar o parche: " + ex.getMessage());
    }

    // El resultado de un JSON Patch no encaja en el tipo del recurso (texto en un campo numérico...).
    @ExceptionHandler(JacksonException.class)
    public ErrorResponse handle(JacksonException ex) {
        return response(ex, HttpStatus.UNPROCESSABLE_CONTENT, "patch-failed", "O parche produce un recurso con valores non válidos");
    }

    // 'sort' con un campo fuera de la lista permitida del listado (ver SortParameters).
    @ExceptionHandler(InvalidSortException.class)
    public ErrorResponse handle(InvalidSortException ex) {
        ProblemDetail error = ProblemDetails.of(HttpStatus.BAD_REQUEST, "bad-request", "Non se pode ordenar polo campo '"
                + ex.getProperty() + "'. Campos permitidos: " + String.join(", ", new TreeSet<>(ex.getAllowed())));
        error.setProperty("errors", Map.of("sort", "Campo de ordenación non permitido"));
        return ErrorResponse.builder(ex, error).build();
    }

    @ExceptionHandler(PropertyReferenceException.class)
    public ErrorResponse handle(PropertyReferenceException ex) {
        return response(ex, HttpStatus.BAD_REQUEST, "bad-request", "Non se pode ordenar polo campo '" + ex.getPropertyName() + "'");
    }

    @ExceptionHandler({InvalidDataAccessApiUsageException.class, IllegalArgumentException.class})
    public ErrorResponse handleBadRequest(RuntimeException ex) {
        log.debug("Petición non válida", ex);
        return response(ex, HttpStatus.BAD_REQUEST, "bad-request", "A petición contén parámetros non válidos");
    }

    // 503: @ConcurrencyLimit(policy = REJECT) rechaza la llamada porque ya hay demasiadas en curso.
    // Retry-After orienta al cliente: el hueco suele liberarse en un par de segundos.
    @ExceptionHandler(InvocationRejectedException.class)
    public ErrorResponse handle(InvocationRejectedException ex) {
        log.warn("Límite de concurrencia alcanzado: {}", ex.getMessage());
        return builder(ex, HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "O servizo está saturado. Téntao de novo nuns segundos")
                .header(HttpHeaders.RETRY_AFTER, "2")
                .build();
    }

    // 500: cualquier otro error. Se registra con su traza, pero no se devuelve al cliente.
    @ExceptionHandler(Exception.class)
    public ErrorResponse handleUnexpected(Exception ex) {
        log.error("Erro non controlado", ex);
        return response(ex, HttpStatus.INTERNAL_SERVER_ERROR, "internal", ProblemDetails.INTERNAL_ERROR);
    }

    // Errores estándar de Spring MVC: los genera la superclase y aquí solo se traduce el detalle.

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                            HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new TreeMap<>();
        ex.getBindingResult().getFieldErrors().forEach(e -> errors.merge(e.getField(), String.valueOf(e.getDefaultMessage()), ErrorController::join));
        ex.getBindingResult().getGlobalErrors().forEach(e -> errors.merge(e.getObjectName(), String.valueOf(e.getDefaultMessage()), ErrorController::join));
        return handleExceptionInternal(ex, validationProblem(status, INVALID_DATA, errors), headers, status, request);
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex, HttpHeaders headers,
                                                                                      HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new TreeMap<>();
        ex.getParameterValidationResults().forEach(result -> {
            // Nombre del parámetro tal y como lo envía el cliente (?size=...), no el de Java.
            var param = result.getMethodParameter();
            RequestParam requestParam = param.getParameterAnnotation(RequestParam.class);
            String name = requestParam != null && !requestParam.value().isEmpty() ? requestParam.value() : param.getParameterName();
            result.getResolvableErrors().forEach(error -> errors.merge(name == null ? "param" : name, String.valueOf(error.getDefaultMessage()), ErrorController::join));
        });
        return handleExceptionInternal(ex, validationProblem(status, "Os parámetros da petición non son válidos", errors),
                headers, status, request);
    }

    // Punto por el que pasan todas las excepciones estándar: si el cuerpo aún es el genérico de
    // Spring (type about:blank, detalle en inglés), se sustituye por el tipo y el mensaje propios.
    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body, HttpHeaders headers,
                                                                     HttpStatusCode statusCode, WebRequest request) {
        if (body == null && ex instanceof ErrorResponse errorResponse) {
            body = errorResponse.updateAndGetBody(getMessageSource(), LocaleContextHolder.getLocale());
        }
        if (body instanceof ProblemDetail problem && (problem.getType() == null || "about:blank".equals(problem.getType().toString()))) {
            problem.setDetail(standardDetail(ex, statusCode, problem));
            problem.setType(URI.create("/error/" + ProblemDetails.typeFor(statusCode)));
        }
        if (statusCode.is5xxServerError()) {
            log.error("Erro interno", ex);
        }
        return super.handleExceptionInternal(ex, body, headers, statusCode, request);
    }

    private static String standardDetail(Exception ex, HttpStatusCode statusCode, ProblemDetail problem) {
        return switch (ex) {
            case HttpMessageNotReadableException e -> "O corpo da petición falta ou non é JSON válido";
            case MethodArgumentTypeMismatchException e -> "O valor do parámetro '" + e.getName() + "' non é válido";
            case MissingServletRequestParameterException e -> "Falta o parámetro '" + e.getParameterName() + "'";
            case MissingRequestHeaderException e -> "Falta a cabeceira '" + e.getHeaderName() + "'";
            case MissingRequestCookieException e -> "Falta a cookie '" + e.getCookieName() + "'";
            case MissingServletRequestPartException e -> "Falta a parte '" + e.getRequestPartName() + "' do formulario";
            case HttpRequestMethodNotSupportedException e -> "O método " + e.getMethod() + " non está permitido neste recurso";
            case HttpMediaTypeNotSupportedException e -> "Tipo de contido non soportado";
            case HttpMediaTypeNotAcceptableException e -> "Non se pode xerar a resposta no formato pedido";
            case MaxUploadSizeExceededException e -> "O ficheiro é demasiado grande";
            case NoResourceFoundException e -> "O recurso solicitado non existe";
            case InvalidApiVersionException e -> "A versión da API pedida non existe. Versións dispoñibles: 1.0 e 2.0";
            // Se conserva el detalle que ya trae la excepción (p. ej. un ResponseStatusException
            // de un controlador, en gallego), salvo en los 5xx, que nunca exponen el suyo.
            default -> statusCode.is5xxServerError() || problem.getDetail() == null
                    ? ProblemDetails.genericDetail(statusCode) : problem.getDetail();
        };
    }

    private static ErrorResponse response(Exception ex, HttpStatusCode status, String type, String detail) {
        return builder(ex, status, type, detail).build();
    }

    private static ErrorResponse.Builder builder(Exception ex, HttpStatusCode status, String type, String detail) {
        return ErrorResponse.builder(ex, ProblemDetails.of(status, type, detail));
    }

    private static ErrorResponse unauthorized(Exception ex, String type, String detail) {
        return builder(ex, HttpStatus.UNAUTHORIZED, type, detail)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .build();
    }

    private static ProblemDetail validationProblem(HttpStatusCode status, String detail, Map<String, String> errors) {
        ProblemDetail problem = ProblemDetails.of(status, "validation", detail);
        problem.setProperty("errors", errors);
        return problem;
    }

    // Varios errores del mismo campo se muestran juntos, sin repetir.
    private static String join(String first, String second) {
        return first.contains(second) ? first : first + ". " + second;
    }

    private static String waitText(long seconds) {
        if (seconds >= 3600) return ((seconds + 3599) / 3600) + " h";
        if (seconds >= 60) return ((seconds + 59) / 60) + " min";
        return seconds + " s";
    }
}
